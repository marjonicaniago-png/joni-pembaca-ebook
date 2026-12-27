package com.bangjoni.pembacaebook

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Galat dari layanan AI. jenis: "kunci" (kunci salah), "kuota" (batas habis), "jaringan", "lain".
class GalatAi(val jenis: String, pesan: String) : Exception(pesan)

// Bantuan AI untuk membaca halaman yang tidak terbaca. Kunci API milik pengguna sendiri, disimpan terkunci di HP.
object Ai {
    const val GEMINI = "gemini"
    const val GROQ = "groq"
    // Mistral tidak dipakai lagi (API-nya kini perlu pembayaran); nama tetap dikenali untuk halaman lama.
    const val MISTRAL = "mistral"
    val PENYEDIA = listOf(GEMINI, GROQ)

    private const val ALIAS = "joni_kunci_ai"

    // Pertanyaan untuk mengenali uang dari foto.
    const val PERINTAH_UANG = "Look at this photo. If it shows a banknote or coin of any country, reply with only the ISO 4217 currency code " +
        "and the face value as a number, with no thousands separators and a dot for decimals, for example: IDR 100000, USD 20, EUR 0.50. " +
        "If several, reply with the one most visible. If there is no money, reply with exactly: NONE"

    // Perintah membaca foto halaman dari kamera: urutan baca yang benar, dan bila diminta, gambar di halaman dijelaskan singkat.
    fun perintahKamera(jelaskanGambar: Boolean, bahasa: String): String {
        val b = java.util.Locale(bahasa).getDisplayLanguage(java.util.Locale.ENGLISH).ifBlank { "Indonesian" }
        var p = PERINTAH + " The photo was taken by a blind person with a phone camera: ignore fingers, the table, and anything outside the page. " +
            "If the page has two columns, write the whole left column first, then the right column. Put footnotes after the main text."
        if (jelaskanGambar) p += " If the page contains pictures, diagrams, charts or tables, add after the text one short line for each, " +
            "starting with [GAMBAR] and describing it in $b in at most 15 words."
        return p
    }

    // Perintah membaca tulisan di sekitar (Baca Langsung dan Bacakan Saja): papan nama, label produk, tabel, struk, dan lainnya.
    // AI mengenali jenisnya lalu membacakan dengan susunan yang mudah didengar.
    fun perintahTulisan(bahasa: String): String {
        val b = java.util.Locale(bahasa).getDisplayLanguage(java.util.Locale.ENGLISH).ifBlank { "Indonesian" }
        return "You are reading text aloud for a blind person who pointed their phone camera at something. It may be a sign or signboard, " +
            "a product label or package, a table, price list, menu or schedule, a receipt, a form, a screen, a letter, or a book page. " +
            "Ignore fingers and background. Decide what it is, then answer as plain text for a screen reader (no Markdown, no symbols), " +
            "one item per line. Keep names, brands and the text itself in their original language; use $b only for your own words. " +
            "Sign: the main big text first, then smaller text (opening hours, phone numbers, addresses). " +
            "Product label: product name, brand, size or weight, expiry date (or say in $b that no expiry date is visible), price, " +
            "then a short list of main ingredients and any warnings. " +
            "Table, price list, menu or schedule: first say in $b how many rows and which columns, then read it row by row, " +
            "each row on its own line in the form: <row number>. <column>: <value>; <column>: <value>. " +
            "Receipt: store name, date, each item with its price, then the total. " +
            "Anything else: transcribe all text in reading order. Begin with one short line in $b naming what it is (for example: Papan nama toko). " +
            "If there is no readable text, reply with exactly: EMPTY"
    }

    // Perintah Jelaskan Sekitar: menjadi mata bagi orang tunanetra. Tanpa pertanyaan: penjelasan singkat pemandangan.
    fun perintahSekitar(pertanyaan: String?, bahasa: String, tanda: Boolean = false): String {
        val b = java.util.Locale(bahasa).getDisplayLanguage(java.util.Locale.ENGLISH).ifBlank { "Indonesian" }
        val dasar = "You are the eyes of a blind person. This photo was just taken with their phone camera. Answer in $b, " +
            "as plain text for a screen reader (no Markdown, no symbols). Be accurate; if you are not sure, say so. "
        return if (pertanyaan == null) dasar + "Describe what is in front of them in 2 to 4 short sentences: the main things, " +
            "their colors, where they are (left, center, right, near, far), and any people. Read any important visible text. " +
            "Do not begin with 'The image shows' or 'This photo'." +
            (if (tanda) " Then add one last line exactly in this form: TAG: <the main object, 1 to 3 English words> | " +
                "<the same object in $b> | <one English color word for what is at the exact center of the photo>" else "")
        else dasar + "Their request: " + pertanyaan
    }

