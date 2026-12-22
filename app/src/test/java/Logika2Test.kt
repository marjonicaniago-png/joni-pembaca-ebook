package com.bangjoni.pembacaebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Logika2Test {
    private fun b(t: String, l: Int, a: Int, r: Int) = Pindai.Baris(t, Kotak(l, a, r, a + 20))

    @Test
    fun duaKolom() {
        // Dua halaman/kolom: kiri x 20..280, kanan x 320..580, ML Kit mengembalikan urutan acak.
        val baris = listOf(
            b("kanan satu", 320, 100, 580), b("kiri satu", 20, 100, 280), b("kiri dua", 20, 130, 270),
            b("kanan dua", 330, 130, 570), b("kiri tiga", 20, 160, 280), b("kanan tiga", 320, 160, 560),
            b("kanan empat", 320, 190, 580), b("kiri empat", 25, 190, 260)
        )
        val (urut, dua) = Pindai.susun(baris, 600)
        assertTrue(dua)
        assertEquals(listOf("kiri satu", "kiri dua", "kiri tiga", "kiri empat", "kanan satu", "kanan dua", "kanan tiga", "kanan empat"), urut)
        // Dengan judul di atas dan nomor halaman di bawah yang melintasi celah (seperti di halaman buku sungguhan).
        val lengkap = baris + listOf(b("SABAR DAN SYUKUR", 200, 40, 420), b("12", 290, 300, 310))
        val (u3, d3) = Pindai.susun(lengkap, 600)
        assertTrue(d3)
        assertEquals(listOf("SABAR DAN SYUKUR", "kiri satu", "kiri dua", "kiri tiga", "kiri empat", "kanan satu", "kanan dua", "kanan tiga", "kanan empat", "12"), u3)
        // Satu kolom: baris panjang melintasi tengah, tetap urut dari atas.
        val satu = listOf(b("dua", 20, 130, 580), b("satu", 20, 100, 580), b("tiga", 20, 160, 580), b("empat", 20, 190, 580),
            b("lima", 20, 220, 580), b("enam", 20, 250, 580))
        val (u2, d2) = Pindai.susun(satu, 600)
        assertFalse(d2)
        assertEquals(listOf("satu", "dua", "tiga", "empat", "lima", "enam"), u2)
    }

    @Test
    fun bersihkanHalaman() {
        assertTrue(Pindai.nomorHalaman("12"))
        assertTrue(Pindai.nomorHalaman("- 12 -"))
        assertTrue(Pindai.nomorHalaman("Halaman 7"))
        assertTrue(Pindai.nomorHalaman("xii"))
        assertFalse(Pindai.nomorHalaman("Bab 3 Sabar"))
        val (h1, kepala) = Pindai.bersihkan(listOf("TETAPLAH ISTIQAMAH", "Orang yang sabar ke-", "mudian mendapat pahala.", "12"), null)
        assertEquals(listOf("TETAPLAH ISTIQAMAH", "Orang yang sabar kemudian", "mendapat pahala."), h1)
        assertEquals("TETAPLAH ISTIQAMAH", kepala)
        // Halaman berikutnya: judul berulang di atas dibuang.
        val (h2, _) = Pindai.bersihkan(listOf("13", "Tetaplah Istiqamah", "Baris pertama isi.", "Baris kedua isi."), kepala)
        assertEquals(listOf("Baris pertama isi.", "Baris kedua isi."), h2)
        // Tanda hubung yang bukan potongan kata (huruf besar sesudahnya) tidak disambung.
        val (h3, _) = Pindai.bersihkan(listOf("Kota Pekan-", "Baru itu indah"), null)
        assertEquals(listOf("Kota Pekan-", "Baru itu indah"), h3)
    }

    @Test
    fun ketajamanDanSkor() {
        val w = 20
        val h = 20
        val rata = IntArray(w * h) { 128 }
        val kotak = IntArray(w * h) { i -> if ((i / w + i % w) % 2 == 0) 0 else 255 }
        assertEquals(0.0, Pindai.ketajaman(rata, w, h), 0.001)
        assertTrue(Pindai.ketajaman(kotak, w, h) > 1000)
        val pas = Pindai.skor(listOf(Kotak(60, 80, 540, 720)), 600, 800)
        val terpotong = Pindai.skor(listOf(Kotak(0, 80, 400, 720)), 600, 800)
        val kecil = Pindai.skor(listOf(Kotak(250, 350, 350, 450)), 600, 800)
        assertTrue(pas > 0.8)
        assertTrue(terpotong < pas)
        assertTrue(kecil < pas)
        assertEquals(0.0, Pindai.skor(emptyList(), 600, 800), 0.0)
    }

    @Test
    fun qris() {
        fun tlv(t: String, v: String) = t + "%02d".format(v.length) + v
        val tanpaCrc = tlv("00", "01") + tlv("01", "11") + tlv("26", tlv("00", "ID.CO.GOPAY.WWW") + tlv("01", "936009140000000000")) +
            tlv("51", tlv("00", "ID.CO.QRIS.WWW") + tlv("02", "ID1020000000000")) + tlv("52", "5812") + tlv("53", "360") +
            tlv("58", "ID") + tlv("59", "PELITA MASSAGE") + tlv("60", "PEKANBARU") + tlv("61", "28111") + "6304"
        val s = tanpaCrc + "%04X".format(Qris.crc16(tanpaCrc))
        val i = Qris.baca(s)
        assertNotNull(i)
        assertEquals("PELITA MASSAGE", i!!.nama)
        assertEquals("PEKANBARU", i.kota)
        assertNull(i.nominal)
        assertTrue(i.crcSah)
        // Isi diubah: CRC tidak cocok.
        val palsu = s.replace("PELITA MASSAGE", "PELITA MASSAGF")
        assertFalse(Qris.baca(palsu)!!.crcSah)
        assertNull(Qris.baca("https://contoh.com"))
        // Contoh resmi CRC-16/CCITT-FALSE: "123456789" = 29B1.
        assertEquals(0x29B1, Qris.crc16("123456789"))
    }

    @Test
    fun susunKalimat() {
        assertEquals(12, Susun.jam(0.5))
        assertEquals(11, Susun.jam(0.0))
        assertEquals(1, Susun.jam(1.0))
        val nama = mapOf("cup" to "gelas", "dining table" to "meja makan", "person" to "orang", "cat" to "kucing")
        val warna = mapOf("biru" to "biru", "putih" to "putih", "cokelat" to "cokelat")
        val b = listOf(
            Susun.Benda("cup", Kotak(40, 300, 100, 380), "biru"),
            Susun.Benda("dining table", Kotak(0, 250, 480, 640), "cokelat"),
            Susun.Benda("cup", Kotak(380, 300, 440, 380), "putih"),
            Susun.Benda("cat", Kotak(200, 100, 280, 160), null)
        )
        val k = Susun.kalimat(b, 480, 640, 4, { nama[it] ?: it }, { warna[it] ?: it }, true)
        assertEquals("Di depan ada sebuah meja makan cokelat di arah jam 12, dekat; 2 gelas (biru dan putih) di arah jam 1, 11; seekor kucing di arah jam 12, jauh.", k)
        val en = Susun.kalimat(listOf(Susun.Benda("person", Kotak(200, 100, 280, 600), null)), 480, 640, 4, { it }, { it }, false)
        assertEquals("In front: a person at 12 o'clock, near.", en)
        assertEquals("", Susun.kalimat(emptyList(), 480, 640, 4, { it }, { it }, true))
    }

    @Test
    fun cocokBenda() {
        val a = floatArrayOf(1f, 0f, 0f)
        val a2 = floatArrayOf(0.95f, 0.1f, 0f)
        val c = floatArrayOf(0f, 1f, 0f)
        assertEquals(1.0, Cocok.kosinus(a, a), 1e-9)
        assertEquals(0.0, Cocok.kosinus(a, c), 1e-9)
        val sA = Cocok.skor(a2, listOf(a, a2))
        val sC = Cocok.skor(a2, listOf(c))
        val h = Cocok.putuskan(listOf(sA, sC))
        assertNotNull(h)
        assertEquals(0, h!!.indeks)
        assertTrue(h.pasti)
        // Dua benda sama-sama mirip: tidak diputuskan.
        assertNull(Cocok.putuskan(listOf(0.9, 0.89)))
        assertNull(Cocok.putuskan(listOf(0.5, 0.1)))
        val m = Cocok.putuskan(listOf(0.78, 0.2))
        assertFalse(m!!.pasti)
    }

    @Test
    fun rupiahTigaBukti() {
        // Tulisan.
        val t1 = Rupiah.bacaTulisan("BANK INDONESIA SERATUS RIBU RUPIAH 100000")
        assertEquals(100000, t1.kata)
        assertEquals(100000, t1.angka)
        val t2 = Rupiah.bacaTulisan("10000")
        assertNull(t2.kata)
        assertEquals(10000, t2.angka)
        // Angka berbeda-beda (ada yang terpotong): angka tidak dipakai.
        assertNull(Rupiah.bacaTulisan("100000 10000").angka)
        assertTrue(Rupiah.bacaTulisan("500 RUPIAH").logam)
        // Kasus Joni: angka 0 tertutup jari, terbaca 10000, tetapi warna dan sidik menunjuk 100000: yang disebut 100000.
        assertEquals(100000, Rupiah.putuskan(Rupiah.Bukti(null, 10000, 100000, 100000, false)))
        // Angka saja tanpa bukti lain: belum yakin.
        assertNull(Rupiah.putuskan(Rupiah.Bukti(null, 10000, null, null, false)))
        assertNull(Rupiah.putuskan(Rupiah.Bukti(null, 1000, null, null, false)))
        // Angka dan warna cocok: disebut.
        assertEquals(10000, Rupiah.putuskan(Rupiah.Bukti(null, 10000, 10000, null, false)))
        // Angka dan warna cocok, tetapi sidik yakin menunjuk nominal lain: belum yakin.
        assertNull(Rupiah.putuskan(Rupiah.Bukti(null, 10000, 10000, 100000, true)))
        // Tiga bukti berbeda semua: belum yakin.
        assertNull(Rupiah.putuskan(Rupiah.Bukti(null, 10000, 50000, 100000, false)))
        // Tulisan nominal dipercaya.
        assertEquals(100000, Rupiah.putuskan(Rupiah.Bukti(100000, 10000, null, null, false)))
        // Tulisan nominal dilawan warna dan sidik yang sama: belum yakin.
        assertNull(Rupiah.putuskan(Rupiah.Bukti(10000, null, 100000, 100000, false)))
        // Logam.
        assertEquals(500, Rupiah.putuskan(Rupiah.Bukti(null, 500, null, null, false, logam = true)))
    }

    @Test
    fun rupiahWarna() {
        val merah = 0xFFC81E28.toInt()
        val biru = 0xFF1E50DC.toInt()
        val putih = 0xFFF5F5F5.toInt()
        val profil = listOf(100000 to mapOf("merah" to 0.8, "merah_muda" to 0.2), 50000 to mapOf("biru" to 0.9, "biru_muda" to 0.1))
        assertEquals(100000, Rupiah.warna(IntArray(100) { if (it < 70) merah else putih }, profil))
        assertEquals(50000, Rupiah.warna(IntArray(100) { if (it < 70) biru else putih }, profil))
        // Hampir semua putih (bukan uang berwarna): tidak dipakai.
        assertNull(Rupiah.warna(IntArray(100) { if (it < 10) merah else putih }, profil))
        // Setengah merah setengah biru: tidak jelas.
        assertNull(Rupiah.warna(IntArray(100) { if (it < 50) merah else biru }, profil))
    }
}
