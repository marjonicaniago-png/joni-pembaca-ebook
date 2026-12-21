package com.bangjoni.pembacaebook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class PdfTerkunci : Exception()

// Hasil membaca PDF: teks per halaman. Halaman kosong berarti halaman gambar (hasil scan).
class HasilPdf(val halaman: MutableList<List<String>>, val daftarIsi: List<Pair<Int, String>>, var sudahOcr: Boolean = false) {
    // Halaman yang sudah dibaca ulang dengan AI, supaya tidak dikirim lagi.
    val halamanAi: MutableSet<Int> = HashSet()
    // Penyedia AI yang membaca tiap halaman (gemini/groq).
    val penyediaAi: MutableMap<Int, String> = HashMap()
    // Halaman yang dikembalikan ke tulisan asli; tidak dikerjakan AI otomatis lagi.
    val tolakAi: MutableSet<Int> = HashSet()
    val halamanKosong: List<Int> get() = halaman.indices.filter { i -> halaman[i].sumOf { it.count { c -> c.isLetterOrDigit() } } < 15 }
}

object PdfBaca {
    @Volatile
    private var siap = false

    private fun siapkan(c: Context) {
        if (!siap) {
            PDFBoxResourceLoader.init(c.applicationContext)
            siap = true
        }
    }

    fun baca(c: Context, b: ByteArray): HasilPdf {
        siapkan(c)
        val doc = try {
            PDDocument.load(b)
        } catch (e: InvalidPasswordException) {
            throw PdfTerkunci()
        }
        try {
            val s = PDFTextStripper()
            val n = doc.numberOfPages
            val halaman = ArrayList<List<String>>(n)
            for (p in 1..n) {
                s.startPage = p
                s.endPage = p
                val teks = try {
                    s.getText(doc)
                } catch (e: Exception) {
                    ""
                }
                halaman.add(Logika.pecahBaris(Format.normalkan(teks)))
            }
            val isi = ArrayList<Pair<Int, String>>()
            try {
                fun jelajah(node: PDOutlineNode, dalam: Int) {
                    for (item in node.children()) {
                        val judul = item.title?.trim() ?: ""
                        val hal = try {
                            item.findDestinationPage(doc)?.let { doc.pages.indexOf(it) } ?: -1
                        } catch (e: Exception) {
                            -1
                        }
                        val kosong = Regex("^(blank( page)?|untitled|halaman kosong|page \\d+|\\d+)$", RegexOption.IGNORE_CASE).matches(judul)
                        if (judul != "" && !kosong && hal >= 0) isi.add(hal to judul)
                        if (dalam < 2) jelajah(item, dalam + 1)
                    }
                }
                doc.documentCatalog.documentOutline?.let { jelajah(it, 0) }
            } catch (e: Throwable) {
            }
            return HasilPdf(halaman, isi.sortedBy { it.first })
        } finally {
            try {
                doc.close()
            } catch (e: Exception) {
            }
        }
    }

    // Tulisan asli satu halaman, langsung dari berkas PDF (sebelum diperbaiki AI).
    fun bacaHalamanAsli(c: Context, b: ByteArray, idx: Int): List<String> {
        siapkan(c)
        val doc = PDDocument.load(b)
        try {
            val s = PDFTextStripper()
            s.startPage = idx + 1
            s.endPage = idx + 1
            return Logika.pecahBaris(Format.normalkan(s.getText(doc)))
        } finally {
            try {
                doc.close()
            } catch (e: Exception) {
            }
        }
    }

    // Menyusun buku dari halaman-halaman: kepala/kaki halaman dibuang, daftar isi PDF dipakai bila ada.
    fun keIsi(h: HasilPdf): Isi {
        val (baris, awal) = Format.gabungHalaman(h.halaman)
        val bab = ArrayList<Bab>()
        for ((hal, judul) in h.daftarIsi) {
            if (hal !in awal.indices) continue
            val i = awal[hal]
            if (i < baris.size && bab.none { it.baris == i }) bab.add(Bab(i, Logika.potong(judul, 80)))
        }
        return Isi(baris, if (bab.isEmpty()) Logika.deteksiBab(baris) else bab.sortedBy { it.baris })
    }

    // ---------- OCR: membaca halaman gambar dengan pengenal tulisan Google ----------

    val SKRIP = listOf("latn", "zh", "ja", "ko", "hi")