    // Cari Benda: apakah benda yang dicari terlihat di foto, dan di mana letaknya.
    fun perintahCari(benda: String, bahasa: String): String {
        val b = java.util.Locale(bahasa).getDisplayLanguage(java.util.Locale.ENGLISH).ifBlank { "Indonesian" }
        return "You help a blind person find an object. This photo was just taken with their phone camera. " +
            "They are looking for: \"" + benda.take(120) + "\". Look carefully, including small, partly hidden, or distant things. " +
            "Answer exactly in this form, as plain text (no Markdown):\n" +
            "Line 1: ADA if it is clearly visible, otherwise TIDAK.\n" +
            "If ADA, line 2: x=left or x=center or x=right; line 3: y=top or y=middle or y=bottom; line 4: distance=very_near or near or medium or far.\n" +
            "Last line: one short sentence in $b telling where it is or what is near it (if TIDAK: what is visible instead, briefly). " +
            "Only say ADA if you are sure it is the object they described."
    }

    // Perintah bertanya tentang tulisan halaman (tanpa gambar, jadi hemat kuota).
    fun perintahTanya(halaman: String, pertanyaan: String, bahasa: String): String {
        val b = java.util.Locale(bahasa).getDisplayLanguage(java.util.Locale.ENGLISH).ifBlank { "Indonesian" }
        return "Here is the text of a book page, read by a blind person:\n<<<\n" + halaman.take(12000) + "\n>>>\n" +
            "Answer in $b, briefly and clearly, as plain text for a screen reader (no Markdown, no lists with symbols). Request: " + pertanyaan
    }

    // Hanya untuk uji otomatis di emulator: jawaban AI tiruan, tidak pernah aktif di HP biasa.
    @Volatile
    var palsu: ((String) -> String)? = null

    private const val PERINTAH = "You are an OCR engine for blind readers. Transcribe ALL text on this book page image exactly as written, " +
        "in its original language and script. Keep Arabic text in Arabic script, with all diacritics (harakat) that appear. " +
        "Do not translate, summarize, explain, or add anything. Skip page numbers and running headers or footers. " +
        "Write each paragraph, heading, or verse on its own line. Use plain text only, no Markdown, no tables. " +
        "If the page has no text, reply with exactly: EMPTY"

    // ---------- penyimpanan kunci, disandikan dengan Android Keystore ----------

    private fun kunciRahasia(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return g.generateKey()
    }

    private fun prefs(c: Context) = c.getSharedPreferences("ai", Context.MODE_PRIVATE)

