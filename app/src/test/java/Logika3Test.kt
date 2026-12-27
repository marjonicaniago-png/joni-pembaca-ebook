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

    @Test
    fun cocokkanAiUang() {
        assertEquals(Rupiah.AI_PASTI, Rupiah.cocokkanAi(100000, setOf(100000, 1000), null))
        assertEquals(Rupiah.AI_KEMUNGKINAN, Rupiah.cocokkanAi(10000, emptySet(), null))
        // Kejadian Joni: AI bilang Rp10.000, padahal bukti HP menunjuk Rp100.000 atau Rp50.000.
        assertEquals(Rupiah.AI_RAGU, Rupiah.cocokkanAi(10000, setOf(100000), null))
        assertEquals(Rupiah.AI_RAGU, Rupiah.cocokkanAi(10000, setOf(10000), 50000))
    }

    private fun jtb(ukuran: Long, kendali: List<LongArray>, selisih: ByteArray, tambah: ByteArray): ByteArray {
        fun z(b: ByteArray): ByteArray {
            val o = ByteArrayOutputStream()
            java.util.zip.DeflaterOutputStream(o).use { it.write(b) }
            return o.toByteArray()
        }
        val k = ByteArrayOutputStream()
        DataOutputStream(k).use { d -> for (t in kendali) for (x in t) d.writeLong(x) }
        val ck = z(k.toByteArray()); val cs = z(selisih); val ct = z(tambah)
        val o = ByteArrayOutputStream()
        DataOutputStream(o).use { d ->
            d.write("JTB1".toByteArray()); d.writeLong(ukuran); d.writeLong(ck.size.toLong()); d.writeLong(cs.size.toLong()); d.writeLong(ct.size.toLong())
            d.write(ck); d.write(cs); d.write(ct)
        }
        return o.toByteArray()
    }

    @Test
    fun tambalanDirakit() {
        val lama = ByteArray(200_000) { (it * 7 % 251).toByte() }
        // Baru: 150000 bita dari lama (dua bita berubah), 1000 bita baru, lalu 40000 bita lama dari posisi 10 (mundur).
        val baru = ByteArrayOutputStream()
        val bag1 = lama.copyOfRange(0, 150_000); bag1[5] = 99; bag1[149_999] = 1
        val sisip = ByteArray(1000) { (it % 13).toByte() }
        val bag3 = lama.copyOfRange(10, 40_010)
        baru.write(bag1); baru.write(sisip); baru.write(bag3)
        val b = baru.toByteArray()
        val sel = ByteArray(150_000 + 40_000)
        for (i in 0 until 150_000) sel[i] = (bag1[i] - lama[i]).toByte()
        val kendali = listOf(longArrayOf(150_000, 1000, 10 - 150_000L), longArrayOf(40_000, 0, 0))
        val d = java.nio.file.Files.createTempDirectory("tb").toFile()
        val fl = java.io.File(d, "lama"); fl.writeBytes(lama)
        val ft = java.io.File(d, "t"); ft.writeBytes(jtb(b.size.toLong(), kendali, sel, sisip))
        val fk = java.io.File(d, "k")
        Tambal.terapkan(fl, ft, fk)
        assertTrue(fk.readBytes().contentEquals(b))
        // Tambalan rusak ditolak, tidak menghasilkan berkas yang dianggap benar.
        ft.writeBytes("XXXX".toByteArray() + ByteArray(40))
        var gagal = false
        try { Tambal.terapkan(fl, ft, fk) } catch (e: Tambal.GagalTambal) { gagal = true }
        assertTrue(gagal)
    }

    @Test
    fun tabelDanLabel() {
        val tabel = listOf("DAFTAR HARGA", "Beras 5 kg Rp 75.000", "Gula 1 kg Rp 18.000", "Minyak 2 L Rp 36.000", "Telur Rp 28.000")
        assertTrue(Kamera2.miripTabel(tabel))
        assertTrue(!Kamera2.miripTabel(listOf("Ilmu adalah cahaya yang menerangi hati manusia dan jalan hidup", "kita setiap hari tanpa henti maka belajarlah", "dengan sabar", "agar hidup penuh berkah")))
        val hp = "DAFTAR HARGA Beras 5 kg Rp 75.000 Gula 1 kg Rp 18.000 Minyak 2 L Rp 36.000 Telur 1 kg Rp 28.000 Kopi 200 g Rp 15.000 toko berkah"
        val ai = "Daftar harga, 5 baris\n1. Barang: Beras 5 kg; Harga: Rp 75.000\n2. Barang: Gula 1 kg; Harga: Rp 18.000\n3. Barang: Minyak; Harga: Rp 36.000\n4. Barang: Telur; Harga: Rp 28.000\n5. Barang: Kopi; Harga: Rp 15.000"
        assertTrue(Kamera2.aiMasukAkalTulisan(hp, ai))
        assertTrue(!Kamera2.aiMasukAkalTulisan(hp + " pembeli tetap senang datang kembali setiap minggu", "Selamat datang di rumah sakit umum daerah, ruang tunggu pasien poliklinik"))
    }
}
