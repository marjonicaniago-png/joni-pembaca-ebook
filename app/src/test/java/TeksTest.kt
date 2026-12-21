package com.bangjoni.pembacaebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Semua berkas bahasa harus punya kunci yang sama dan tanda {0} {1} yang sama.
class TeksTest {
    private fun folder(): File = listOf(File("src/main/assets/teks"), File("app/src/main/assets/teks")).first { it.isDirectory }

    @Test
    fun lengkap() {
        val f = folder()
        val dasar = Logika.bacaPeta(File(f, "id.txt").readText())
        assertTrue(dasar.size > 200)
        val pola = Regex("\\{\\d\\}")
        for (k in listOf("id", "en", "ar", "ms", "es", "fr", "pt", "tr", "ur", "hi")) {
            val p = Logika.bacaPeta(File(f, "$k.txt").readText())
            assertEquals("kunci $k", dasar.keys.sorted(), p.keys.sorted())
            for ((kunci, nilai) in dasar) {
                val a = pola.findAll(nilai).map { it.value }.toSet()
                val b = pola.findAll(p[kunci] ?: "").map { it.value }.toSet()
                assertEquals("$k $kunci", a, b)
                assertTrue("$k $kunci kosong", (p[kunci] ?: "").isNotBlank())
            }
        }
    }
}