    fun simpanKunci(c: Context, p: String, k: String) {
        val ci = Cipher.getInstance("AES/GCM/NoPadding")
        ci.init(Cipher.ENCRYPT_MODE, kunciRahasia())
        val isi = ci.doFinal(k.trim().toByteArray(Charsets.UTF_8))
        val simpan = Base64.encodeToString(ci.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(isi, Base64.NO_WRAP)
        prefs(c).edit().putString("kunci_$p", simpan).apply()
    }

    fun kunci(c: Context, p: String): String = try {
        val s = prefs(c).getString("kunci_$p", "") ?: ""
        if (s == "") "" else {
            val (iv, isi) = s.split(":", limit = 2)
            val ci = Cipher.getInstance("AES/GCM/NoPadding")
            ci.init(Cipher.DECRYPT_MODE, kunciRahasia(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            String(ci.doFinal(Base64.decode(isi, Base64.NO_WRAP)), Charsets.UTF_8)
        }
    } catch (e: Exception) {
        ""
    }

    fun hapusKunci(c: Context, p: String) {
        prefs(c).edit().remove("kunci_$p").remove("model_$p").remove("model2_$p").remove("model3_teliti").remove("model3_cepat").apply()
    }

    fun punya(c: Context, p: String) = (prefs(c).getString("kunci_$p", "") ?: "") != ""
    fun ada(c: Context) = palsu != null || PENYEDIA.any { punya(c, it) }

    fun utama(c: Context): String = (prefs(c).getString("utama", GEMINI) ?: GEMINI).takeIf { it in PENYEDIA } ?: GEMINI
    fun aturUtama(c: Context, p: String) = prefs(c).edit().putString("utama", p).apply()
    // Bantuan AI otomatis: halaman rusak dibaca AI di latar saat buku PDF dibuka.
    fun nyala(c: Context): Boolean = prefs(c).getBoolean("nyala", false)
    fun aturNyala(c: Context, v: Boolean) = prefs(c).edit().putBoolean("nyala", v).apply()
    fun aktif(c: Context) = nyala(c) && ada(c)
    fun cadangan(c: Context): Boolean = prefs(c).getBoolean("cadangan", true)
    fun aturCadangan(c: Context, v: Boolean) = prefs(c).edit().putBoolean("cadangan", v).apply()

    // Urutan penyedia yang dicoba: utama dulu, lalu yang lain bila cadangan otomatis menyala.
    fun urutan(c: Context): List<String> {
        val u = utama(c)
        val l = ArrayList<String>()
        if (punya(c, u)) l.add(u)
        if (cadangan(c) || l.isEmpty()) PENYEDIA.filter { it != u && punya(c, it) }.forEach { l.add(it) }
        return l
    }

    fun nama(p: String) = when (p) {
        MISTRAL -> "Mistral"
        GROQ -> "Groq"
        GEMINI_TELITI -> "Gemini Teliti"
        else -> "Gemini"
    }

    // Mutu Gemini: cepat (Flash-Lite) atau teliti (Flash).
    const val GEMINI_TELITI = "gemini_teliti"
    fun teliti(c: Context): Boolean = prefs(c).getString("mutu_gemini", "cepat") == "teliti"
    fun aturTeliti(c: Context, v: Boolean) = prefs(c).edit().putString("mutu_gemini", if (v) "teliti" else "cepat").apply()

    // ---------- HTTP ----------

    private fun minta(alamat: String, metode: String, kepala: Map<String, String>, badan: String?): String {
        val sambung = try {
            URL(alamat).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw GalatAi("jaringan", e.message ?: "")
        }
        try {
            sambung.requestMethod = metode
            sambung.connectTimeout = 30000
            sambung.readTimeout = 180000
            kepala.forEach { (k, v) -> sambung.setRequestProperty(k, v) }
            if (badan != null) {
                sambung.doOutput = true
                sambung.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                sambung.outputStream.use { it.write(badan.toByteArray(Charsets.UTF_8)) }
            }
            val kode = sambung.responseCode
            val aliran = if (kode in 200..299) sambung.inputStream else sambung.errorStream
            val jawab = aliran?.use { String(it.readBytes(), Charsets.UTF_8) } ?: ""
            if (kode in 200..299) return jawab
            val pesan = try {
                val j = JSONObject(jawab)
                j.optJSONObject("error")?.optString("message") ?: j.optString("message", j.optString("detail", jawab))
            } catch (e: Exception) {
                jawab
            }.take(300)
            val l = pesan.lowercase()
            throw when {
                kode == 402 || l.contains("subscription") -> GalatAi("bayar", pesan)
                kode == 429 || l.contains("quota") || l.contains("rate limit") || l.contains("resource_exhausted") -> GalatAi("kuota", pesan)
                kode == 401 || kode == 403 || l.contains("api key") || l.contains("api_key") || l.contains("unauthorized") -> GalatAi("kunci", pesan)
                kode == 404 -> GalatAi("model", pesan)
                else -> GalatAi("lain", "HTTP $kode: $pesan")
            }
        } catch (e: GalatAi) {
            throw e
        } catch (e: java.io.IOException) {
            throw GalatAi("jaringan", e.message ?: "")
        } finally {
            sambung.disconnect()
        }
    }

    // ---------- Gemini ----------

    private const val GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta/"

    // Memilih model Gemini Flash terbaru yang tersedia untuk kunci ini, supaya tidak usang saat Google mengganti model.
    private fun pilihModelGemini(k: String, teliti: Boolean = false): String {
        val j = JSONObject(minta(GEMINI_URL + "models?pageSize=1000", "GET", mapOf("x-goog-api-key" to k), null))
        val daftar = j.optJSONArray("models") ?: JSONArray()
        val calon = ArrayList<String>()
        for (i in 0 until daftar.length()) {
            val m = daftar.getJSONObject(i)
            val nama = m.optString("name").removePrefix("models/")
            val cara = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
            if (!cara.contains("generateContent") || !nama.startsWith("gemini-") || !nama.contains("flash")) continue
            if (listOf("image", "tts", "audio", "live", "embedding", "native", "robotics", "computer").any { nama.contains(it) }) continue
            calon.add(nama)
        }
        if (calon.isEmpty()) return if (teliti) "gemini-flash-latest" else "gemini-flash-lite-latest"
        fun versi(n: String) = Regex("gemini-(\\d+(?:\\.\\d+)?)").find(n)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        fun nilai(n: String): Double {
            var v = versi(n) * 10
            // Cepat: Flash-Lite selalu didahulukan. Teliti: Flash biasa didahulukan.
            if (n.contains("lite")) v += if (teliti) -100 else 100
            if (n.contains("preview") || n.contains("exp")) v -= 1
            if (n.contains("latest")) v -= 0.5
            return v
        }
        return calon.maxByOrNull { nilai(it) } ?: "gemini-flash-latest"
    }

    private fun modelGemini(c: Context, k: String, teliti: Boolean, baru: Boolean = false): String {
        val p = prefs(c)
        val kunciModel = if (teliti) "model3_teliti" else "model3_cepat"
        val m = p.getString(kunciModel, "") ?: ""
        if (m != "" && !baru) return m
        val pilih = pilihModelGemini(k, teliti)
        p.edit().putString(kunciModel, pilih).apply()
        return pilih
    }

    private fun geminiGambar(c: Context, k: String, jpeg: ByteArray?, teliti: Boolean, perintah: String = PERINTAH): String {
        val gambar = jpeg?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
        // Model "berpikir" dibuat berpikir sesedikit mungkin, supaya membaca halaman cepat.
        fun badan(model: String, hemat: Boolean): String {
            val atur = JSONObject().put("temperature", 0)
            if (hemat && !teliti && !model.contains("lite")) {
                if (Regex("gemini-2\\.").containsMatchIn(model)) atur.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                else atur.put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
            }
            val bagian = JSONArray().put(JSONObject().put("text", perintah))
            if (gambar != null) bagian.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", gambar)))
            return JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts", bagian)))
                .put("generationConfig", atur)
                .toString()
        }
        fun kirim(model: String): String = try {
            minta(GEMINI_URL + "models/$model:generateContent", "POST", mapOf("x-goog-api-key" to k), badan(model, true))
        } catch (e: GalatAi) {
            if (e.jenis == "lain" && e.message?.contains("thinking", true) == true) minta(GEMINI_URL + "models/$model:generateContent", "POST", mapOf("x-goog-api-key" to k), badan(model, false))
            else throw e
        }
        val jawab = try {
            kirim(modelGemini(c, k, teliti))
        } catch (e: GalatAi) {
            if (e.jenis == "model") kirim(modelGemini(c, k, teliti, true)) else throw e
        }
        val j = JSONObject(jawab)
        val cand = j.optJSONArray("candidates")?.optJSONObject(0) ?: return ""
        val parts = cand.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val p = parts.getJSONObject(i)
            if (!p.optBoolean("thought", false)) sb.append(p.optString("text"))
        }
        return sb.toString()
    }

    // ---------- Groq (model Qwen yang bisa membaca gambar, gratis tanpa kartu) ----------

    private const val GROQ_URL = "https://api.groq.com/openai/v1/"

    // Model Groq yang bisa membaca gambar, urut dari yang paling diutamakan.
    private val GROQ_LIHAT = listOf(
        "qwen/qwen3.8-27b", "qwen/qwen3.6-27b",
        "meta-llama/llama-4-maverick-17b-128e-instruct", "meta-llama/llama-4-scout-17b-16e-instruct"
    )

    private fun pilihModelGroq(k: String): String {
        val j = JSONObject(minta(GROQ_URL + "models", "GET", mapOf("Authorization" to "Bearer $k"), null))
        val daftar = j.optJSONArray("data") ?: JSONArray()
        val ada = HashSet<String>()
        for (i in 0 until daftar.length()) ada.add(daftar.getJSONObject(i).optString("id"))
        GROQ_LIHAT.firstOrNull { it in ada }?.let { return it }
        // Model Qwen yang lebih baru dari daftar di atas: pilih versi tertinggi.
        fun versi(n: String) = Regex("qwen3\\.(\\d+)").find(n)?.groupValues?.get(1)?.toIntOrNull() ?: -1
        return ada.filter { it.startsWith("qwen/qwen3.") && versi(it) >= 0 }.maxByOrNull { versi(it) } ?: GROQ_LIHAT[0]
    }

    private fun modelGroq(c: Context, k: String, baru: Boolean = false): String {
        val p = prefs(c)
        val m = p.getString("model_groq", "") ?: ""
        if (m != "" && !baru) return m
        val pilih = pilihModelGroq(k)
        p.edit().putString("model_groq", pilih).apply()
        return pilih
    }

    private fun groqGambar(c: Context, k: String, jpeg: ByteArray?, perintah: String = PERINTAH): String {
        val gambar = jpeg?.let { "data:image/jpeg;base64," + Base64.encodeToString(it, Base64.NO_WRAP) }
        fun badan(model: String, sembunyikanPikir: Boolean): String {
            val b = JSONObject()
                .put("model", model)
                .put("temperature", 0)
                .put("max_completion_tokens", 4096)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", JSONArray()
                    .put(JSONObject().put("type", "text").put("text", perintah))
                    .also { if (gambar != null) it.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", gambar))) })))
            // Model Qwen bisa "berpikir" dulu; jalan pikirnya disembunyikan supaya yang kembali hanya tulisan halaman.
            if (sembunyikanPikir) b.put("reasoning_format", "hidden")
            return b.toString()
        }
        fun kirim(model: String): String = try {
            minta(GROQ_URL + "chat/completions", "POST", mapOf("Authorization" to "Bearer $k"), badan(model, true))
        } catch (e: GalatAi) {
            if (e.jenis == "lain" && e.message?.contains("reasoning", true) == true)
                minta(GROQ_URL + "chat/completions", "POST", mapOf("Authorization" to "Bearer $k"), badan(model, false))
            else throw e
        }
        val jawab = try {
            kirim(modelGroq(c, k))
        } catch (e: GalatAi) {
            if (e.jenis == "model" || (e.jenis == "lain" && e.message?.contains("model", true) == true)) kirim(modelGroq(c, k, true)) else throw e
        }
        val isi = JSONObject(jawab).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content") ?: ""
        // Bila jalan pikir tetap ikut, buang bagian <think>...</think>.
        return isi.replace(Regex("(?s)<think>.*?</think>"), "").trim()
    }

    fun namaModel(c: Context, p: String): String = when (p) {
        GROQ -> prefs(c).getString("model_groq", "") ?: ""
        else -> prefs(c).getString(if (teliti(c)) "model3_teliti" else "model3_cepat", "") ?: ""
    }

    // ---------- umum ----------

    // Memeriksa kunci. Mengembalikan nama model yang akan dipakai.
    // Gambar kecil berisi tulisan, untuk menguji bahwa kunci benar-benar bisa membaca gambar.
    private fun gambarUji(): ByteArray {
        val b = android.graphics.Bitmap.createBitmap(640, 160, android.graphics.Bitmap.Config.ARGB_8888)
        b.eraseColor(android.graphics.Color.WHITE)
        val cv = android.graphics.Canvas(b)
        val cat = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        cat.color = android.graphics.Color.BLACK
        cat.textSize = 56f
        cv.drawText("Bismillah 123", 40f, 100f, cat)
        val keluar = java.io.ByteArrayOutputStream()
        b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, keluar)
        b.recycle()
        return keluar.toByteArray()
    }

    fun uji(c: Context, p: String, k: String): String = if (p == GROQ) {
        prefs(c).edit().remove("model_groq").apply()
        groqGambar(c, k, gambarUji())
        modelGroq(c, k)
    } else {
        val m = pilihModelGemini(k, teliti(c))
        prefs(c).edit().putString(if (teliti(c)) "model3_teliti" else "model3_cepat", m).apply()
        m
    }

    // Membuang tanda Markdown dan sisa yang tidak perlu dibacakan.
    fun bersihkan(s: String): String {
        val t = s.trim()
        if (t.equals("EMPTY", true) || t.equals("EMPTY.", true)) return ""
        return t.lines().map { b ->
            // Baris tanda untuk Bantu Tingkatkan Pengenal dibiarkan utuh (pemisahnya tanda |).
            if (b.trim().trimStart('*', '-', ' ').startsWith("TAG:", true)) return@map b.trim().trimStart('*', '-', ' ').replace("**", "")
            var x = b.replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), "")
            x = x.replace(Regex("\\[(?:tbl|img)-[^\\]]*]\\([^)]*\\)"), "")
            x = x.replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
            x = x.replace(Regex("^\\s{0,3}#{1,6}\\s*"), "")
            x = x.replace(Regex("^\\s*[-*+]\\s+"), "")
            x = x.replace("**", "").replace("__", "").replace("`", "")
            if (Regex("^\\s*\\|?\\s*:?-{3,}.*$").matches(x)) x = ""
            x = x.replace("|", " ").replace(Regex("\\s{2,}"), " ").trim()
            x
        }.filter { it != "" && !it.equals("EMPTY", true) }.joinToString("\n")
    }

