package com.bangjoni.pembacaebook

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import java.io.ByteArrayOutputStream

// Membuat PDF ukuran A4 dari isi buku. Tulisan Arab ditulis dari kanan ke kiri dengan huruf lebih besar.
object EksporPdf {
    private const val LEBAR = 595
    private const val TINGGI = 842
    private const val TEPI = 50f

    fun buat(b: Ekspor.Bagian, lapor: (Int) -> Unit = {}): ByteArray {
        val doc = PdfDocument()
        val lebarTeks = (LEBAR - 2 * TEPI).toInt()
        val biasa = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f; color = Color.BLACK }
        val arab = TextPaint(biasa).apply { textSize = 16f }
        val judul = TextPaint(biasa).apply { textSize = 20f; isFakeBoldText = true }
        val bab = TextPaint(biasa).apply { textSize = 15f; isFakeBoldText = true }
        val nomor = TextPaint(biasa).apply { textSize = 9f; color = Color.DKGRAY; textAlign = Paint.Align.CENTER }
        var hal: PdfDocument.Page? = null
        var no = 0
        var y = 0f
        fun tutupHalaman() {
            hal?.let {
                it.canvas.drawText(no.toString(), LEBAR / 2f, TINGGI - TEPI / 2f, nomor)
                doc.finishPage(it)
            }
            hal = null
        }
        fun halamanBaru() {
            tutupHalaman()
            no++
            hal = doc.startPage(PdfDocument.PageInfo.Builder(LEBAR, TINGGI, no).create())
            y = TEPI
        }
        fun tulis(s: String, cat: TextPaint, rtl: Boolean, spasiBawah: Float) {
            if (s.isEmpty()) return
            val lay = StaticLayout.Builder.obtain(s, 0, s.length, cat, lebarTeks)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setTextDirection(if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .setLineSpacing(0f, if (rtl) 1.35f else 1.2f)
                .setIncludePad(true)
                .build()
            var baris = 0
            while (baris < lay.lineCount) {
                if (hal == null || y + (lay.getLineBottom(baris) - lay.getLineTop(baris)) > TINGGI - TEPI) halamanBaru()
                val atas = lay.getLineTop(baris)
                var akhir = baris
                while (akhir < lay.lineCount && y + (lay.getLineBottom(akhir) - atas) <= TINGGI - TEPI) akhir++
                if (akhir == baris) akhir = baris + 1
                val bawah = lay.getLineBottom(akhir - 1)
                val c = hal!!.canvas
                c.save()
                c.translate(TEPI, y - atas)
                c.clipRect(0f, atas.toFloat(), lebarTeks.toFloat(), bawah.toFloat())
                lay.draw(c)
                c.restore()
                y += (bawah - atas)
                baris = akhir
                if (baris < lay.lineCount) halamanBaru()
            }
            y += spasiBawah
        }
        halamanBaru()
        tulis(b.judul, judul, Ekspor.kananKeKiri(b.judul), 18f)
        val judulBab = b.bab.map { it.baris }.toSet()
        for ((i, s) in b.baris.withIndex()) {
            val rtl = Ekspor.kananKeKiri(s)
            when {
                i in judulBab -> tulis(s, bab, rtl, 8f)
                rtl -> tulis(s, arab, true, 8f)
                else -> tulis(s, biasa, false, 6f)
            }
            if (i % 200 == 0) lapor(i)
        }
        tutupHalaman()
        val keluar = ByteArrayOutputStream()
        try {
            doc.writeTo(keluar)
        } finally {
            doc.close()
        }
        return keluar.toByteArray()
    }
}
