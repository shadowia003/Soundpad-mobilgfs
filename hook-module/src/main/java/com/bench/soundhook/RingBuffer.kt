package com.bench.soundhook

/** Simple thread-safe circular buffer of 16-bit mono samples. Read() never blocks — it zero-pads on underrun so a slow or disconnected socket never stalls the mic capture path. */
class RingBuffer(capacitySamples: Int) {
    private val buffer = ShortArray(capacitySamples)
    private var writePos = 0
    private var available = 0
    private val lock = Object()

    fun write(samples: ShortArray, count: Int) {
        synchronized(lock) {
            for (i in 0 until count) {
                buffer[writePos] = samples[i]
                writePos = (writePos + 1) % buffer.size
                if (available < buffer.size) available++
            }
        }
    }

    /** Fills [out] with up to [count] samples (zero-padded past what's available). Returns samples actually pulled. */
    fun read(out: ShortArray, count: Int): Int {
        synchronized(lock) {
            val n = minOf(count, available)
            var readPos = (writePos - available + buffer.size) % buffer.size
            for (i in 0 until n) {
                out[i] = buffer[readPos]
                readPos = (readPos + 1) % buffer.size
            }
            available -= n
            for (i in n until count) out[i] = 0
            return n
        }
    }
}
