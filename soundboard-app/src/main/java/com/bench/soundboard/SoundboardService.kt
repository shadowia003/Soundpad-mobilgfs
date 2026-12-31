package com.bench.soundboard

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Binder
import android.os.IBinder
import androidx.core.app.NotificationCompat
import java.io.DataOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/**
 * Hosts a loopback TCP server on PORT that the hook module (running inside
 * Discord's / Roblox's process) connects to as a client. Streams a
 * continuous 20ms-chunk PCM feed — silence when idle, soundboard audio when
 * something is playing — so the hook's read never has to block.
 */
class SoundboardService : Service() {

    companion object {
        const val CHANNEL_ID = "soundboard"
        const val PORT = 47123
        const val CHUNK_SAMPLES = 960 // 20ms @ 48kHz
    }

    private val binder = LocalBinder()
    private val clients = CopyOnWriteArrayList<DataOutputStream>()
    private val outQueue = LinkedBlockingQueue<ShortArray>(500) // ~10s headroom

    inner class LocalBinder : Binder() {
        fun service() = this@SoundboardService
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onCreate() {
        super.onCreate()
        SoundboardServiceHolder.instance = this
        startForegroundNotification()
        startServer()
        startBroadcastLoop()
    }

    override fun onDestroy() {
        SoundboardServiceHolder.instance = null
        super.onDestroy()
    }

    private fun startForegroundNotification() {
        val channel = NotificationChannel(CHANNEL_ID, "Soundboard", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Soundboard active")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
        startForeground(1, notif)
    }

    private fun startServer() {
        thread(name = "soundboard-server", isDaemon = true) {
            val server = ServerSocket(PORT)
            while (true) {
                val client = server.accept()
                thread(name = "soundboard-client", isDaemon = true) { handleClient(client) }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        try {
            val out = DataOutputStream(socket.getOutputStream())
            out.writeInt(AudioDecoder.TARGET_SAMPLE_RATE)
            out.flush()
            clients.add(out)
        } catch (_: Exception) {
            // target process disconnected before the handshake finished — drop it, it'll retry
        }
    }

    /** Drains the mix queue to every connected hook client, paced at one 20ms chunk per tick; sends silence when nothing is queued. */
    private fun startBroadcastLoop() {
        thread(name = "soundboard-broadcast", isDaemon = true) {
            val silence = ShortArray(CHUNK_SAMPLES)
            while (true) {
                val chunk = outQueue.poll() ?: silence
                val bytes = ByteArray(chunk.size * 2)
                for (i in chunk.indices) {
                    bytes[i * 2] = (chunk[i].toInt() and 0xFF).toByte()
                    bytes[i * 2 + 1] = ((chunk[i].toInt() shr 8) and 0xFF).toByte()
                }
                for (c in clients.toList()) {
                    try {
                        c.write(bytes); c.flush()
                    } catch (_: Exception) {
                        clients.remove(c)
                    }
                }
                Thread.sleep(20)
            }
        }
    }

    fun play(path: String) {
        thread(name = "soundboard-play") {
            val pcm = AudioDecoder.decodeToPcm(path)
            playLocalMonitor(pcm) // so you hear, on-device, what's being injected
            var i = 0
            while (i < pcm.size) {
                val end = minOf(i + CHUNK_SAMPLES, pcm.size)
                val chunk = pcm.copyOfRange(i, end)
                val padded = if (chunk.size < CHUNK_SAMPLES) chunk.copyOf(CHUNK_SAMPLES) else chunk
                outQueue.offer(padded)
                i = end
            }
        }
    }

    fun stopAll() {
        outQueue.clear()
    }

    private fun playLocalMonitor(pcm: ShortArray) {
        val minBuf = AudioTrack.getMinBufferSize(
            AudioDecoder.TARGET_SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(AudioDecoder.TARGET_SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf, pcm.size * 2))
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, pcm.size)
        track.play()
    }
}

/** Lets the overlay (a separate, unbound Service) reach the running SoundboardService without a bind round-trip. */
object SoundboardServiceHolder {
    @Volatile var instance: SoundboardService? = null
}
