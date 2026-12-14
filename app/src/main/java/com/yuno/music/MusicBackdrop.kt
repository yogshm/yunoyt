package com.yuno.music

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.yuno.MusicArtworkStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private val FallbackMeshColors = listOf(
    Color(0xFF3A1C71),
    Color(0xFFD76D77),
    Color(0xFF2B5876),
    Color(0xFFFFAF7B),
)

@Immutable
internal data class MusicMeshColors(val slots: List<Color>)

private const val MESH_FADE_MS = 1_400
private const val FADE_STOPS = 8
private const val BLOB_ALPHA = 0.85f

private val meshCache = object : LinkedHashMap<String, MusicMeshColors>(0, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MusicMeshColors>) = size > 12
}

private val fullBlurCache = object : LinkedHashMap<String, ImageBitmap>(0, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>) = size > 6
}

/**
 * BitChord / Apple Music living mesh & full-bleed backdrop:
 * - Default Square mode extracts up to 4 distinct saturation-boosted (`1.35×`) colors directly from
 *   the album cover, smoothly crossfades over `1400ms` on track skip, and paints 4 wide smootherstep
 *   radial blobs drifting softly with BitChord's irrational speeds `(1.0, -0.7, 0.85, -1.15)`.
 * - Full-Bleed Artwork mode displays the cover full-screen behind a smooth `Modifier.blur` (API 31+)
 *   or lightweight CPU box-blur bitmap (< API 31) with a protective contrast scrim.
 * Zero `Haze` overhead — locked at 120Hz.
 */