    private val terakhir = HashMap<String, Long>()

    // Jeda minimal antarpermintaan supaya tidak melewati batas gratis.
    // Gemini mulai dengan jeda pendek; bila kena batas per menit, jedanya dipanjangkan.
    @Volatile
    private var jedaGemini = 6000L

    // Groq gratis: sekitar 10 permintaan per menit dan batas token per menit, jadi diberi jeda lebih panjang.
    @Volatile
    private var jedaGroq = 15000L

    private fun jeda(p: String) = if (p == GROQ) jedaGroq else jedaGemini

    class Hasil(val teks: String, val penyedia: String)

    // Membaca satu gambar halaman. Mencoba penyedia sesuai urutan; bila kuota habis, menunggu lalu mencoba lagi.
    fun bacaGambar(c: Context, jpeg: ByteArray?, menunggu: (Int) -> Unit, batal: () -> Boolean, hanya: String? = null, perintah: String = PERINTAH): Hasil {
        palsu?.let {
            Thread.sleep(1500)
            return Hasil(bersihkan(it(perintah)), GEMINI)
        }
        // Saklar dari jauh: AI bisa dimatikan sementara oleh pembuat bila ada masalah.
        if (!Pusat.boleh(c, "ai")) throw GalatAi("mati", Pusat.pesanMati(c))
        // "hanya" bisa GEMINI_TELITI: Gemini dengan mutu teliti untuk sekali ini.
        val paksaTeliti = hanya == GEMINI_TELITI
        val hanyaP = if (paksaTeliti) GEMINI else hanya
        val urut = if (hanyaP != null) listOf(hanyaP).filter { punya(c, it) } else urutan(c)
        if (urut.isEmpty()) throw GalatAi("kunci", "")
        var galat: GalatAi? = null
        for (putaran in 0 until 4) {
            for (p in urut) {
                if (batal()) throw InterruptedException()
                val k = kunci(c, p)
                if (k == "") continue
                val tunggu = (terakhir[p] ?: 0L) + jeda(p) - System.currentTimeMillis()
                if (tunggu > 0) Thread.sleep(tunggu)
                try {
                    terakhir[p] = System.currentTimeMillis()
                    val tel = p == GEMINI && (paksaTeliti || teliti(c))
                    val mentah = if (p == GROQ) groqGambar(c, k, jpeg, perintah) else geminiGambar(c, k, jpeg, tel, perintah)
                    return Hasil(bersihkan(mentah), if (tel) GEMINI_TELITI else p)
                } catch (e: GalatAi) {
                    galat = e
                    if (e.jenis == "kuota" && p == GEMINI) jedaGemini = minOf(jedaGemini + 4000L, 15000L)
                    if (e.jenis == "kuota" && p == GROQ) jedaGroq = minOf(jedaGroq + 10000L, 40000L)
                    if (e.jenis == "kunci" && urut.size == 1) throw e
                }
            }
            // Hanya kuota dan jaringan yang layak ditunggu lalu diulang; galat lain langsung dilaporkan.
            if (galat != null && galat.jenis != "kuota" && galat.jenis != "jaringan") throw galat
            // Semua penyedia menolak (biasanya kuota per menit). Tunggu sebentar lalu ulangi.
            val detik = 30 + putaran * 30
            menunggu(detik)
            var s = 0
            while (s < detik) {
                if (batal()) throw InterruptedException()
                Thread.sleep(1000)
                s++
            }
        }
        throw galat ?: GalatAi("lain", "")
    }
}