    private fun pengenal(skrip: String): TextRecognizer = when (skrip) {
        "zh" -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        "ja" -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        "ko" -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
        "hi" -> TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
        else -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    class Kemajuan(val ke: Int, val dari: Int, val menunggu: Boolean)

    // Mengisi halaman kosong dengan hasil OCR. Berhenti bila batal() bernilai benar.
    fun ocr(berkas: File, h: HasilPdf, skrip: String, lapor: (Kemajuan) -> Unit, batal: () -> Boolean) {
        val kosong = h.halamanKosong
        if (kosong.isEmpty()) return
        val p = pengenal(skrip)
        try {
            ParcelFileDescriptor.open(berkas, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { r ->
                    for ((ke, idx) in kosong.withIndex()) {
                        if (batal()) return
                        lapor(Kemajuan(ke + 1, kosong.size, false))
                        if (idx >= r.pageCount) continue
                        val bmp = r.openPage(idx).use { hal ->
                            val skala = (1800f / maxOf(hal.width, 1)).coerceIn(1f, 4f)
                            val w = (hal.width * skala).toInt().coerceAtMost(3000)
                            val t = (hal.height * skala).toInt().coerceAtMost(4200)
                            val b = Bitmap.createBitmap(w, t, Bitmap.Config.ARGB_8888)
                            b.eraseColor(Color.WHITE)
                            hal.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            b
                        }
                        try {
                            val gambar = InputImage.fromBitmap(bmp, 0)
                            var hasil: com.google.mlkit.vision.text.Text? = null
                            var coba = 0
                            // Komponen OCR diunduh Google Play Services saat pertama dipakai, jadi ditunggu sampai siap.
                            while (hasil == null && coba < 40 && !batal()) {
                                try {
                                    hasil = Tasks.await(p.process(gambar), 60, TimeUnit.SECONDS)
                                } catch (e: Exception) {
                                    val pesan = (e.cause?.message ?: e.message ?: "").lowercase()
                                    if (pesan.contains("download") || pesan.contains("waiting") || pesan.contains("unavailable")) {
                                        coba++
                                        lapor(Kemajuan(ke + 1, kosong.size, true))
                                        Thread.sleep(5000)
                                    } else throw e
                                }
                            }
                            val baris = ArrayList<String>()
                            hasil?.textBlocks?.forEach { blok -> blok.lines.forEach { baris.add(it.text) } }
                            h.halaman[idx] = Logika.pecahBaris(baris.joinToString("\n"))
                        } finally {
                            bmp.recycle()
                        }
                    }
                }
            }
        } finally {
            try {
                p.close()
            } catch (e: Exception) {
            }
        }
    }

    // ---------- AI: halaman dijadikan gambar lalu dibaca Gemini atau Groq ----------

    class KemajuanAi(val ke: Int, val dari: Int, val tungguDetik: Int, val penyedia: String)

    private fun gambarJpeg(r: PdfRenderer, idx: Int): ByteArray {
        val bmp = r.openPage(idx).use { hal ->
            val skala = (1600f / maxOf(hal.width, 1)).coerceIn(1f, 4f)
            val w = (hal.width * skala).toInt().coerceAtMost(2000)
            val t = (hal.height * skala).toInt().coerceAtMost(2800)
            val b = Bitmap.createBitmap(w, t, Bitmap.Config.ARGB_8888)
            b.eraseColor(Color.WHITE)
            hal.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            b
        }
        try {
            val keluar = java.io.ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 82, keluar)
            return keluar.toByteArray()
        } finally {
            bmp.recycle()
        }
    }

