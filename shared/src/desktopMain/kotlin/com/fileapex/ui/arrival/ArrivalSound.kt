package com.fileapex.ui.arrival

import com.fileapex.util.cancellableCatching
import java.util.concurrent.Executors
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Plays a short, subtle, synthesized two-tone glass chime on a daemon thread when the user opts in.
 * Zero bundled audio files; never blocks the UI or transfer threads.
 */
internal object ArrivalSound {
    private const val SAMPLE_RATE = 44_100f
    private const val DURATION_SEC = 0.24
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "fileapex-arrival-sound").apply { isDaemon = true } }
    private val pcm: ByteArray by lazy { synthesizeChime() }

    fun playAsync() {
        worker.execute {
            cancellableCatching("ArrivalSound play") {
                val format = AudioFormat(SAMPLE_RATE, 16, 1, true, false)
                val info = DataLine.Info(SourceDataLine::class.java, format)
                if (!AudioSystem.isLineSupported(info)) return@cancellableCatching
                val line = AudioSystem.getLine(info) as SourceDataLine
                try {
                    line.open(format)
                    line.start()
                    line.write(pcm, 0, pcm.size)
                    line.drain()
                } finally {
                    line.stop()
                    line.close()
                }
            }
        }
    }

    private fun synthesizeChime(): ByteArray {
        val sampleCount = (SAMPLE_RATE * DURATION_SEC).toInt()
        val out = ByteArray(sampleCount * 2)
        for (i in 0 until sampleCount) {
            val t = i / SAMPLE_RATE.toDouble()
            val attack = (t / 0.008).coerceIn(0.0, 1.0)
            val env1 = attack * exp(-t * 14.0)
            val env2 = if (t > 0.055) ((t - 0.055) / 0.008).coerceIn(0.0, 1.0) * exp(-(t - 0.055) * 12.0) else 0.0
            val tone = 0.22 * env1 * sin(2.0 * PI * 880.0 * t) + 0.20 * env2 * sin(2.0 * PI * 1318.5 * t)
            val sample = (tone * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i * 2] = (sample and 0xFF).toByte()
            out[i * 2 + 1] = ((sample ushr 8) and 0xFF).toByte()
        }
        return out
    }
}
