package app.trackapp

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.provider.MediaStore
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

const val VIDEO_DIR = "videos"

/** How long each photo stays: a few photos play slowly, a year of them fits in about 45 seconds. */
fun frameMillis(count: Int): Long = (30_000L / count.coerceAtLeast(1)).coerceIn(120, 500)

object TimeLapse {
    private const val WIDTH = 1080
    private const val HEIGHT = 1440
    private const val FPS = 30

    suspend fun picture(app: TrackApp, photo: Photo, width: Int = WIDTH, height: Int = HEIGHT): Bitmap? = SingletonImageLoader.get(app)
        .execute(ImageRequest.Builder(app).data(app.photos.file(photo)).size(width, height).allowHardware(false).build()).image?.toBitmap()

    /** Writes an H.264 video, each photo cropped to fill, with its date. */
    suspend fun export(app: TrackApp, photos: List<Photo>, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(app.cacheDir, VIDEO_DIR).apply { deleteRecursively(); mkdirs() }
        val file = File(dir, "bani-timelapse.mp4")
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 12_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val info = MediaCodec.BufferInfo()
        var track = -1
        var written = 0L
        fun drain(end: Boolean) {
            while (true) {
                val at = codec.dequeueOutputBuffer(info, if (end) 2_000_000 else 0)
                if (at == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                } else if (at >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        // Frames are drawn faster than they play, so each gets its place in the film here.
                        info.presentationTimeUs = written++ * 1_000_000 / FPS
                        muxer.writeSampleData(track, codec.getOutputBuffer(at)!!, info)
                    }
                    codec.releaseOutputBuffer(at, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                } else if (end) throw IOException("The encoder stopped answering") else return
            }
        }
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()
            val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 52f; setShadowLayer(8f, 0f, 2f, Color.BLACK); typeface = app.resources.getFont(R.font.baloo2) }
            val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
            photos.forEachIndexed { i, photo ->
                val image = picture(app, photo) ?: return@forEachIndexed // one unreadable file must not cost the whole video
                val scale = max(WIDTH / image.width.toFloat(), HEIGHT / image.height.toFloat())
                val w = (image.width * scale).toInt()
                val h = (image.height * scale).toInt()
                val place = Rect((WIDTH - w) / 2, (HEIGHT - h) / 2, (WIDTH + w) / 2, (HEIGHT + h) / 2)
                // The last photo lingers.
                repeat((frameMillis(photos.size) * FPS / 1000).toInt().coerceAtLeast(1) + if (i == photos.lastIndex) FPS else 0) {
                    ensureActive()
                    drain(end = false)
                    val canvas = surface.lockHardwareCanvas()
                    canvas.drawColor(Color.BLACK)
                    canvas.drawBitmap(image, null, place, smooth)
                    canvas.drawText(dayText(photo.day), 48f, HEIGHT - 56f, label)
                    surface.unlockCanvasAndPost(canvas)
                }
                withContext(Dispatchers.Main) { onProgress((i + 1f) / photos.size) }
            }
            codec.signalEndOfInputStream()
            drain(end = true)
            if (written == 0L) throw IOException("No photo could be read")
            muxer.stop()
            surface.release()
        } catch (e: Exception) {
            file.delete()
            throw e
        } finally {
            codec.release()
            runCatching { muxer.release() }
        }
        file
    }

    suspend fun saveToGallery(app: TrackApp, file: File) = withContext(Dispatchers.IO) {
        val resolver = app.contentResolver
        val row = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "bani-${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Bani")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, row) ?: throw IOException("Gallery refused the video")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("Cannot write $uri")).use { out -> file.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }
}
