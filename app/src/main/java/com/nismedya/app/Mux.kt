package com.nismedya.app

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

// Ayrı inen görüntü ve sesi yeniden kodlamadan tek MP4 dosyasında birleştirir
fun mux(video: File, audio: File, out: File): Boolean {
    var muxer: MediaMuxer? = null
    val sources = mutableListOf<MediaExtractor>()
    return try {
        muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val tracks = listOf(video to "video/", audio to "audio/").map { (file, type) ->
            val e = MediaExtractor()
            sources.add(e)
            e.setDataSource(file.absolutePath)
            val index = (0 until e.trackCount).first { e.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith(type) }
            e.selectTrack(index)
            muxer.addTrack(e.getTrackFormat(index))
        }
        muxer.start()
        val start = sources.minOf { it.sampleTime }
        val buffer = ByteBuffer.allocate(8 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        while (true) {
            val i = sources.indices.filter { sources[it].sampleTime >= 0 }.minByOrNull { sources[it].sampleTime } ?: break
            val e = sources[i]
            val size = e.readSampleData(buffer, 0)
            if (size < 0) break
            val key = if (e.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            info.set(0, size, maxOf(0L, e.sampleTime - start), key)
            muxer.writeSampleData(tracks[i], buffer, info)
            e.advance()
        }
        muxer.stop()
        true
    } catch (e: Exception) {
        out.delete()
        false
    } finally {
        sources.forEach { it.release() }
        runCatching { muxer?.release() }
    }
}
