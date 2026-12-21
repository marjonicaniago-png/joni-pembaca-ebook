package com.bangjoni.pembacaebook

import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.google.mlkit.nl.languageid.LanguageIdentifier
import java.util.concurrent.TimeUnit

// Pengenal bahasa tulisan buatan Google (ML Kit), bekerja tanpa internet. Jangan dipanggil di utas utama.
object Kenali {
    @Volatile
    private var klien: LanguageIdentifier? = null
    private val tembolok = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>?) = size > 400
    }

    fun bahasa(teks: String): String? {
        val k = teks.take(400)
        synchronized(tembolok) { tembolok[k]?.let { return if (it == "und") null else it } }
        val hasil = try {
            val c = klien ?: LanguageIdentification.getClient(
                LanguageIdentificationOptions.Builder().setConfidenceThreshold(0.45f).build()
            ).also { klien = it }
            Tasks.await(c.identifyLanguage(k), 3, TimeUnit.SECONDS) ?: "und"
        } catch (e: Throwable) {
            "und"
        }
        synchronized(tembolok) { tembolok[k] = hasil }
        return if (hasil == "und") null else hasil
    }

    // Bahasa utama buku dari contoh teks Latin di awal buku.
    fun bahasaBuku(baris: List<String>, cadangan: String): String {
        val contoh = StringBuilder()
        for (b in baris) {
            if (contoh.length > 2500) break
            if (b.count { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN } > 20) contoh.append(b).append(' ')
        }
        if (contoh.length < 60) {
            val bukanLatin = baris.take(200).joinToString(" ").take(1500)
            val a = Format.pecahAksara(bukanLatin).groupBy { it.aksara }.maxByOrNull { e -> e.value.sumOf { it.teks.length } }
            if (a != null && a.key != "latn") return Format.bahasaAksara(a.key, a.value.joinToString(" ") { it.teks }) ?: cadangan
            return cadangan
        }
        return Format.normalBahasa(bahasa(contoh.toString()), cadangan) ?: cadangan
    }

    // Bahasa-bahasa yang ada di buku, dari contoh baris yang tersebar, diurutkan dari yang paling banyak.
    fun bahasaDalam(baris: List<String>, bawaan: String): List<String> {
        if (baris.isEmpty()) return listOf(bawaan)
        val langkah = maxOf(1, baris.size / 300)
        val hitung = HashMap<String, Int>()
        var i = 0
        while (i < baris.size) {
            for (b in Format.segmenkan(baris[i], bawaan) { bahasa(it) }) hitung[b.bahasa] = (hitung[b.bahasa] ?: 0) + b.teks.length
            i += langkah
        }
        val total = hitung.values.sum().coerceAtLeast(1)
        return hitung.entries.filter { it.value >= 150 || it.value * 100 >= total }.sortedByDescending { it.value }.map { it.key }
            .ifEmpty { listOf(bawaan) }
    }
}
