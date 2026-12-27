package com.bangjoni.pembacaebook

import com.bangjoni.pembacaebook.CariBenda.Sasaran
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Logika4Test {
    @Test
    fun saringBendaYangSudahDikenal() {
        assertFalse(Saring.perluBenda("Chairs", listOf("chair", "tv")))
        assertTrue(Saring.perluBenda("wooden table", listOf("dining table")))
        assertTrue(Saring.perluBenda("rice cooker", emptyList()))
        assertFalse(Saring.perluBenda("", emptyList()))
        assertEquals("box", Saring.normal("Boxes"))
        assertEquals("glass", Saring.normal("glass"))
    }

    @Test
    fun saringWarnaUangKata() {
        assertFalse(Saring.perluWarna("cokelat", "cokelat"))
        assertTrue(Saring.perluWarna("cokelat", "krem"))
        assertTrue(Saring.perluWarna("merah", null))
        assertFalse(Saring.perluUang("IDR 50000", "IDR 50000"))
        assertTrue(Saring.perluUang("IDR 50000", "IDR 20000"))
        assertTrue(Saring.perluUang("USD 100", null))
        val p = Saring.saringPasangan(listOf("rnakan" to "makan", "bukn" to "buku"), mapOf("rnakan" to "makan"))
        assertEquals(listOf("bukn" to "buku"), p)
    }

    private val calon = listOf(
        Sasaran(CariBenda.JENIS_SAYA, "s1", "Dompet Saya") to listOf("Dompet Saya"),
        Sasaran(CariBenda.JENIS_80, "chair", "kursi") to listOf("chair", "kursi"),
        Sasaran(CariBenda.JENIS_80, "cell phone", "HP") to listOf("cell phone", "HP", "ponsel", "handphone"),
        Sasaran(CariBenda.JENIS_80, "cup", "gelas") to listOf("cup", "gelas", "cangkir"),
    )

    @Test
    fun cocokkanNamaBenda() {
        assertEquals("chair", CariBenda.cocokkan("Kursi", calon).kunci)
        assertEquals("cell phone", CariBenda.cocokkan("ponsel", calon).kunci)
        assertEquals("cup", CariBenda.cocokkan("cari gelas saya", calon).kunci)
        assertEquals("cup", CariBenda.cocokkan("gelasnya", calon).kunci)
        assertEquals("s1", CariBenda.cocokkan("dompet saya", calon).kunci)
        val ai = CariBenda.cocokkan("dompet cokelat", calon)
        assertEquals(CariBenda.JENIS_AI, ai.jenis)
        assertEquals("dompet cokelat", ai.nama)
        assertEquals(CariBenda.JENIS_AI, CariBenda.cocokkan("gelas merah", calon).jenis)
    }

    @Test
    fun arahDanBunyi() {
        val a = CariBenda.arah(0.2, 0.5, 0.1)
        assertEquals("kiri", a.datar)
        assertEquals("", a.tegak)
        assertTrue(CariBenda.arah(0.5, 0.5, 0.1).tengah)
        assertEquals("sangat_dekat", CariBenda.arah(0.5, 0.5, 0.6).jarak)
        assertEquals("atas", CariBenda.arah(0.8, 0.1, 0.01).tegak)
        assertEquals("jauh", CariBenda.arah(0.8, 0.1, 0.01).jarak)
        assertTrue(CariBenda.jedaBunyi(0.5, 0.5, 0.45) < CariBenda.jedaBunyi(0.1, 0.1, 0.02))
    }

    @Test
    fun jawabanAi() {
        val j = CariBenda.bacaJawabanAi("ADA\nx=left\ny=middle\ndistance=near\nDompet ada di atas meja.")
        assertTrue(j.ada)
        assertEquals("kiri", j.arah!!.datar)
        assertEquals("dekat", j.arah!!.jarak)
        assertEquals("Dompet ada di atas meja.", j.keterangan)
        val k = CariBenda.bacaJawabanAi("**TIDAK**\nHanya terlihat kursi dan meja.")
        assertFalse(k.ada)
        assertEquals("Hanya terlihat kursi dan meja.", k.keterangan)
    }

    @Test
    fun simpanTerakhir() {
        val s = Sasaran(CariBenda.JENIS_AI, "", "dompet cokelat")
        assertEquals(s, Sasaran.baca(s.simpan()))
        val l = CariBenda.tambahTerakhir(listOf(s, Sasaran(CariBenda.JENIS_80, "cup", "gelas")), Sasaran(CariBenda.JENIS_80, "cup", "gelas"))
        assertEquals(2, l.size)
        assertEquals("cup", l[0].kunci)
    }
}
