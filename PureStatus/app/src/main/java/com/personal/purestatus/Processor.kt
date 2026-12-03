@file:OptIn(androidx.media3.common.util.UnstableApi::class)
package com.personal.purestatus

import android.content.*
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.media3.common.*
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object Processor {
    private const val PART_MS = 30_000L

    private fun outDir(ctx: Context) = File(ctx.cacheDir, "out").apply { mkdirs(); listFiles()?.forEach { it.delete() } }

    suspend fun image(ctx: Context, uri: Uri): File = withContext(Dispatchers.IO) {
        val dir = outDir(ctx)
        var bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            var s = 1
            while (maxOf(info.size.width, info.size.height) / s > 3200) s *= 2
            d.setTargetSampleSize(s)
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val k = 1600f / maxOf(bmp.width, bmp.height)
        if (k < 1f) bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt(), (bmp.height * k).toInt(), true)
        File(dir, "status_${System.currentTimeMillis()}.jpg").also { f ->
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        }
    }

    suspend fun video(ctx: Context, uri: Uri, onProgress: (Float, String) -> Unit): List<File> {
        val dir = withContext(Dispatchers.IO) { outDir(ctx) }
        val (dur, w, h) = withContext(Dispatchers.IO) {
            val r = MediaMetadataRetriever()
            r.setDataSource(ctx, uri)
            fun g(k: Int) = r.extractMetadata(k)?.toLongOrNull() ?: 0L
            var a = g(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
            var b = g(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
            val rot = g(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            if (rot == 90L || rot == 270L) { val t = a; a = b; b = t }
            val d = g(MediaMetadataRetriever.METADATA_KEY_DURATION)
            r.release()
            Triple(d, a, b)
        }
        val parts = ((dur + PART_MS - 1) / PART_MS).toInt().coerceAtLeast(1)
        val files = mutableListOf<File>()
        for (i in 0 until parts) {
            onProgress(i / parts.toFloat(), "Encoding part ${i + 1} of $parts…")
            val f = File(dir, "part_${i + 1}.mp4")
            export(ctx, uri, i * PART_MS, minOf((i + 1) * PART_MS, dur), w, h, f)
            files += f
        }
        onProgress(1f, "Done")
        return files
    }

    // Transformer must run on a Looper thread: call from the main dispatcher.
    private suspend fun export(ctx: Context, uri: Uri, s: Long, e: Long, w: Int, h: Int, out: File) =
        suspendCancellableCoroutine<Unit> { c ->
            val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(s).setEndPositionMs(e).build()
            ).build()
            val fx = mutableListOf<Effect>()
            if (maxOf(w, h) > 1280) fx += if (h >= w) Presentation.createForHeight(1280) else Presentation.createForWidth(1280)
            fx += FrameDropEffect.createDefaultFrameDropEffect(30f)
            val edited = EditedMediaItem.Builder(item).setEffects(Effects(emptyList(), fx)).build()
            val enc = DefaultEncoderFactory.Builder(ctx).setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder().setBitrate(2_100_000).build()
            ).build()
            val t = Transformer.Builder(ctx)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(enc)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (c.isActive) c.resume(Unit)
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        if (c.isActive) c.resumeWithException(exportException)
                    }
                }).build()
            val comp = Composition.Builder(EditedMediaItemSequence(edited))
                .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build()
            t.start(comp, out.absolutePath)
            c.invokeOnCancellation { t.cancel() }
        }

    fun share(ctx: Context, files: List<File>) {
        val uris = ArrayList(files.map { FileProvider.getUriForFile(ctx, "${ctx.packageName}.fp", it) })
        val mime = if (files[0].extension == "jpg") "image/jpeg" else "video/mp4"
        fun intent(pkg: String?) = Intent(if (uris.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).apply {
            type = mime
            if (uris.size > 1) putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris) else putExtra(Intent.EXTRA_STREAM, uris[0])
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            pkg?.let { setPackage(it) }
        }
        for (p in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            try { ctx.startActivity(intent(p)); return } catch (_: ActivityNotFoundException) {}
        }
        ctx.startActivity(Intent.createChooser(intent(null), "Share"))
    }

    fun save(ctx: Context, files: List<File>) {
        for (f in files) {
            val video = f.extension == "mp4"
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "PureStatus_${System.currentTimeMillis()}_${f.name}")
                put(MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, if (video) "Movies/PureStatus" else "Pictures/PureStatus")
            }
            val col = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            ctx.contentResolver.insert(col, cv)?.let { u ->
                ctx.contentResolver.openOutputStream(u)?.use { o -> f.inputStream().use { it.copyTo(o) } }
            }
        }
    }
}
