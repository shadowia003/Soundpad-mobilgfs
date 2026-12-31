package com.bench.soundboard

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.nio.ByteOrder

object AudioDecoder {

    const val TARGET_SAMPLE_RATE = 48000

    /** Decodes [path] (mp3/wav/ogg/aac — whatever MediaExtractor supports) fully into memory as 16-bit mono PCM at TARGET_SAMPLE_RATE. Fine for soundboard clips (seconds, not hours). */
    fun decodeToPcm(path: String): ShortArray {
        val extractor = MediaExtractor()
        extractor.setDataSource(path)

        var trackIndex = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) {
                trackIndex = i
                format = f
                break
            }
        }
        require(trackIndex >= 0 && format != null) { "No audio track in $path" }
        extractor.selectTrack(trackIndex)

        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        val srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val srcChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

        val pcmOut = ArrayList<Short>(srcRate * 2)
        val bufferInfo = MediaCodec.BufferInfo()
        var sawInputEos = false
        var sawOutputEos = false

        while (!sawOutputEos) {
            if (!sawInputEos) {
                val inIndex = codec.dequeueInputBuffer(10_000)
                if (inIndex >= 0) {
                    val inBuf = codec.getInputBuffer(inIndex)!!
                    val sampleSize = extractor.readSampleData(inBuf, 0)
                    if (sampleSize < 0) {
                        codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        sawInputEos = true
                    } else {
                        codec.queueInputBuffer(inIndex, 0, sampleSize, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }

            val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000)
            if (outIndex >= 0) {
                val outBuf = codec.getOutputBuffer(outIndex)!!
                val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val frameSamples = ShortArray(bufferInfo.size / 2)
                shortBuf.get(frameSamples)

                if (srcChannels > 1) {
                    var i = 0
                    while (i + srcChannels <= frameSamples.size) {
                        var sum = 0
                        for (c in 0 until srcChannels) sum += frameSamples[i + c]
                        pcmOut.add((sum / srcChannels).toShort())
                        i += srcChannels
                    }
                } else {
                    for (s in frameSamples) pcmOut.add(s)
                }

                codec.releaseOutputBuffer(outIndex, false)
                if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) sawOutputEos = true
            }
        }

        codec.stop()
        codec.release()
        extractor.release()

        val monoAtSrcRate = pcmOut.toShortArray()
        return if (srcRate == TARGET_SAMPLE_RATE) monoAtSrcRate else resampleLinear(monoAtSrcRate, srcRate, TARGET_SAMPLE_RATE)
    }

    private fun resampleLinear(src: ShortArray, srcRate: Int, dstRate: Int): ShortArray {
        if (src.isEmpty()) return src
        val dstLen = (src.size.toLong() * dstRate / srcRate).toInt()
        val out = ShortArray(dstLen)
        val ratio = srcRate.toDouble() / dstRate
        for (i in out.indices) {
            val srcPos = i * ratio
            val idx = srcPos.toInt().coerceIn(0, src.size - 2)
            val frac = srcPos - idx
            out[i] = (src[idx] * (1 - frac) + src[idx + 1] * frac).toInt().toShort()
        }
        return out
    }
}