@Composable
internal fun MusicPlayerBackdrop(
    artworkUrl: String?,
    fallbackThumbUrl: String?,
    artworkStyle: MusicArtworkStyle,
    breathePhase: () -> Float,
    backdropAlpha: () -> Float,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val sampleUrl = artworkUrl?.takeIf { it.isNotBlank() } ?: fallbackThumbUrl?.takeIf { it.isNotBlank() }

    var mesh by remember(sampleUrl) {
        mutableStateOf(sampleUrl?.let(meshCache::get) ?: MusicMeshColors(FallbackMeshColors))
    }
    var blurredBitmap by remember(sampleUrl) {
        mutableStateOf(sampleUrl?.let(fullBlurCache::get))
    }

    LaunchedEffect(sampleUrl, artworkStyle) {
        if (sampleUrl == null) return@LaunchedEffect
        val needMesh = meshCache[sampleUrl] == null
        val needCpuBlur = artworkStyle == MusicArtworkStyle.FULL_BLEED &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            fullBlurCache[sampleUrl] == null
        if (!needMesh && !needCpuBlur) return@LaunchedEffect

        val req = ImageRequest.Builder(context)
            .data(sampleUrl)
            .size(128)
            .allowHardware(false)
            .build()
        val result = context.imageLoader.execute(req)
        val bmp = (result as? SuccessResult)?.drawable as? BitmapDrawable ?: return@LaunchedEffect
        val copy = bmp.bitmap?.copy(Bitmap.Config.ARGB_8888, false) ?: return@LaunchedEffect

        if (needMesh) {
            val extracted = withContext(Dispatchers.Default) { extractMeshPalette(copy) }
            meshCache[sampleUrl] = extracted
            mesh = extracted
        }
        if (needCpuBlur) {
            val soft = withContext(Dispatchers.Default) { boxBlurBitmap(copy, passes = 3, radius = 6).asImageBitmap() }
            fullBlurCache[sampleUrl] = soft
            blurredBitmap = soft
        }
    }

    val tuned = remember(mesh) {
        (mesh.slots.ifEmpty { FallbackMeshColors } + FallbackMeshColors).take(4).map { it.tunedForMesh() }
    }

    val c0 by animateColorAsState(tuned[0], tween(MESH_FADE_MS), label = "mesh0")
    val c1 by animateColorAsState(tuned[1], tween(MESH_FADE_MS), label = "mesh1")
    val c2 by animateColorAsState(tuned[2], tween(MESH_FADE_MS), label = "mesh2")
    val c3 by animateColorAsState(tuned[3], tween(MESH_FADE_MS), label = "mesh3")
    val baseBg by animateColorAsState(tuned[0].dimmedBase(), tween(MESH_FADE_MS), label = "meshBase")

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = backdropAlpha().coerceIn(0f, 1f) }
            .clipToBounds()
            .background(Color(0xFF0A0A0D)),
    ) {
        // Always paint the tuned BitChord mesh underneath so transitions and missing covers stay rich.
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = 1.28f
                    scaleY = 1.28f
                }
                .background(baseBg),
        ) {
            val anchors = listOf(
                Offset(0.20f, 0.25f),
                Offset(0.80f, 0.20f),
                Offset(0.75f, 0.80f),
                Offset(0.25f, 0.75f),
            )
            val speeds = listOf(1f, -0.7f, 0.85f, -1.15f)
            val drift = breathePhase() * 2f * PI.toFloat()
            val radius = size.maxDimension * 0.64f
            val colors = listOf(c0, c1, c2, c3)

            colors.forEachIndexed { index, col ->
                val anchor = anchors[index]
                val cx = (anchor.x + 0.16f * cos(drift * speeds[index] + index * 1.7f)) * size.width
                val cy = (anchor.y + 0.16f * sin(drift * speeds[index] * 0.9f + index * 2.3f)) * size.height
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = Array(FADE_STOPS + 1) { step ->
                            val t = step / FADE_STOPS.toFloat()
                            val smooth = t * t * t * (t * (t * 6f - 15f) + 10f)
                            t to col.copy(alpha = BLOB_ALPHA * (1f - smooth))
                        },
                        center = Offset(cx, cy),
                        radius = radius,
                    ),
                    center = Offset(cx, cy),
                    radius = radius,
                )
            }
        }

        if (artworkStyle == MusicArtworkStyle.FULL_BLEED && sampleUrl != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(sampleUrl)
                        .size(512)
                        .crossfade(350)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 1.18f
                            scaleY = 1.18f
                            alpha = 0.78f
                        }
                        .blur(56.dp),
                )
            } else {
                blurredBitmap?.let { bmp ->
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = 1.12f
                                scaleY = 1.12f
                                alpha = 0.78f
                            },
                    )
                }
            }
        }

        // Legibility scrim: gentle top dimming, richer bottom dark gradient for white controls & lyrics.
        val topAlpha = if (artworkStyle == MusicArtworkStyle.FULL_BLEED) 0.34f else 0.12f
        val midAlpha = if (artworkStyle == MusicArtworkStyle.FULL_BLEED) 0.42f else 0.22f
        val botAlpha = if (artworkStyle == MusicArtworkStyle.FULL_BLEED) 0.72f else 0.48f
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = topAlpha),
                        0.48f to Color.Black.copy(alpha = midAlpha),
                        1f to Color.Black.copy(alpha = botAlpha),
                    ),
                ),
        )
    }
}

private fun extractMeshPalette(bitmap: Bitmap): MusicMeshColors {
    val w = bitmap.width
    val h = bitmap.height
    if (w == 0 || h == 0) return MusicMeshColors(FallbackMeshColors)
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

    val bins = 36
    val count = IntArray(bins)
    val rSum = LongArray(bins)
    val gSum = LongArray(bins)
    val bSum = LongArray(bins)
    val satSum = FloatArray(bins)
    val hsl = FloatArray(3)
    var used = 0

    for (px in pixels) {
        if ((px ushr 24) < 128) continue
        used++
        ColorUtils.colorToHSL(px, hsl)
        if (hsl[1] < 0.08f || hsl[2] < 0.06f || hsl[2] > 0.94f) continue
        val bin = ((hsl[0] / 360f) * bins).toInt().coerceIn(0, bins - 1)
        count[bin]++
        satSum[bin] += hsl[1]
        rSum[bin] += (px shr 16) and 0xFF
        gSum[bin] += (px shr 8) and 0xFF
        bSum[bin] += px and 0xFF
    }

    if (used == 0) return MusicMeshColors(FallbackMeshColors)

    data class BinCandidate(val color: Color, val score: Float)
    val candidates = mutableListOf<BinCandidate>()
    for (bin in 0 until bins) {
        val c = count[bin]
        if (c == 0) continue
        val avgR = (rSum[bin] / c).toInt().coerceIn(0, 255)
        val avgG = (gSum[bin] / c).toInt().coerceIn(0, 255)
        val avgB = (bSum[bin] / c).toInt().coerceIn(0, 255)
        val avgSat = satSum[bin] / c
        val score = (c.toFloat() / used) * (0.4f + avgSat)
        candidates += BinCandidate(Color(avgR, avgG, avgB), score)
    }
    candidates.sortByDescending { it.score }

    val distinct = mutableListOf<Color>()
    for (cand in candidates) {
        if (distinct.none { it.isTooCloseTo(cand.color) }) {
            distinct += cand.color
            if (distinct.size >= 4) break
        }
    }

    if (distinct.isEmpty()) return MusicMeshColors(FallbackMeshColors)
    var step = 1
    while (distinct.size < 4) {
        val base = distinct[(distinct.size - 1) % distinct.size]
        distinct += base.shiftedHueLightness(24f * step, 0.12f * step)
        step++
    }
    return MusicMeshColors(distinct.take(4))
}

