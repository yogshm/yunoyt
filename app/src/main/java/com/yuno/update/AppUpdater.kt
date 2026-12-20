package com.yuno.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.yuno.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class UpdateReleaseInfo(
    val version: String,
    val tagName: String,
    val name: String,
    val body: String,
    val htmlUrl: String,
    val publishedAt: String,
    val apkUrl: String,
    val assetName: String,
    val size: Long,
    val sha256: String? = null,
)

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val message: String? = null) : UpdateUiState
    data class Available(val info: UpdateReleaseInfo) : UpdateUiState
    data class Downloading(
        val info: UpdateReleaseInfo,
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateUiState
    data class Verifying(val info: UpdateReleaseInfo) : UpdateUiState
    data class Installing(val info: UpdateReleaseInfo) : UpdateUiState
    data class PermissionRequired(val apkFile: File, val info: UpdateReleaseInfo) : UpdateUiState
    data class Error(val message: String, val info: UpdateReleaseInfo? = null) : UpdateUiState
}

/**
 * Self-updater wired directly to [UpdateConfig.LATEST_RELEASE_API_URL].
 * Uses an isolated OkHttpClient (never touching Net.kt or sending YouTube cookies).
 */
object AppUpdater {
    private const val TAG = "GYTubeUpdater"
    private const val PREFS_NAME = "updater"
    private const val KEY_AUTO_CHECK = "auto_check_updates"
    private const val KEY_LAST_CHECK_MS = "last_update_check_ms"
    private const val KEY_SKIPPED_VERSION = "skipped_update_version"
    private const val AUTO_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L
    private const val UPDATES_DIR = "updates"
    private const val PROGRESS_THROTTLE_MS = 100L

