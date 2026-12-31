package com.bench.soundhook

import android.media.AudioRecord
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/**
 * Connects to the soundboard companion app over a loopback socket and mixes
 * its PCM stream into whatever AudioRecord.read() just captured, in place,
 * before the caller (Discord's or Roblox's voice engine) sees the buffer.
 */
object MixerClient {

    private const val HOST = "127.0.0.1"
    private const val PORT = 47123
    private const val RING_CAPACITY = 48000 * 2 // ~2s headroom at 48kHz mono

    private val ring = RingBuffer(RING_CAPACITY)
    @Volatile private var connected = false
    @Volatile private var remoteSampleRate = 48000

    init {
        thread(name = "soundhook-socket", isDaemon = true) { connectLoop() }
    }

    private fun connectLoop() {
        while (true) {
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(HOST, PORT), 2000)
                    val input = DataInputStream(socket.getInputStream())
                    remoteSampleRate = input.readInt() // companion sends its fixed PCM rate once, right after connect
                    connected = true
                    val chunk = ShortArray(960) // 20ms @ 48kHz — matches the companion's broadcast chunking
                    val byteChunk = ByteArray(chunk.size * 2)
                    while (true) {
                        input.readFully(byteChunk)
                        val bb = ByteBuffer.wrap(byteChunk).order(ByteOrder.LITTLE_ENDIAN)
                        for (i in chunk.indices) chunk[i] = bb.short
                        ring.write(chunk, chunk.size)
                    }
                }
            } catch (_: Exception) {
                connected = false
                Thread.sleep(1000) // companion app not up yet, or it restarted — keep retrying silently
            }
        }
    }

    /** Pulls [targetCount] samples at [targetRate], resampling (nearest-neighbor) from the ring's fixed rate if they differ. Null on underrun or no connection. */
    private fun pullResampled(targetCount: Int, targetRate: Int): ShortArray? {
        if (!connected) return null
        if (targetRate == remoteSampleRate) {
            val out = ShortArray(targetCount)
            return if (ring.read(out, targetCount) > 0) out else null
        }
        val ratio = remoteSampleRate.toDouble() / targetRate
        val rawCount = (targetCount * ratio).toInt().coerceAtLeast(1)
        val raw = ShortArray(rawCount)
        if (ring.read(raw, rawCount) == 0) return null
        val out = ShortArray(targetCount)
        for (i in out.indices) {
            val srcIdx = (i * ratio).toInt().coerceIn(0, rawCount - 1)
            out[i] = raw[srcIdx]
        }
        return out
    }

    private fun mixSample(mic: Int, overlay: Int): Short =
        (mic + overlay).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

    fun mixInto(record: AudioRecord, buf: ByteArray, offset: Int, byteCount: Int) {
        val sampleCount = byteCount / 2
        val overlay = pullResampled(sampleCount, record.sampleRate) ?: return
        for (i in 0 until sampleCount) {
            val pos = offset + i * 2
            val lo = buf[pos].toInt() and 0xFF
            val hi = buf[pos + 1].toInt() and 0xFF
            val mic = ((hi shl 8) or lo).toShort().toInt()
            val mixed = mixSample(mic, overlay[i].toInt())
            buf[pos] = (mixed.toInt() and 0xFF).toByte()
            buf[pos + 1] = ((mixed.toInt() shr 8) and 0xFF).toByte()
        }
    }

    fun mixIntoShorts(record: AudioRecord, buf: ShortArray, offset: Int, sampleCount: Int) {
        val overlay = pullResampled(sampleCount, record.sampleRate) ?: return
        for (i in 0 until sampleCount) {
            buf[offset + i] = mixSample(buf[offset + i].toInt(), overlay[i].toInt())
        }
    }

    fun mixIntoByteBuffer(record: AudioRecord, bb: ByteBuffer, byteCount: Int) {
        val sampleCount = byteCount / 2
        val overlay = pullResampled(sampleCount, record.sampleRate) ?: return
        val pos0 = bb.position() - byteCount // read() already advanced position past the data it just filled
        val order = bb.order()
        bb.order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sampleCount) {
            val p = pos0 + i * 2
            val mixed = mixSample(bb.getShort(p).toInt(), overlay[i].toInt())
            bb.putShort(p, mixed)
        }
        bb.order(order)
    }
}
