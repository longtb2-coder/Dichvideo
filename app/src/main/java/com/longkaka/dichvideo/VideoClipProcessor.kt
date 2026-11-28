package com.longkaka.dichvideo

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Android-native remux tools. Inputs are never modified.
 * Split seeks to the nearest preceding sync frame, so a requested start may be
 * slightly earlier than the requested timestamp for video decoders to remain valid.
 * Merge requires compatible track MIME/layout and fails clearly instead of silently
 * creating a broken file. No network/API key is used.
 */
class VideoClipProcessor(private val context: Context) {
    data class Result(val file: File, val durationUs: Long)

    private fun outputFile(prefix: String): File {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?: File(context.filesDir, "Movies")
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("Không tạo được thư mục xuất video.")
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return File(dir, "${prefix}_${stamp}.mp4")
    }

    fun split(uri: Uri, startMs: Long, endMs: Long): Result {
        require(startMs >= 0 && endMs > startMs) { "Mốc cắt không hợp lệ." }
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        val out = outputFile("DICHVIDEO_cut")
        try {
            extractor.setDataSource(context, uri, null)
            val tracks = (0 until extractor.trackCount).filter { index ->
                val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME) ?: ""
                mime.startsWith("video/") || mime.startsWith("audio/")
            }
            require(tracks.isNotEmpty()) { "Video không có luồng âm thanh/hình ảnh được hỗ trợ." }
            val map = HashMap<Int, Int>()
            muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            tracks.forEach { sourceTrack ->
                val format = extractor.getTrackFormat(sourceTrack)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                require(mime == "video/avc" || mime == "video/hevc" || mime == "video/mp4v-es" ||
                    mime == "audio/mp4a-latm" || mime == "audio/3gpp" || mime == "audio/amr-wb") {
                    "Định dạng $mime chưa được hỗ trợ để cắt trực tiếp."
                }
                map[sourceTrack] = muxer.addTrack(format)
                extractor.selectTrack(sourceTrack)
            }
            extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            muxer.start()
            val buffer = ByteBuffer.allocate(4 * 1024 * 1024)
            val info = MediaMuxer.BufferInfo()
            var firstPts = -1L
            var lastPts = 0L
            while (true) {
                val track = extractor.sampleTrackIndex
                if (track < 0) break
                val pts = extractor.sampleTime
                if (pts > endMs * 1000) break
                if (firstPts < 0) firstPts = pts
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.set(0, size, (pts - firstPts).coerceAtLeast(0), extractor.sampleFlags)
                muxer.writeSampleData(map[track] ?: break, buffer, info)
                lastPts = info.presentationTimeUs
                if (!extractor.advance()) break
            }
            require(firstPts >= 0) { "Không có dữ liệu trong khoảng cắt đã chọn." }
            return Result(out, lastPts)
        } catch (e: Exception) {
            out.delete()
            throw e
        } finally {
            try { muxer?.stop() } catch (_: Exception) { }
            try { muxer?.release() } catch (_: Exception) { }
            extractor.release()
        }
    }

    fun merge(uris: List<Uri>): Result {
        require(uris.size >= 2) { "Chọn ít nhất hai video để ghép." }
        val extractors = mutableListOf<MediaExtractor>()
        var muxer: MediaMuxer? = null
        val out = outputFile("DICHVIDEO_merge")
        try {
            uris.forEach { uri ->
                val ex = MediaExtractor()
                ex.setDataSource(context, uri, null)
                extractors.add(ex)
            }
            val first = extractors.first()
            val baseTracks = (0 until first.trackCount).filter { i ->
                val mime = first.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: ""
                mime.startsWith("video/") || mime.startsWith("audio/")
            }
            require(baseTracks.isNotEmpty()) { "Video đầu tiên không có track hỗ trợ." }
            val baseMimes = baseTracks.map { first.getTrackFormat(it).getString(MediaFormat.KEY_MIME) ?: "" }
            extractors.forEachIndexed { fileIndex, ex ->
                val mimes = (0 until ex.trackCount).mapNotNull { i ->
                    ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
                }.filter { it.startsWith("video/") || it.startsWith("audio/") }
                require(mimes == baseMimes) {
                    "Clip thứ ${fileIndex + 1} không cùng loại track với clip đầu. Hãy chuẩn hóa định dạng trước khi ghép."
                }
                baseTracks.forEachIndexed { trackOrder, baseIndex ->
                    val baseFormat = first.getTrackFormat(baseIndex)
                    val currentFormat = ex.getTrackFormat((0 until ex.trackCount).first { idx ->
                        ex.getTrackFormat(idx).getString(MediaFormat.KEY_MIME) == baseMimes[trackOrder]
                    })
                    val mime = baseMimes[trackOrder]
                    fun intOrMissing(format: MediaFormat, key: String): Int =
                        if (format.containsKey(key)) format.getInteger(key) else -1
                    require(intOrMissing(currentFormat, MediaFormat.KEY_SAMPLE_RATE) ==
                        intOrMissing(baseFormat, MediaFormat.KEY_SAMPLE_RATE) &&
                        intOrMissing(currentFormat, MediaFormat.KEY_CHANNEL_COUNT) ==
                        intOrMissing(baseFormat, MediaFormat.KEY_CHANNEL_COUNT)) {
                        "Thông số âm thanh không tương thích giữa các clip."
                    }
                }
            }
            muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outputTrackMap = baseTracks.map { muxer.addTrack(first.getTrackFormat(it)) }
            muxer.start()
            var offsetUs = 0L
            val buffer = ByteBuffer.allocate(4 * 1024 * 1024)
            val info = MediaMuxer.BufferInfo()
            extractors.forEachIndexed { fileIndex, ex ->
                val sourceTrackIndices = (0 until ex.trackCount).filter { idx ->
                    val mime = ex.getTrackFormat(idx).getString(MediaFormat.KEY_MIME) ?: ""
                    mime.startsWith("video/") || mime.startsWith("audio/")
                }
                sourceTrackIndices.forEach { ex.selectTrack(it) }
                ex.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                while (true) {
                    val track = ex.sampleTrackIndex
                    if (track < 0) break
                    val mime = ex.getTrackFormat(track).getString(MediaFormat.KEY_MIME) ?: ""
                    val outputIndex = baseMimes.indexOf(mime)
                    if (outputIndex < 0) throw IllegalStateException("Track không tương thích.")
                    buffer.clear()
                    val size = ex.readSampleData(buffer, 0)
                    if (size < 0) break
                    info.set(0, size, offsetUs + ex.sampleTime, ex.sampleFlags)
                    muxer.writeSampleData(outputTrackMap[outputIndex], buffer, info)
                    if (!ex.advance()) break
                }
                val duration = try { ex.getTrackFormat(sourceTrackIndices.first()).getLong(MediaFormat.KEY_DURATION) } catch (_: Exception) { 0L }
                offsetUs += duration
            }
            return Result(out, offsetUs)
        } catch (e: Exception) {
            out.delete()
            throw e
        } finally {
            try { muxer?.stop() } catch (_: Exception) { }
            try { muxer?.release() } catch (_: Exception) { }
            extractors.forEach { it.release() }
        }
    }
}
