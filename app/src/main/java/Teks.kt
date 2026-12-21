package com.bangjoni.pembacaebook

import android.content.Context
import java.util.Locale

// Teks tampilan dalam 10 bahasa. Berkasnya ada di assets/teks/<kode>.txt, satu baris: kunci=nilai.
object Teks {
    val BAHASA = listOf("id", "en", "ar", "ms", "es", "fr", "pt", "tr", "ur", "hi")
    val NAMA_ASLI = mapOf(
        "id" to "Bahasa Indonesia", "en" to "English", "ar" to "العربية", "ms" to "Bahasa Melayu",
        "es" to "Español", "fr" to "Français", "pt" to "Português", "tr" to "Türkçe", "ur" to "اردو", "hi" to "हिन्दी"
    )
    private var peta: Map<String, String> = emptyMap()
    private var cadangan: Map<String, String> = emptyMap()
    var kode = "id"
        private set

    fun kodeSistem(): String = Locale.getDefault().language.let { if (it == "in") "id" else it }

    fun muat(c: Context) {
        val pilihan = c.prefs.getString("bahasa_ui", "") ?: ""
        val sistem = kodeSistem()
        kode = if (pilihan in BAHASA) pilihan else if (sistem in BAHASA) sistem else "en"
        cadangan = baca(c, "en").ifEmpty { baca(c, "id") }
        peta = if (kode == "en") cadangan else baca(c, kode)
    }

    private fun baca(c: Context, k: String): Map<String, String> = try {
        c.assets.open("teks/$k.txt").use { Logika.bacaPeta(String(it.readBytes(), Charsets.UTF_8)) }
    } catch (e: Exception) {
        emptyMap()
    }

    fun t(k: String, vararg a: Any): String {
        var s = peta[k] ?: cadangan[k] ?: k
        a.forEachIndexed { i, v -> s = s.replace("{$i}", v.toString()) }
        return s
    }

    val rtl: Boolean get() = kode == "ar" || kode == "ur"
    fun lokal(): Locale = Locale.forLanguageTag(kode)

    // Nama bahasa lain dalam bahasa tampilan, misalnya "ar" menjadi "Arab".
    fun namaBahasa(k: String): String {
        val n = Locale.forLanguageTag(k).getDisplayLanguage(lokal())
        return if (n.isEmpty() || n == k) k else n.replaceFirstChar { it.titlecase(lokal()) }
    }
}

fun t(k: String, vararg a: Any): String = Teks.t(k, *a)