    internal const val ACTION_INSTALL_STATUS = "com.yuno.update.ACTION_INSTALL_STATUS"
    internal const val EXTRA_TARGET_VERSION = "extra_target_version"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Strictly isolated OkHttpClients with zero cookies and no shared YouTube interceptors.
    private val apiClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(2, 2, TimeUnit.MINUTES))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val downloadClient: OkHttpClient by lazy {
        apiClient.newBuilder()
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private lateinit var appContext: Context
    private lateinit var prefs: SharedPreferences

    private val _uiState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    private val _popupVisible = MutableStateFlow(false)
    val popupVisible: StateFlow<Boolean> = _popupVisible.asStateFlow()

    private val _autoCheckEnabled = MutableStateFlow(true)
    val autoCheckEnabled: StateFlow<Boolean> = _autoCheckEnabled.asStateFlow()

    private var activeCheckJob: Job? = null
    private var activeDownloadJob: Job? = null
    private var lastCheckedInfo: UpdateReleaseInfo? = null
    private var pendingApkFile: File? = null

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _autoCheckEnabled.value = prefs.getBoolean(KEY_AUTO_CHECK, true)
        cleanupStaleApksAsync()
    }

    fun cleanupStaleApksAsync() {
        if (!::appContext.isInitialized) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                val updates = File(appContext.cacheDir, UPDATES_DIR)
                if (updates.exists()) {
                    updates.listFiles()?.forEach { file ->
                        if (file.isFile && (file.name.endsWith(".apk") || file.name.endsWith(".part"))) {
                            file.delete()
                        }
                    }
                }
                // Remove legacy "update" cache folder from older builds if present.
                val legacyDir = File(appContext.cacheDir, "update")
                if (legacyDir.exists()) {
                    legacyDir.listFiles()?.forEach { it.delete() }
                }
            }
        }
    }

    fun setAutoCheckEnabled(enabled: Boolean) {
        _autoCheckEnabled.value = enabled
        if (::prefs.isInitialized) {
            prefs.edit().putBoolean(KEY_AUTO_CHECK, enabled).apply()
        }
    }

    fun checkOnLaunchIfDue() {
        if (!::appContext.isInitialized) return
        if (!_autoCheckEnabled.value) return
        val lastCheckMs = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
        if (System.currentTimeMillis() - lastCheckMs < AUTO_CHECK_INTERVAL_MS) return
        runCheck(manual = false)
    }

    fun checkManually() {
        if (!::appContext.isInitialized) return
        runCheck(manual = true)
    }

    fun openDialog() {
        if (_uiState.value is UpdateUiState.Available ||
            _uiState.value is UpdateUiState.Downloading ||
            _uiState.value is UpdateUiState.Verifying ||
            _uiState.value is UpdateUiState.Installing ||
            _uiState.value is UpdateUiState.PermissionRequired ||
            (_uiState.value is UpdateUiState.Error && (_uiState.value as UpdateUiState.Error).info != null)
        ) {
            _popupVisible.value = true
        }
    }

    fun dismissDialog() {
        _popupVisible.value = false
    }

    fun skipVersion(version: String) {
        if (::prefs.isInitialized) {
            prefs.edit().putString(KEY_SKIPPED_VERSION, normalizeVersion(version)).apply()
        }
        _popupVisible.value = false
    }

    fun clearSkippedVersion() {
        if (::prefs.isInitialized) {
            prefs.edit().remove(KEY_SKIPPED_VERSION).apply()
        }
    }

    fun startUpdate(context: Context, info: UpdateReleaseInfo) {
        if (!::appContext.isInitialized) init(context)
        val current = _uiState.value
        if (current is UpdateUiState.Downloading ||
            current is UpdateUiState.Verifying ||
            current is UpdateUiState.Installing
        ) return

        activeDownloadJob?.cancel()
        activeDownloadJob = scope.launch {
            try {
                val apkFile = withContext(Dispatchers.IO) {
                    downloadApk(info)
                }
                _uiState.value = UpdateUiState.Verifying(info)
                val verificationError = withContext(Dispatchers.IO) {
                    verifyDownloadedApk(apkFile, info)
                }
                if (verificationError != null) {
                    runCatching { apkFile.delete() }
                    _uiState.value = UpdateUiState.Error(verificationError, info)
                    return@launch
                }
                pendingApkFile = apkFile
                proceedWithInstall(appContext, apkFile, info)
            } catch (_: CancellationException) {
                cleanupPartFiles(info)
                _uiState.value = UpdateUiState.Available(info)
            } catch (t: Throwable) {
                Log.w(TAG, "Update download failed", t)
                cleanupPartFiles(info)
                _uiState.value = UpdateUiState.Error(
                    t.message?.takeIf { it.isNotBlank() } ?: "Download failed. Please try again.",
                    info,
                )
            }
        }
    }

    fun cancelDownload() {
        val state = _uiState.value
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        if (state is UpdateUiState.Downloading) {
            scope.launch(Dispatchers.IO) { cleanupPartFiles(state.info) }
            _uiState.value = UpdateUiState.Available(state.info)
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure {
                _uiState.value = UpdateUiState.Error(
                    "Unable to open unknown app sources settings.",
                    (_uiState.value as? UpdateUiState.PermissionRequired)?.info ?: lastCheckedInfo,
                )
            }
    }

    fun onHostResumed(context: Context) {
        if (!::appContext.isInitialized) init(context)
        val state = _uiState.value
        if (state is UpdateUiState.PermissionRequired && appContext.packageManager.canRequestPackageInstalls()) {
            if (state.apkFile.exists()) {
                proceedWithInstall(context, state.apkFile, state.info)
            } else {
                _uiState.value = UpdateUiState.Available(state.info)
            }
        }
    }

    internal fun onPackageInstallerStatus(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val info = lastCheckedInfo
        val apkFile = pendingApkFile
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    val launched = runCatching {
                        context.startActivity(confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }.isSuccess
                    if (launched) return
                }
                if (apkFile != null && apkFile.exists() && info != null) {
                    launchFileProviderFallback(context, apkFile, info)
                } else {
                    _uiState.value = UpdateUiState.Error("Installer prompt could not be opened.", info)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                _uiState.value = UpdateUiState.UpToDate()
                _popupVisible.value = false
                cleanupStaleApksAsync()
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                _uiState.value = if (info != null) UpdateUiState.Available(info) else UpdateUiState.Idle
            }
            PackageInstaller.STATUS_FAILURE_BLOCKED -> {
                if (apkFile != null && apkFile.exists() && info != null) {
                    launchFileProviderFallback(context, apkFile, info)
                } else {
                    _uiState.value = UpdateUiState.Error("Installation was blocked by the system.", info)
                }
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                _uiState.value = UpdateUiState.Error(
                    "App signature conflicts with the currently installed build.",
                    info,
                )
            }
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                _uiState.value = UpdateUiState.Error("This APK is incompatible with your device.", info)
            }
            PackageInstaller.STATUS_FAILURE_INVALID -> {
                _uiState.value = UpdateUiState.Error("The downloaded APK package is invalid.", info)
            }
            PackageInstaller.STATUS_FAILURE_STORAGE -> {
                _uiState.value = UpdateUiState.Error("Not enough storage space to install this update.", info)
            }
            else -> {
                val extraMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    ?.takeIf { it.isNotBlank() }
                if (apkFile != null && apkFile.exists() && info != null) {
                    launchFileProviderFallback(context, apkFile, info)
                } else {
                    _uiState.value = UpdateUiState.Error(
                        extraMsg ?: "Installation failed (code $status).",
                        info,
                    )
                }
            }
        }
    }

    private fun runCheck(manual: Boolean) {
        val currentState = _uiState.value
        if (currentState is UpdateUiState.Downloading ||
            currentState is UpdateUiState.Verifying ||
            currentState is UpdateUiState.Installing
        ) {
            if (manual) _popupVisible.value = true
            return
        }
        if (activeCheckJob?.isActive == true) return
        activeCheckJob = scope.launch {
            _uiState.value = UpdateUiState.Checking
            val outcome = withContext(Dispatchers.IO) { fetchLatestRelease() }
            val now = System.currentTimeMillis()
            prefs.edit().putLong(KEY_LAST_CHECK_MS, now).apply()

            when (outcome) {
                is FetchResult.NotFound -> {
                    _uiState.value = UpdateUiState.UpToDate("No releases published yet")
                }
                is FetchResult.Failure -> {
                    if (manual) {
                        _uiState.value = UpdateUiState.Error(outcome.message, lastCheckedInfo)
                    } else {
                        _uiState.value = UpdateUiState.Idle
                    }
                }
                is FetchResult.Success -> {
                    val release = outcome.info
                    if (release != null && isNewerThanCurrent(release.version)) {
                        lastCheckedInfo = release
                        _uiState.value = UpdateUiState.Available(release)
                        val skipped = prefs.getString(KEY_SKIPPED_VERSION, "").orEmpty()
                        if (manual || skipped != normalizeVersion(release.version)) {
                            _popupVisible.value = true
                        }
                    } else {
                        _uiState.value = UpdateUiState.UpToDate()
                    }
                }
            }
        }
    }

    private sealed interface FetchResult {
        data object NotFound : FetchResult
        data class Success(val info: UpdateReleaseInfo?) : FetchResult
        data class Failure(val message: String) : FetchResult
    }

    private fun fetchLatestRelease(): FetchResult {
        return try {
            val request = Request.Builder()
                .url(UpdateConfig.LATEST_RELEASE_API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "GYTube-Android/${BuildConfig.VERSION_NAME}")
                .build()
            apiClient.newCall(request).execute().use { response ->
                if (response.code == 404) return FetchResult.NotFound
                if (!response.isSuccessful) {
                    return FetchResult.Failure("GitHub check failed (HTTP ${response.code})")
                }
                val raw = response.body?.string().orEmpty()
                if (raw.isBlank()) return FetchResult.NotFound
                val json = JSONObject(raw)
                FetchResult.Success(parseReleaseJson(json))
            }
        } catch (t: Throwable) {
            Log.w(TAG, "GitHub release check failed: ${t.message}")
            FetchResult.Failure(t.message?.takeIf { it.isNotBlank() } ?: "Unable to check for updates")
        }
    }

    internal fun parseReleaseJson(json: JSONObject): UpdateReleaseInfo? {
        if (json.optBoolean("draft", false)) return null
        val rawTag = json.optString("tag_name").trim()
        val version = normalizeVersion(rawTag)
        if (version.isBlank()) return null

        val assets = json.optJSONArray("assets") ?: return null
        val picked = pickBestApkAsset(assets) ?: return null
        val apkUrl = picked.optString("browser_download_url").trim()
        if (apkUrl.isBlank()) return null

        val sha256 = picked.optString("digest")
            .takeIf { it.startsWith("sha256:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        return UpdateReleaseInfo(
            version = version,
            tagName = rawTag,
            name = json.optString("name").ifBlank { rawTag },
            body = json.optString("body"),
            htmlUrl = json.optString("html_url").ifBlank { UpdateConfig.REPO_HTML_URL },
            publishedAt = json.optString("published_at"),
            apkUrl = apkUrl,
            assetName = picked.optString("name"),
            size = picked.optLong("size", -1L),
            sha256 = sha256,
        )
    }

    private fun pickBestApkAsset(assets: org.json.JSONArray): JSONObject? {
        val candidates = (0 until assets.length())
            .mapNotNull { idx -> assets.optJSONObject(idx) }
            .filter { obj ->
                val name = obj.optString("name").lowercase(Locale.US)
                name.endsWith(".apk") &&
                    !name.contains("-debug") &&
                    !name.contains("-unsigned")
            }
        if (candidates.isEmpty()) return null

        val supportedAbis = Build.SUPPORTED_ABIS ?: emptyArray()
        for (abi in supportedAbis) {
            val lowerAbi = abi.lowercase(Locale.US)
            val abiMatch = candidates.firstOrNull { obj ->
                obj.optString("name").lowercase(Locale.US).contains(lowerAbi)
            }
            if (abiMatch != null) return abiMatch
        }

        // Prefer universal / release APK names over arbitrary APK assets.
        return candidates.firstOrNull { obj ->
            val n = obj.optString("name").lowercase(Locale.US)
            n.contains("universal") || n.contains("release") || n.contains("gytube") || n.contains("yuno")
        } ?: candidates.first()
    }

    private suspend fun downloadApk(info: UpdateReleaseInfo): File {
        val dir = updatesDir()
        val destFile = File(dir, "GYTube-${info.version}.apk")
        val partFile = File(dir, "GYTube-${info.version}.apk.part")

        if (destFile.exists() && isExistingApkValid(destFile, info)) {
            _uiState.value = UpdateUiState.Downloading(info, 1f, destFile.length(), destFile.length())
            return destFile
        }
        runCatching { destFile.delete() }
        runCatching { partFile.delete() }

        val request = Request.Builder()
            .url(info.apkUrl)
            .header("User-Agent", "GYTube-Android/${BuildConfig.VERSION_NAME}")
            .build()

        var downloaded = 0L
        var total = info.size.takeIf { it > 0L } ?: -1L
        var lastEmitMs = 0L

        _uiState.value = UpdateUiState.Downloading(info, 0f, 0L, total.coerceAtLeast(0L))

        downloadClient.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "Download failed (HTTP ${response.code})" }
            val body = checkNotNull(response.body) { "Empty download response" }
            if (total <= 0L) total = body.contentLength()
            val digest = MessageDigest.getInstance("SHA-256")
            partFile.outputStream().use { out ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastEmitMs >= PROGRESS_THROTTLE_MS) {
                            lastEmitMs = now
                            val frac = if (total > 0L) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
                            _uiState.value = UpdateUiState.Downloading(info, frac, downloaded, total.coerceAtLeast(downloaded))
                        }
                    }
                    out.flush()
                }
            }
            if (info.size > 0L && downloaded != info.size) {
                error("Downloaded size mismatch ($downloaded / ${info.size} bytes)")
            }
            info.sha256?.let { expected ->
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(expected, ignoreCase = true)) {
                    error("APK SHA-256 verification failed")
                }
            }
        }

        if (!partFile.renameTo(destFile)) {
            partFile.copyTo(destFile, overwrite = true)
            partFile.delete()
        }
        _uiState.value = UpdateUiState.Downloading(info, 1f, destFile.length(), destFile.length())
        return destFile
    }

    private fun isExistingApkValid(file: File, info: UpdateReleaseInfo): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        if (info.size > 0L && file.length() != info.size) return false
        return verifyDownloadedApk(file, info) == null
    }

    private fun verifyDownloadedApk(apkFile: File, info: UpdateReleaseInfo): String? {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            return "Downloaded APK file is missing or empty."
        }
        val pm = appContext.packageManager
        val archiveInfo: PackageInfo = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
        } ?: return "Downloaded file is not a valid Android package."

        if (archiveInfo.packageName != appContext.packageName) {
            return "APK package name (${archiveInfo.packageName}) does not match GYTube."
        }
        val archiveVersionCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
        val installedVersionCode = currentInstalledVersionCode()
        if (archiveVersionCode < installedVersionCode) {
            return "Update build ($archiveVersionCode) is older than the installed build ($installedVersionCode)."
        }
        if (info.size > 0L && apkFile.length() != info.size) {
            return "APK file size does not match GitHub release asset."
        }
        return null
    }

    private fun currentInstalledVersionCode(): Long {
        val pm = appContext.packageManager
        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageInfo(appContext.packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(appContext.packageName, 0)
            }
        }.getOrNull()
        return pkgInfo?.let { PackageInfoCompat.getLongVersionCode(it) } ?: BuildConfig.VERSION_CODE.toLong()
    }

    private fun proceedWithInstall(context: Context, apkFile: File, info: UpdateReleaseInfo) {
        if (!appContext.packageManager.canRequestPackageInstalls()) {
            _uiState.value = UpdateUiState.PermissionRequired(apkFile, info)
            return
        }
        _uiState.value = UpdateUiState.Installing(info)
        scope.launch {
            val committed = runCatching {
                withContext(Dispatchers.IO) {
                    commitPackageInstallerSession(apkFile, info)
                }
            }
            committed.onFailure { t ->
                Log.w(TAG, "PackageInstaller commit failed; falling back to FileProvider", t)
                launchFileProviderFallback(context, apkFile, info)
            }
        }
    }

    private fun commitPackageInstallerSession(apkFile: File, info: UpdateReleaseInfo) {
        val installer = appContext.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(appContext.packageName)
            setSize(apkFile.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        try {
            session.openWrite("gytube_update.apk", 0L, apkFile.length()).use { out ->
                apkFile.inputStream().use { input ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
                session.fsync(out)
            }
            val statusIntent = Intent(appContext, UpdateInstallReceiver::class.java).apply {
                action = ACTION_INSTALL_STATUS
                putExtra(EXTRA_TARGET_VERSION, info.version)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            val callback = PendingIntent.getBroadcast(appContext, sessionId, statusIntent, flags)
            session.commit(callback.intentSender)
            session.close()
        } catch (t: Throwable) {
            runCatching { session.abandon() }
            runCatching { session.close() }
            throw t
        }
    }

    private fun launchFileProviderFallback(context: Context, apkFile: File, info: UpdateReleaseInfo) {
        val launched = runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
        }
        launched.onSuccess {
            _uiState.value = UpdateUiState.Installing(info)
        }.onFailure { t ->
            Log.w(TAG, "FileProvider installer fallback failed", t)
            _uiState.value = UpdateUiState.Error(
                t.message?.takeIf { it.isNotBlank() } ?: "Could not launch the Android package installer.",
                info,
            )
        }
    }

    private fun cleanupPartFiles(info: UpdateReleaseInfo) {
        runCatching {
            File(updatesDir(), "GYTube-${info.version}.apk.part").delete()
        }
    }

    private fun updatesDir(): File = File(appContext.cacheDir, UPDATES_DIR).apply { mkdirs() }

    internal fun normalizeVersion(raw: String): String = raw.trim().removePrefix("v").removePrefix("V").trim()

    internal fun isNewerThanCurrent(candidate: String): Boolean =
        compareVersions(candidate, BuildConfig.VERSION_NAME) > 0

    internal fun compareVersions(a: String, b: String): Int {
        val partsA = parseSemverParts(a)
        val partsB = parseSemverParts(b)
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val cmp = partsA.getOrElse(i) { 0 }.compareTo(partsB.getOrElse(i) { 0 })
            if (cmp != 0) return cmp
        }
        return 0
    }

    private fun parseSemverParts(version: String): List<Int> {
        val clean = normalizeVersion(version)
            .substringBefore('-')
            .substringBefore('+')
        if (clean.isBlank()) return listOf(0, 0, 0)
        return clean.split('.').map { seg ->
            seg.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }
}
