package com.bangjoni.pembacaebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class Logika3Test {
    @Test
    fun sidikBolakBalik() {
        val v = FloatArray(1024) { Math.sin(it * 0.37).toFloat() }
        val s = Awan2.kodeSidik(v)
        assertTrue(s.length < 4000)
        val w = Awan2.bacaSidik(s)
        assertEquals(1024, w.size)
        assertTrue(Cocok.kosinus(v, w) > 0.999)
    }

    @Test
    fun nomorDokumen() {
        assertEquals(20444L, Awan2.hari(20444L * 86400000L + 5000))
        assertEquals("abc_20444_7", Awan2.nomorDok("abc", 20444, 7))
    }

    @Test
    fun tandaAi() {
        val (sisa, tag) = Awan2.pisahTag("Di depan ada rice cooker putih.\nTAG: rice cooker | penanak nasi | White")
        assertEquals("Di depan ada rice cooker putih.", sisa)
        assertNotNull(tag)
        assertEquals("rice cooker", tag!!.benda)
        assertEquals("penanak nasi", tag.lokal)
        assertEquals("white", tag.warna)
        assertNull(Awan2.pisahTag("Tanpa tanda sama sekali.").second)
        assertEquals("kipas angin", Awan2.pisahTag("**TAG:** fan | kipas angin | blue").second!!.lokal)
        // Tanda rusak dibuang dari ucapan, tetapi tidak dipakai.
        val (s2, t2) = Awan2.pisahTag("Halo.\nTAG: rusak")
        assertEquals("Halo.", s2)
        assertNull(t2)
    }

    @Test
    fun pasanganKataSalahBaca() {
        val hp = "Ilmu adalah cahaya yang menerangi hatl manusia dan jalan kehidupan kita"
        val ai = "Ilmu adalah cahaya yang menerangi hati manusia dan jalan kehidupan kita"
        assertEquals(listOf("hatl" to "hati"), Awan2.pasanganKata(hp, ai))
        // Kalimat yang benar-benar lain tidak dipasangkan.
        assertTrue(Awan2.pasanganKata("satu dua tiga", "kucing makan ikan").isEmpty())
        // Angka tidak dipelajari.
        assertTrue(Awan2.pasanganKata("halaman 12 ini", "halaman 13 ini").isEmpty())
    }

    @Test
    fun perbaikiKata() {
        val k = mapOf("hatl" to "hati", "rnakan" to "makan")
        assertEquals("Hati yang bersih, makan HATI", Awan2.perbaikiKata("Hatl yang bersih, rnakan HATL", k))
        assertEquals("tidak berubah", Awan2.perbaikiKata("tidak berubah", k))
    }

    @Test
    fun kepalaBenda() {
        val dim = 4
        val o = ByteArrayOutputStream()
        val d = DataOutputStream(o)
        d.write("JKP1".toByteArray())
        d.writeInt(2)
        d.writeInt(dim)
        d.writeUTF("rice cooker"); d.writeInt(1); d.writeUTF("id"); d.writeUTF("penanak nasi")
        d.writeUTF("prayer mat"); d.writeInt(0)
        val w = floatArrayOf(10f, 0f, 0f, 0f, 0f, 10f, 0f, 0f)
        for (x in w) d.writeFloat(x)
        d.writeFloat(0f); d.writeFloat(0f)
        val k = Awan2.bacaKepala(o.toByteArray())!!
        val (i, p) = Awan2.ramal(k, floatArrayOf(1f, 0f, 0f, 0f))!!
        assertEquals(0, i)
        assertTrue(p > 0.99f)
        assertEquals("penanak nasi", Awan2.namaKelas(k, 0, "id"))
        assertEquals("rice cooker", Awan2.namaKelas(k, 0, "en"))
        assertEquals("prayer mat", Awan2.namaKelas(k, 1, "id"))
        assertNull(Awan2.bacaKepala("XXXX".toByteArray()))
    }

    @Test
    fun warnaBelajar() {
        val merah = Awan2.keLab(200, 30, 30)
        val titik = listOf(Awan2.TitikWarna("merah", merah[0], merah[1], merah[2]))
        assertEquals("merah", Awan2.warnaBelajar(titik, 205, 35, 28))
        assertNull(Awan2.warnaBelajar(titik, 20, 30, 200))
        assertEquals("abu_tua", Awan2.kunciWarna("Dark Grey"))
        assertEquals("biru_tua", Awan2.kunciWarna("navy"))
        assertEquals("krem", Awan2.kunciWarna("beige"))
        assertNull(Awan2.kunciWarna("striped"))
        // Warna hasil belajar didahulukan, aturan bawaan untuk sisanya.
        val l = Sekitar2.warnaTerbanyak(IntArray(10) { 0xFF102030.toInt() }) { _, _, _ -> "biru_tua" }
        assertEquals(listOf("biru_tua"), l)
    }

    @Test
    fun labelUang() {
        assertEquals("100000", Awan2.angkaPolos(100000.0))
        assertEquals("0.5", Awan2.angkaPolos(0.50))
        assertEquals("USD" to 20.0, Awan2.uangDariLabel("USD 20"))
        assertNull(Awan2.uangDariLabel("uang 20"))
    }
}
