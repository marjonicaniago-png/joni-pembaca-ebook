package com.bangjoni.pembacaebook

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

// Kamera belakang (CameraX) untuk Baca dari Kamera. Aplikasi ini tidak memakai AndroidX Activity,
// jadi siklus hidup kamera diatur sendiri lewat LifecycleRegistry.
class Kamera(private val akt: Activity) : LifecycleOwner {
    private val reg = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = reg

    private var penyedia: ProcessCameraProvider? = null
    private var kamera: Camera? = null
    private var ambil: ImageCapture? = null
    private val pelaksana: ExecutorService = Executors.newSingleThreadExecutor()

    @Volatile
    var aktif = false

    @Volatile
    private var terakhirAnalisis = 0L

    // Jarak minimal antaranalisis gambar, supaya HP tidak panas.
    var jedaAnalisis = 600L

    // Dipanggil setelah kamera menyala lagi (aplikasi kembali dari latar belakang), misalnya untuk menyalakan senter lagi.
    var padaLanjut: (() -> Unit)? = null

    // Dipanggil bila analisis gambar gagal, supaya kesalahan tidak tersembunyi.
    var padaGalat: ((Throwable) -> Unit)? = null

    init {
        reg.currentState = Lifecycle.State.CREATED
    }

    fun mulai(tampilan: PreviewView?, analis: ((Bitmap) -> Unit)?, siap: () -> Unit, gagal: (String) -> Unit) {
        val f = ProcessCameraProvider.getInstance(akt)
        f.addListener({
            try {
                val p = f.get()
                penyedia = p
                val kasus = ArrayList<UseCase>()
                if (tampilan != null) {
                    val pv = Preview.Builder().build()
                    pv.setSurfaceProvider(tampilan.surfaceProvider)
                    kasus.add(pv)
                }
                val ic = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
                ambil = ic
                kasus.add(ic)
                if (analis != null) {
                    val sel = ResolutionSelector.Builder()
                        .setResolutionStrategy(ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                        .build()
                    val ia = ImageAnalysis.Builder()
                        .setResolutionSelector(sel)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    ia.setAnalyzer(pelaksana) { img ->
                        try {
                            val kini = System.currentTimeMillis()
                            if (aktif && kini - terakhirAnalisis >= jedaAnalisis) {
                                terakhirAnalisis = kini
                                val asli = bitmapTegak(img)
                                analis(gambarUji?.let { asli.recycle(); it.copy(Bitmap.Config.ARGB_8888, false) } ?: asli)
                            }
                        } catch (e: Throwable) {
                            padaGalat?.invoke(e)
                        } finally {
                            img.close()
                        }
                    }
                    kasus.add(ia)
                }
                p.unbindAll()
                reg.currentState = Lifecycle.State.RESUMED
                kamera = p.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, *kasus.toTypedArray())
                aktif = true
                siap()
            } catch (e: Throwable) {
                gagal(e.message ?: e.toString())
            }
        }, akt.mainExecutor)
    }

    // Gambar dari kamera diputar supaya tegak sesuai posisi HP.
    private fun bitmapTegak(img: ImageProxy): Bitmap {
        val b = img.toBitmap()
        val putar = img.imageInfo.rotationDegrees
        if (putar == 0) return b
        val m = Matrix()
        m.postRotate(putar.toFloat())
        val hasil = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
        if (hasil != b) b.recycle()
        return hasil
    }

