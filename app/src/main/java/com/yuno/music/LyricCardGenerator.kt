package com.yuno.music

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Generates razor-sharp `1080×1350` Apple Music-style Lyric Poster PNG cards using native
 * Android [Bitmap] and [Canvas] (zero extra dependencies), saved to `cacheDir/shared_lyrics/lyric_card.png`
 * and shared via `FileProvider`.
 */
object LyricCardGenerator {
    private const val CARD_W = 1080
    private const val CARD_H = 1350

    suspend fun createAndShare(
        context: Context,
        title: String,
        artist: String,
        artworkUrl: String?,
        selectedLines: List<String>,
        dominantColor: Color,
        darkVibrantColor: Color,
        vibrantColor: Color,
    ): Uri? = withContext(Dispatchers.IO) {
        if (selectedLines.isEmpty()) return@withContext null
        val app = context.applicationContext
        val artUrl = YouTubeMusicApi.upgradeArtworkUrl(artworkUrl, 1200).ifBlank { artworkUrl.orEmpty() }
        val coverBitmap = loadSquareBitmap(app, artUrl)
        val cardBitmap = renderPosterBitmap(
            title = title.ifBlank { "Untitled" },
            artist = artist.ifBlank { "YouTube Music" },
            cover = coverBitmap,
            lines = selectedLines.take(4),
            cDominant = dominantColor.toArgb(),
            cDarkVibrant = darkVibrantColor.toArgb(),
            cVibrant = vibrantColor.toArgb(),
        )
        val dir = File(app.cacheDir, "shared_lyrics").apply { mkdirs() }
        val outFile = File(dir, "lyric_card.png")
        FileOutputStream(outFile).use { stream ->
            cardBitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        cardBitmap.recycle()
        coverBitmap?.recycle()
        FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", outFile)
    }

    fun launchShareIntent(context: Context, uri: Uri, title: String) {
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(share, "Share lyric card"))
    }

    private suspend fun loadSquareBitmap(context: Context, url: String): Bitmap? {
        if (url.isBlank()) return null
        return runCatching {
            val req = ImageRequest.Builder(context)
                .data(url)
                .size(Size(360, 360))
                .allowHardware(false)
                .build()
            val res = context.imageLoader.execute(req) as? SuccessResult
            (res?.drawable as? BitmapDrawable)?.bitmap?.copy(Bitmap.Config.ARGB_8888, false)
        }.getOrNull()
    }

    private fun renderPosterBitmap(
        title: String,
        artist: String,
        cover: Bitmap?,
        lines: List<String>,
        cDominant: Int,
        cDarkVibrant: Int,
        cVibrant: Int,
    ): Bitmap {
        val out = Bitmap.createBitmap(CARD_W, CARD_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        bgPaint.shader = LinearGradient(
            0f, 0f, CARD_W.toFloat(), CARD_H.toFloat(),
            intArrayOf(cDominant, cDarkVibrant, adjustAlpha(cVibrant, 0.85f)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(RectF(0f, 0f, CARD_W.toFloat(), CARD_H.toFloat()), 48f, 48f, bgPaint)

        // Two soft overlapping radial blooms for depth
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        glowPaint.shader = RadialGradient(
            CARD_W * 0.2f, CARD_H * 0.25f, CARD_W * 1.15f,
            adjustAlpha(cVibrant, 0.42f), android.graphics.Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, CARD_W.toFloat(), CARD_H.toFloat(), glowPaint)

        // Contrast scrim
        val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        scrimPaint.shader = LinearGradient(
            0f, 0f, 0f, CARD_H.toFloat(),
            intArrayOf(
                android.graphics.Color.argb(46, 0, 0, 0),
                android.graphics.Color.argb(95, 0, 0, 0),
                android.graphics.Color.argb(155, 0, 0, 0),
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, CARD_W.toFloat(), CARD_H.toFloat(), scrimPaint)

        // Top artwork (`180×180`, rounded `28f`, soft shadow) + Title / Artist
        val pad = 84f
        val artSize = 180f
        val artRect = RectF(pad, pad, pad + artSize, pad + artSize)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(110, 0, 0, 0)
            setShadowLayer(28f, 0f, 14f, android.graphics.Color.argb(150, 0, 0, 0))
        }
        canvas.drawRoundRect(artRect, 28f, 28f, shadowPaint)

        if (cover != null) {
            val shader = BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val matrix = Matrix()
            val scale = maxOf(artSize / cover.width.toFloat(), artSize / cover.height.toFloat())
            val dx = pad + (artSize - cover.width * scale) / 2f
            val dy = pad + (artSize - cover.height * scale) / 2f
            matrix.setScale(scale, scale)
            matrix.postTranslate(dx, dy)
            shader.setLocalMatrix(matrix)
            val artPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
            canvas.drawRoundRect(artRect, 28f, 28f, artPaint)
        }

        val textStartX = pad + artSize + 36f
        val metaW = (CARD_W - pad - textStartX).toInt().coerceAtLeast(100)
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 46f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val titleLayout = StaticLayout.Builder.obtain(title, 0, title.length, titlePaint, metaW)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setLineSpacing(6f, 1f)
            .build()

        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(190, 255, 255, 255)
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val artistLayout = StaticLayout.Builder.obtain(artist, 0, artist.length, artistPaint, metaW)
            .setMaxLines(1)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

        val metaBlockH = titleLayout.height + 10f + artistLayout.height
        val metaTop = pad + (artSize - metaBlockH) / 2f
        canvas.save()
        canvas.translate(textStartX, metaTop)
        titleLayout.draw(canvas)
        canvas.translate(0f, titleLayout.height + 10f)
        artistLayout.draw(canvas)
        canvas.restore()

        // Center 1-4 lyric lines
        val joinedLyrics = lines.joinToString("\n\n")
        val lyricMaxW = (CARD_W - pad * 2f).toInt()
        val fontSize = when {
            lines.size <= 2 && joinedLyrics.length < 75 -> 70f
            lines.size <= 3 && joinedLyrics.length < 130 -> 60f
            else -> 52f
        }
        val lyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = fontSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(18f, 0f, 4f, android.graphics.Color.argb(90, 0, 0, 0))
        }
        val lyricLayout = StaticLayout.Builder.obtain(joinedLyrics, 0, joinedLyrics.length, lyricPaint, lyricMaxW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(12f, 1f)
            .setMaxLines(10)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

        val bodyTopArea = pad + artSize + 64f
        val bodyBottomArea = CARD_H - 130f
        val lyricY = bodyTopArea + ((bodyBottomArea - bodyTopArea - lyricLayout.height).coerceAtLeast(0f)) * 0.42f
        canvas.save()
        canvas.translate(pad, lyricY)
        lyricLayout.draw(canvas)
        canvas.restore()

        // Bottom-right subtle watermark
        val wmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(145, 255, 255, 255)
            textSize = 31f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
            letterSpacing = 0.04f
        }
        canvas.drawText("GYTube Music", CARD_W - pad, CARD_H - 64f, wmPaint)

        return out
    }

    private fun adjustAlpha(color: Int, factor: Float): Int {
        val alpha = (android.graphics.Color.alpha(color) * factor).toInt().coerceIn(0, 255)
        return android.graphics.Color.argb(
            alpha,
            android.graphics.Color.red(color),
            android.graphics.Color.green(color),
            android.graphics.Color.blue(color),
        )
    }
}