    // Membaca ulang halaman-halaman dengan AI. Setiap halaman yang selesai langsung disimpan lewat simpanSela.
    fun ai(c: Context, berkas: File, h: HasilPdf, daftar: List<Int>, lapor: (KemajuanAi) -> Unit, batal: () -> Boolean, simpanSela: () -> Unit, hanya: String? = null): Int {
        var jadi = 0
        // Tulisan asli PDF dibaca juga, untuk Gabung Pintar: Latin dari PDF, Arab dari AI.
        siapkan(c)
        val dokAsli = try {
            PDDocument.load(berkas)
        } catch (e: Throwable) {
            null
        }
        try {
        ParcelFileDescriptor.open(berkas, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                for ((ke, idx) in daftar.withIndex()) {
                    if (batal()) return jadi
                    if (idx !in 0 until minOf(r.pageCount, h.halaman.size)) continue
                    lapor(KemajuanAi(ke + 1, daftar.size, 0, ""))
                    val jpeg = gambarJpeg(r, idx)
                    val hasil = try {
                        Ai.bacaGambar(c, jpeg, { d -> lapor(KemajuanAi(ke + 1, daftar.size, d, "")) }, batal, hanya)
                    } catch (e: InterruptedException) {
                        return jadi
                    }
                    val baru = Logika.pecahBaris(Format.normalkan(hasil.teks))
                    // AI tidak menemukan tulisan padahal halaman punya tulisan: tulisan lama tidak dihapus.
                    if (baru.isEmpty() && h.halaman[idx].sumOf { it.count { ch -> ch.isLetter() } } >= 15) {
                        lapor(KemajuanAi(ke + 1, daftar.size, -1, hasil.penyedia))
                        continue
                    }
                    val asli = dokAsli?.let { d ->
                        try {
                            val st = PDFTextStripper()
                            st.startPage = idx + 1
                            st.endPage = idx + 1
                            Logika.pecahBaris(Format.normalkan(st.getText(d)))
                        } catch (e: Throwable) {
                            null
                        }
                    }
                    h.halaman[idx] = asli?.let { Format.gabungPintar(it, baru) } ?: baru
                    h.halamanAi.add(idx)
                    h.penyediaAi[idx] = hasil.penyedia
                    h.tolakAi.remove(idx)
                    jadi++
                    simpanSela()
                    lapor(KemajuanAi(ke + 1, daftar.size, 0, hasil.penyedia))
                }
            }
        }
        } finally {
            try {
                dokAsli?.close()
            } catch (e: Throwable) {
            }
        }
        return jadi
    }

    // Halaman yang perlu dibantu AI: kosong (gambar) atau tulisan Arabnya rusak.
    fun halamanRusak(h: HasilPdf): List<Int> = h.halaman.indices.filter { i ->
        i !in h.halamanAi && i !in h.tolakAi && (h.halaman[i].sumOf { it.count { c -> c.isLetterOrDigit() } } < 15 || h.halaman[i].any { Format.arabRusak(it) })
    }

    // ---------- simpanan hasil, supaya PDF besar dan hasil OCR tidak diulang ----------

    private fun berkasSimpan(c: Context, kunci: String, ukuran: Int): File {
        val md = MessageDigest.getInstance("SHA-1").digest((kunci + "#" + ukuran).toByteArray())
        val nama = md.joinToString("") { "%02x".format(it) }
        return File(File(c.filesDir, "pdf").apply { mkdirs() }, "$nama.txt")
    }

    fun ambilSimpanan(c: Context, kunci: String, ukuran: Int): HasilPdf? = try {
        val f = berkasSimpan(c, kunci, ukuran)
        if (!f.exists()) null else {
            val halaman = ArrayList<List<String>>()
            val isi = ArrayList<Pair<Int, String>>()
            var kini = ArrayList<String>()
            var ocr = false
            val aiSet = HashSet<Int>()
            val penyedia = HashMap<Int, String>()
            val tolak = HashSet<Int>()
            for (b in f.readLines(Charsets.UTF_8)) {
                when {
                    b == "\u0002ocr" -> ocr = true
                    b.startsWith("\u0003ai\t") -> b.substring(4).split('\t').let { x ->
                        x[0].toIntOrNull()?.let { i ->
                            aiSet.add(i)
                            if (x.size > 1) penyedia[i] = x[1]
                        }
                    }
                    b.startsWith("\u0003asli\t") -> b.substring(6).toIntOrNull()?.let { tolak.add(it) }
                    b == "\u000C" -> {
                        halaman.add(kini)
                        kini = ArrayList()
                    }
                    b.startsWith("\u0001") -> b.substring(1).split('\t', limit = 2).let { if (it.size == 2) isi.add((it[0].toIntOrNull() ?: 0) to it[1]) }
                    else -> kini.add(b)
                }
            }
            HasilPdf(halaman, isi, ocr).also {
                it.halamanAi.addAll(aiSet)
                it.penyediaAi.putAll(penyedia)
                it.tolakAi.addAll(tolak)
            }
        }
    } catch (e: Exception) {
        null
    }

    fun simpan(c: Context, kunci: String, ukuran: Int, h: HasilPdf) {
        try {
            val sb = StringBuilder()
            if (h.sudahOcr) sb.append("\u0002ocr\n")
            for (i in h.halamanAi.sorted()) sb.append("\u0003ai\t").append(i).append('\t').append(h.penyediaAi[i] ?: "").append('\n')
            for (i in h.tolakAi.sorted()) sb.append("\u0003asli\t").append(i).append('\n')
            for ((hal, j) in h.daftarIsi) sb.append('\u0001').append(hal).append('\t').append(j.replace('\n', ' ')).append('\n')
            for (hal in h.halaman) {
                for (b in hal) sb.append(b.replace('\u000C', ' ')).append('\n')
                sb.append('\u000C').append('\n')
            }
            berkasSimpan(c, kunci, ukuran).writeText(sb.toString(), Charsets.UTF_8)
        } catch (e: Exception) {
        }
    }

    // PdfRenderer butuh berkas sungguhan; PDF dari tempat lain disalin dulu ke folder sementara.
    fun berkasUntuk(c: Context, u: Uri, b: ByteArray): File {
        if (u.scheme == "file") u.path?.let { val f = File(it); if (f.exists()) return f }
        val f = File(c.cacheDir, "ocr.pdf")
        f.writeBytes(b)
        return f
    }
}