private fun Color.isTooCloseTo(other: Color): Boolean {
    val a = FloatArray(3).also { ColorUtils.colorToHSL(toArgb(), it) }
    val b = FloatArray(3).also { ColorUtils.colorToHSL(other.toArgb(), it) }
    val hueGap = abs(a[0] - b[0]).let { min(it, 360f - it) }
    return hueGap < 15f && abs(a[2] - b[2]) < 0.12f
}

private fun Color.shiftedHueLightness(hue: Float, lightness: Float): Color {
    val hsl = FloatArray(3).also { ColorUtils.colorToHSL(toArgb(), it) }
    hsl[0] = (hsl[0] + hue) % 360f
    hsl[2] = (hsl[2] + lightness).coerceIn(0.22f, 0.68f)
    return Color(ColorUtils.HSLToColor(hsl))
}

private fun Color.tunedForMesh(): Color {
    val hsl = FloatArray(3).also { ColorUtils.colorToHSL(toArgb(), it) }
    hsl[1] = (hsl[1] * 1.35f).coerceIn(0.18f, 1f)
    hsl[2] = hsl[2].coerceIn(0.28f, 0.56f)
    return Color(ColorUtils.HSLToColor(hsl))
}

private fun Color.dimmedBase(): Color {
    val hsl = FloatArray(3).also { ColorUtils.colorToHSL(toArgb(), it) }
    hsl[2] = 0.11f
    return Color(ColorUtils.HSLToColor(hsl))
}

private fun boxBlurBitmap(src: Bitmap, passes: Int, radius: Int): Bitmap {
    val w = src.width
    val h = src.height
    var cur = IntArray(w * h)
    src.getPixels(cur, 0, w, 0, 0, w, h)
    var next = IntArray(w * h)
    val div = radius * 2 + 1
    repeat(passes) {
        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                var r = 0; var g = 0; var b = 0
                for (k in -radius..radius) {
                    val px = cur[rowOff + (x + k).coerceIn(0, w - 1)]
                    r += (px shr 16) and 0xFF
                    g += (px shr 8) and 0xFF
                    b += px and 0xFF
                }
                next[rowOff + x] = (0xFF shl 24) or ((r / div) shl 16) or ((g / div) shl 8) or (b / div)
            }
        }
        val tmp = cur; cur = next; next = tmp
        for (x in 0 until w) {
            for (y in 0 until h) {
                var r = 0; var g = 0; var b = 0
                for (k in -radius..radius) {
                    val px = cur[(y + k).coerceIn(0, h - 1) * w + x]
                    r += (px shr 16) and 0xFF
                    g += (px shr 8) and 0xFF
                    b += px and 0xFF
                }
                next[y * w + x] = (0xFF shl 24) or ((r / div) shl 16) or ((g / div) shl 8) or (b / div)
            }
        }
        val tmp2 = cur; cur = next; next = tmp2
    }
    return Bitmap.createBitmap(cur, w, h, Bitmap.Config.ARGB_8888)
}
