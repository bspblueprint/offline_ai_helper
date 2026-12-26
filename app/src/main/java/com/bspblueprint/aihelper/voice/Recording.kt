package com.bspblueprint.aihelper.voice

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads a WAV file with 16 bits, such as the phone's voice writes, as speech to text wants it: one channel, 16 kHz. */
object Recording {
    fun read(file: File): FloatArray {
        val b = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val rate = b.getInt(24); val channels = b.getShort(22).toInt()
        require(b.getShort(34).toInt() == 16) { "not 16 bit" }
        var at = 12
        while (b.getInt(at) != DATA) at += 8 + b.getInt(at + 4)
        at += 8
        return to16k(FloatArray((b.capacity() - at) / 2 / channels) { b.getShort(at + it * 2 * channels) / 32768f }, rate)
    }

    /** From a higher [rate] each new sample is the mean of those it stands for, so that high sounds don't fold down into the speech. */
    fun to16k(samples: FloatArray, rate: Int): FloatArray {
        if (rate == RATE) return samples
        val step = rate.toDouble() / RATE
        return FloatArray((samples.size / step).toInt()) { i ->
            val from = i * step
            if (step <= 1) { val j = from.toInt(); val t = (from - j).toFloat(); samples[j] * (1 - t) + samples[minOf(j + 1, samples.size - 1)] * t }
            else {
                val to = minOf(from + step, samples.size.toDouble()); var sum = 0.0; var at = from
                while (at < to) { val next = minOf(kotlin.math.floor(at) + 1, to); sum += samples[at.toInt()] * (next - at); at = next }
                (sum / (to - from)).toFloat()
            }
        }
    }

    private const val RATE = 16000
    private const val DATA = 0x61746164
}
