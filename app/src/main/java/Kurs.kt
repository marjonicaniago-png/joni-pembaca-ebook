package com.bangjoni.pembacaebook

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Perkiraan kurs mata uang asing ke Rupiah, dari layanan kurs gratis tanpa kunci (open.er-api.com).
// Disimpan sehari di HP supaya tidak mengambil ulang setiap kali uang dikenali. Hanya perkiraan, bukan kurs resmi bank.
object Kurs {
    @Volatile
    var galat: String? = null

    private fun hariIni() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    // Nilai 1 satuan mata uang dalam Rupiah, atau null bila tidak bisa diambil (misalnya tidak ada internet).
    fun keRupiah(c: Context, kode: String): Double? {
        if (kode == "IDR") return 1.0
        val p = c.getSharedPreferences("kurs", Context.MODE_PRIVATE)
        val simpan = p.getString(kode, "") ?: ""
        val bagian = simpan.split("|")
        if (bagian.size == 2 && bagian[0] == hariIni()) bagian[1].toDoubleOrNull()?.let { return it }
        val sambung = try {
            URL("https://open.er-api.com/v6/latest/$kode").openConnection() as HttpURLConnection
        } catch (e: Exception) {
            galat = e.message
            return lama(bagian)
        }
        return try {
            sambung.connectTimeout = 8000
            sambung.readTimeout = 8000
            if (sambung.responseCode != 200) {
                galat = "HTTP ${sambung.responseCode}"
                return lama(bagian)
            }
            val j = JSONObject(sambung.inputStream.use { String(it.readBytes(), Charsets.UTF_8) })
            if (j.optString("result") != "success") {
                galat = j.optString("error-type", "gagal")
                return lama(bagian)
            }
            val n = j.optJSONObject("rates")?.optDouble("IDR", Double.NaN) ?: Double.NaN
            if (n.isNaN() || n <= 0) {
                galat = "tanpa IDR"
                return lama(bagian)
            }
            p.edit().putString(kode, hariIni() + "|" + n).apply()
            galat = null
            n
        } catch (e: Exception) {
            galat = e.message ?: e.toString()
            lama(bagian)
        } finally {
            sambung.disconnect()
        }
    }

    // Kurs yang pernah tersimpan (walau bukan hari ini) masih dipakai bila internet mati.
    private fun lama(b: List<String>): Double? = if (b.size == 2) b[1].toDoubleOrNull() else null

    // Dibulatkan supaya enak didengar: di bawah 10.000 ke ratusan, di atasnya ke ribuan.
    fun bulatkan(n: Double): Double = if (n < 10000) Math.round(n / 100.0) * 100.0 else Math.round(n / 1000.0) * 1000.0
}