    fun potret(hasil: (Bitmap?) -> Unit) {
        val ic = ambil ?: return hasil(null)
        ic.takePicture(pelaksana, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val b = try {
                    bitmapTegak(image)
                } catch (e: Throwable) {
                    null
                } finally {
                    image.close()
                }
                hasil(gambarUji?.let { b?.recycle(); it.copy(Bitmap.Config.ARGB_8888, false) } ?: b)
            }

            override fun onError(exception: ImageCaptureException) {
                hasil(null)
            }
        })
    }

    fun punyaLampu(): Boolean = kamera?.cameraInfo?.hasFlashUnit() ?: false

    fun lampu(nyala: Boolean) {
        try {
            kamera?.cameraControl?.enableTorch(nyala)
        } catch (e: Throwable) {
        }
    }

    // Aplikasi ke latar belakang: kamera dilepas sementara. Kembali ke depan: dipakai lagi.
    fun jeda() {
        if (reg.currentState.isAtLeast(Lifecycle.State.CREATED) && reg.currentState != Lifecycle.State.CREATED) reg.currentState = Lifecycle.State.CREATED
    }

    fun lanjut() {
        if (aktif && reg.currentState == Lifecycle.State.CREATED) {
            reg.currentState = Lifecycle.State.RESUMED
            // Senter baru bisa dinyalakan lagi setelah kamera benar-benar terbuka kembali.
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (aktif) padaLanjut?.invoke() }, 900)
        }
    }

    fun berhenti() {
        aktif = false
        try {
            penyedia?.unbindAll()
        } catch (e: Throwable) {
        }
        try {
            reg.currentState = Lifecycle.State.DESTROYED
        } catch (e: Throwable) {
        }
        pelaksana.shutdown()
    }

    companion object {
        private val pengenal by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

        // Hanya untuk uji otomatis di emulator: gambar halaman pengganti isi kamera.
        @Volatile
        var gambarUji: Bitmap? = null

        // Hanya untuk uji: halaman dua kolom dengan judul berulang di atas, nomor halaman di bawah, dan kata terpotong.
        fun halamanDuaKolom(): Bitmap {
            val b = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(b)
            c.drawColor(android.graphics.Color.WHITE)
            val p = android.graphics.Paint().apply { color = android.graphics.Color.BLACK; textSize = 20f; isAntiAlias = true }
            c.drawText("SABAR DAN SYUKUR", 160f, 90f, p)
            val kiri = listOf("Kolom kiri satu.", "Orang yang sabar", "akan mendapat ke-", "mudahan dalam", "segala urusan", "hidupnya kelak.")
            val kanan = listOf("Kolom kanan satu.", "Orang yang syukur", "akan ditambah", "nikmatnya oleh", "Allah setiap", "hari tanpa henti.")
            kiri.forEachIndexed { i, s -> c.drawText(s, 40f, 150f + i * 34f, p) }
            kanan.forEachIndexed { i, s -> c.drawText(s, 260f, 150f + i * 34f, p) }
            c.drawText("12", 230f, 560f, p)
            return b
        }

        fun halamanUji(judul: String, isi: List<String>): Bitmap {
            val b = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(b)
            c.drawColor(android.graphics.Color.WHITE)
            val p = android.graphics.Paint().apply { color = android.graphics.Color.BLACK; textSize = 26f; isAntiAlias = true }
            c.drawText(judul, 70f, 140f, p)
            isi.forEachIndexed { i, s -> c.drawText(s, 70f, 190f + i * 42f, p) }
            return b
        }

        // Pesan kesalahan terakhir pengenal tulisan (misalnya modul belum terunduh), atau null bila berhasil.
        @Volatile
        var galatTulisan: String? = null

        // Meminta Google Play mengunduh pengenal tulisan sekarang juga (bila belum ada di HP).
        fun siapkanPengenal(c: android.content.Context, kabar: (String) -> Unit) {
            try {
                val klien = com.google.android.gms.common.moduleinstall.ModuleInstall.getClient(c)
                klien.areModulesAvailable(pengenal).addOnSuccessListener { r ->
                    if (r.areModulesAvailable()) {
                        kabar("pengenal tulisan sudah ada di HP")
                    } else {
                        kabar("pengenal tulisan belum ada, minta diunduh")
                        val minta = com.google.android.gms.common.moduleinstall.ModuleInstallRequest.newBuilder()
                            .addApi(pengenal).build()
                        klien.installModules(minta)
                            .addOnSuccessListener { kabar("permintaan unduh pengenal tulisan diterima") }
                            .addOnFailureListener { e -> kabar("permintaan unduh gagal: " + (e.message ?: e.toString())) }
                    }
                }.addOnFailureListener { e -> kabar("cek pengenal tulisan gagal: " + (e.message ?: e.toString())) }
            } catch (e: Throwable) {
                kabar("cek pengenal tulisan tidak bisa: " + (e.message ?: e.toString()))
            }
        }

        // Membaca tulisan (Latin) di gambar langsung di HP, tanpa internet.
        fun bacaTulisan(b: Bitmap): Text? = try {
            val h = Tasks.await(pengenal.process(InputImage.fromBitmap(b, 0)), 20, TimeUnit.SECONDS)
            galatTulisan = null
            h
        } catch (e: Throwable) {
            galatTulisan = (e.cause ?: e).message ?: e.toString()
            null
        }

        fun barisDari(t: Text?): List<String> {
            val hasil = ArrayList<String>()
            t?.textBlocks?.forEach { blok -> blok.lines.forEach { hasil.add(it.text) } }
            return hasil
        }

        // Baris tulisan beserta kotak letaknya, untuk menyusun urutan kolom.
        fun barisKotak(t: Text?): List<Pindai.Baris> {
            val hasil = ArrayList<Pindai.Baris>()
            t?.textBlocks?.forEach { blok ->
                blok.lines.forEach { l ->
                    val b = l.boundingBox
                    hasil.add(Pindai.Baris(l.text, if (b != null) Kotak(b.left, b.top, b.right, b.bottom) else Kotak(0, hasil.size * 30, 1, hasil.size * 30 + 20)))
                }
            }
            return hasil
        }

        fun kotakDari(t: Text?): List<Kotak> = t?.textBlocks?.mapNotNull { blok ->
            // Blok yang sangat pendek (satu dua huruf) sering hanya bayangan, tidak dihitung.
            if (blok.text.count { it.isLetterOrDigit() } < 3) null
            else blok.boundingBox?.let { Kotak(it.left, it.top, it.right, it.bottom) }
        } ?: emptyList()

        fun jpeg(b: Bitmap, lebarMaks: Int = 1600, mutu: Int = 85): ByteArray {
            val skala = minOf(1f, lebarMaks.toFloat() / maxOf(b.width, b.height))
            val kecil = if (skala < 1f) Bitmap.createScaledBitmap(b, (b.width * skala).toInt(), (b.height * skala).toInt(), true) else b
            val keluar = ByteArrayOutputStream()
            kecil.compress(Bitmap.CompressFormat.JPEG, mutu, keluar)
            if (kecil != b) kecil.recycle()
            return keluar.toByteArray()
        }
    }
}
