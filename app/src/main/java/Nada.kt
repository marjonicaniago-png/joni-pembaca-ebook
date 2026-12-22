package com.bangjoni.pembacaebook

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

// Bunyi pemandu: nada pendek yang makin tinggi bila halaman makin pas di dalam bingkai kamera.
object Nada {
    private const val LAJU = 22050

    // skor 0..1 menjadi nada 330..1320 Hz (dua oktaf). Dimainkan di utas latar, tidak menunggu.
    fun bunyi(skor: Double, ms: Int = 90) {
        val frek = 330.0 * Math.pow(4.0, skor.coerceIn(0.0, 1.0))
        Thread {
            try {
                val n = LAJU * ms / 1000
                val data = ShortArray(n)
                for (i in 0 until n) {
                    // Naik-turun lembut di awal dan akhir supaya tidak berbunyi "klik".
                    val selubung = minOf(1.0, i / (LAJU * 0.01), (n - i) / (LAJU * 0.01))
                    data[i] = (Math.sin(2 * Math.PI * frek * i / LAJU) * 9000 * selubung).toInt().toShort()
                }
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(LAJU)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(n * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
                t.write(data, 0, n)
                t.play()
                Thread.sleep(ms + 60L)
                t.release()
            } catch (e: Throwable) {
            }
        }.start()
    }
}
