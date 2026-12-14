package ir.sheibah.reelsyar

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** صدای بازه‌ی برش‌خورده را به WAV تک‌کاناله ۱۶ کیلوهرتز تبدیل می‌کند (حجم کم برای ارسال). */
object Audio {
    private const val RATE = 16_000

    fun extractWav(context: Context, uri: Uri, startMs: Long, endMs: Long, out: File, check: () -> Unit) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("این ویدیو صدا ندارد")
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            val startUs = startMs * 1000
            val endUs = endMs * 1000
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            var inRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            RandomAccessFile(out, "rw").use { wav ->
                wav.setLength(0)
                wav.write(ByteArray(44))
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var done = false
                var phase = 0
                var sum = 0L
                var count = 0
                var bytes = 0

                while (!done) {
                    check()
                    if (!inputDone) {
                        val i = decoder.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val size = extractor.readSampleData(decoder.getInputBuffer(i)!!, 0)
                            if (size < 0 || extractor.sampleTime > endUs) {
                                decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val o = decoder.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        inRate = decoder.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = decoder.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    } else if (o >= 0) {
                        val buffer = decoder.getOutputBuffer(o)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val pcm = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                        val frames = pcm.remaining() / channels
                        val chunk = ByteBuffer.allocate((frames.toLong() * RATE / inRate + 2).toInt() * 2)
                            .order(ByteOrder.LITTLE_ENDIAN)
                        for (f in 0 until frames) {
                            val t = info.presentationTimeUs + f * 1_000_000L / inRate
                            var mono = 0
                            for (c in 0 until channels) mono += pcm.get()
                            if (t < startUs || t >= endUs) continue
                            sum += mono / channels
                            count++
                            phase += RATE
                            while (phase >= inRate) {
                                phase -= inRate
                                if (chunk.remaining() >= 2) chunk.putShort((sum / count.coerceAtLeast(1)).toInt().toShort())
                                if (phase < inRate) { sum = 0; count = 0 }
                            }
                        }
                        wav.write(chunk.array(), 0, chunk.position())
                        bytes += chunk.position()
                        decoder.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                    }
                }
                wav.seek(0)
                wav.write(header(bytes))
            }
        } finally {
            runCatching { codec?.stop() }
            codec?.release()
            extractor.release()
        }
    }

    private fun header(data: Int): ByteArray = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(36 + data); put("WAVE".toByteArray())
        put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
        putInt(RATE); putInt(RATE * 2); putShort(2); putShort(16)
        put("data".toByteArray()); putInt(data)
    }.array()
}
