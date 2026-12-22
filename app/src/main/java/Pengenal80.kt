package com.bangjoni.pembacaebook

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imageembedder.ImageEmbedder
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector

// Pengenal tanpa internet yang dibawa di dalam APK:
// - pengenal 80 benda sehari-hari dengan letaknya (EfficientDet-Lite0),
// - sidik gambar untuk Benda Saya (MobileNet V3 kecil).
object Pengenal80 {
    @Volatile var galat: String? = null
    private var detektor: ObjectDetector? = null
    private var penyidik: ImageEmbedder? = null
    private var sudahCobaDetektor = false
    private var sudahCobaPenyidik = false

    @Synchronized
    private fun detektor(c: Context): ObjectDetector? {
        if (!sudahCobaDetektor) {
            sudahCobaDetektor = true
            detektor = try {
                val o = ObjectDetector.ObjectDetectorOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("model/efficientdet_lite0.tflite").build())
                    .setRunningMode(RunningMode.IMAGE).setMaxResults(12).setScoreThreshold(0.45f).build()
                ObjectDetector.createFromOptions(c.applicationContext, o)
            } catch (e: Throwable) {
                galat = "pengenal 80 benda: " + (e.message ?: e.toString())
                null
            }
        }
        return detektor
    }

    @Synchronized
    private fun penyidik(c: Context): ImageEmbedder? {
        if (!sudahCobaPenyidik) {
            sudahCobaPenyidik = true
            penyidik = try {
                val o = ImageEmbedder.ImageEmbedderOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("model/mobilenet_v3_small.tflite").build())
                    .setRunningMode(RunningMode.IMAGE).setL2Normalize(true).setQuantize(false).build()
                ImageEmbedder.createFromOptions(c.applicationContext, o)
            } catch (e: Throwable) {
                galat = "sidik gambar: " + (e.message ?: e.toString())
                null
            }
        }
        return penyidik
    }

    class Hasil(val nama: String, val skor: Float, val k: Kotak)

    // Benda-benda di gambar, dengan kotak letaknya (dalam ukuran gambar).
    fun kenali(c: Context, b: Bitmap): List<Hasil> {
        val d = detektor(c) ?: return emptyList()
        return try {
            val r = synchronized(d) { d.detect(BitmapImageBuilder(b).build()) }
            r.detections().mapNotNull { x ->
                val cat = x.categories().firstOrNull() ?: return@mapNotNull null
                val k = x.boundingBox()
                Hasil(cat.categoryName(), cat.score(), Kotak(k.left.toInt(), k.top.toInt(), k.right.toInt(), k.bottom.toInt()))
            }
        } catch (e: Throwable) {
            galat = "pengenal 80 benda gagal: " + (e.message ?: e.toString())
            emptyList()
        }
    }

    // Sidik gambar bagian tengah (tempat benda dipegang di depan kamera), atau null.
    fun sidik(c: Context, b: Bitmap, potongTengah: Boolean = true): FloatArray? {
        val e = penyidik(c) ?: return null
        var potong: Bitmap? = null
        return try {
            val sumber = if (potongTengah) {
                val w = (b.width * 0.7).toInt()
                val h = (b.height * 0.7).toInt()
                Bitmap.createBitmap(b, (b.width - w) / 2, (b.height - h) / 2, w, h).also { potong = it }
            } else b
            val r = synchronized(e) { e.embed(BitmapImageBuilder(sumber).build()) }
            r.embeddingResult().embeddings().firstOrNull()?.floatEmbedding()
        } catch (x: Throwable) {
            galat = "sidik gambar gagal: " + (x.message ?: x.toString())
            null
        } finally {
            potong?.recycle()
        }
    }
}
