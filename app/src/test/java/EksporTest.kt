package com.bangjoni.pembacaebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class EksporTest {
    private val isi = Isi(
        listOf("Bab Satu", "Kalimat pertama & <kedua>.", "بِسْمِ اللَّهِ الرَّحْمَنِ الرَّحِيمِ", "Bab Dua", "Penutup."),
        listOf(Bab(0, "Bab Satu"), Bab(3, "Bab Dua"))
    )

    private fun isiZip(b: ByteArray): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(b)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                m[e.name] = String(z.readBytes(), Charsets.UTF_8)
            }
        }
        return m
    }

    @Test
    fun arahTulisan() {
        assertTrue(Ekspor.kananKeKiri("بِسْمِ اللَّهِ"))
        assertFalse(Ekspor.kananKeKiri("Allah Ta'ala berfirman"))
    }

    @Test
    fun potongBagian() {
        val b = Ekspor.potong("Buku", isi, 2..4, "id")
        assertEquals(3, b.baris.size)
        assertEquals(listOf(Bab(1, "Bab Dua")), b.bab)
    }

    @Test
    fun html() {
        val h = Ekspor.html(Ekspor.potong("Buku", isi, 0..4, "id"))
        assertTrue(h.contains("&amp; &lt;kedua&gt;"))
        assertTrue(h.contains("<p dir=\"rtl\">بِسْمِ"))
        assertTrue(h.contains("<h2 dir=\"auto\">Bab Dua</h2>"))
    }

    @Test
    fun rtf() {
        val r = Ekspor.rtf(Ekspor.potong("Buku", isi, 0..4, "id"))
        assertTrue(r.startsWith("{\\rtf1"))
        assertTrue(r.contains("\\rtlpar"))
        assertTrue(r.all { it.code < 128 })
        assertTrue(r.contains("\\u1576?"))
    }

    @Test
    fun docx() {
        val z = isiZip(Ekspor.docx(Ekspor.potong("Buku", isi, 0..4, "id")))
        assertTrue(z.containsKey("[Content_Types].xml"))
        assertTrue(z.containsKey("word/styles.xml"))
        val d = z["word/document.xml"]!!
        assertTrue(d.contains("<w:bidi/>"))
        assertTrue(d.contains("Heading1"))
        assertTrue(d.contains("Kalimat pertama &amp; &lt;kedua&gt;."))
    }

    @Test
    fun epub() {
        val b = Ekspor.epub(Ekspor.potong("Buku", isi, 0..4, "id"))
        val z = isiZip(b)
        assertEquals("mimetype", z.keys.first())
        assertEquals("application/epub+zip", z["mimetype"])
        assertTrue(z.containsKey("OEBPS/bab001.xhtml"))
        assertTrue(z.containsKey("OEBPS/bab002.xhtml"))
        assertTrue(z["OEBPS/nav.xhtml"]!!.contains("Bab Dua"))
        // Kata "mimetype" harus tersimpan tanpa dimampatkan di awal berkas.
        assertEquals("mimetypeapplication/epub+zip", String(b, 30, 28, Charsets.US_ASCII))
    }
}
