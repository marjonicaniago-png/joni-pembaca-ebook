package com.bangjoni.pembacaebook

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

// Periksa dan pasang pembaruan dari GitHub.
// Hanya versi yang sengaja dirilis yang ditawarkan: cabang "rilis" untuk semua pengguna, cabang "uji" untuk yang ikut Versi Uji.
// APK yang diunduh diperiksa dua kali: sidik jari berkas (SHA-256) harus sama dengan catatan rilis,
// dan tanda tangannya harus sama dengan aplikasi yang terpasang. Bila tidak, pemasangan ditolak.
object Pembaruan {
    const val DASAR = "https://raw.githubusercontent.com/marjonicaniago-png/joni-pembaca-ebook/"

    // Hanya di emulator uji: alamat catatan rilis tiruan.
    @Volatile
    var alamatUji: String? = null

    class Info(val kode: Int, val nama: String, val sha: String, val catatan: String, val apk: String, val saluran: String)

    class GagalPembaruan(val jenis: String, pesan: String = "") : Exception(pesan)

    private fun prefs(c: Context) = c.getSharedPreferences("pembaruan", Context.MODE_PRIVATE)
    fun ikutUji(c: Context) = prefs(c).getBoolean("ikut_uji", false)
    fun aturIkutUji(c: Context, v: Boolean) = prefs(c).edit().putBoolean("ikut_uji", v).apply()

    private fun ambilTeks(alamat: String, batas: Int = 200_000): String {
        val s = URL(alamat).openConnection() as HttpURLConnection
        try {
            s.connectTimeout = 15000
            s.readTimeout = 20000
            s.setRequestProperty("Cache-Control", "no-cache")
            if (s.responseCode == 404) throw GagalPembaruan("tidak_ada")
            if (s.responseCode != 200) throw GagalPembaruan("jaringan", "HTTP ${s.responseCode}")
            val b = s.inputStream.use { it.readBytes() }
            if (b.size > batas) throw GagalPembaruan("rusak")
            return String(b, Charsets.UTF_8)
        } finally {
            s.disconnect()
        }
    }

    // Membaca catatan rilis satu saluran. Alamat APK hanya boleh di repo ini (bukan alamat lain dari luar).
    private fun info(alamat: String, saluran: String): Info? {
        val j = try {
            JSONObject(ambilTeks(alamat))
        } catch (e: GagalPembaruan) {
            if (e.jenis == "tidak_ada") return null else throw e
        } catch (e: java.io.IOException) {
            throw GagalPembaruan("jaringan", e.message ?: "")
        } catch (e: org.json.JSONException) {
            throw GagalPembaruan("rusak", e.message ?: "")
        }
        val apk = j.optString("apk")
        val alamatApk = if (apk.startsWith("https://")) apk else alamat.substringBeforeLast('/') + "/" + apk
        if (!alamatApk.startsWith(DASAR)) throw GagalPembaruan("rusak", "alamat APK di luar repo")
        val sha = j.optString("sha256").lowercase()
        if (!Regex("^[0-9a-f]{64}$").matches(sha)) throw GagalPembaruan("rusak", "sidik jari tidak sah")
        return Info(j.optInt("versionCode"), j.optString("versionName"), sha, j.optString("catatan"), alamatApk, saluran)
    }

    // Versi terbaru yang lebih baru dari yang terpasang, atau null bila sudah terbaru.
    fun periksa(c: Context): Info? {
        prefs(c).edit().putLong("terakhir", System.currentTimeMillis()).apply()
        val u = alamatUji
        val calon = ArrayList<Info>()
        if (u != null) info(u, "uji")?.let { calon.add(it) }
        else {
            info(DASAR + "rilis/versi.json", "rilis")?.let { calon.add(it) }
            if (ikutUji(c)) info(DASAR + "uji/versi.json", "uji")?.let { calon.add(it) }
        }
        val terbaik = calon.maxByOrNull { it.kode } ?: return null
        return if (terbaik.kode > BuildConfig.VERSION_CODE) terbaik else null
    }

    // Pemeriksaan otomatis: paling sering sekali sehari.
    fun perluPeriksa(c: Context): Boolean = System.currentTimeMillis() - prefs(c).getLong("terakhir", 0L) > 20 * 3600 * 1000L

    fun berkas(c: Context): File = File(File(c.cacheDir, "pembaruan").apply { mkdirs() }, "JONI-Pembaca-Ebook-baru.apk")

    // Mengunduh APK, lalu memeriksa sidik jari dan tanda tangannya.
    fun unduh(c: Context, i: Info, kemajuan: (Int) -> Unit, batal: () -> Boolean): File {
        val f = berkas(c)
        f.delete()
        val s = try {
            URL(i.apk).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw GagalPembaruan("jaringan", e.message ?: "")
        }
        try {
            s.connectTimeout = 15000
            s.readTimeout = 30000
            if (s.responseCode != 200) throw GagalPembaruan("jaringan", "HTTP ${s.responseCode}")
            val total = s.contentLengthLong
            val md = MessageDigest.getInstance("SHA-256")
            var dapat = 0L
            var persenAkhir = -1
            s.inputStream.use { masuk ->
                f.outputStream().use { keluar ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (batal()) throw GagalPembaruan("batal")
                        val n = masuk.read(buf)
                        if (n < 0) break
                        keluar.write(buf, 0, n)
                        md.update(buf, 0, n)
                        dapat += n
                        if (total > 0) {
                            val p = (dapat * 100 / total).toInt()
                            if (p != persenAkhir) {
                                persenAkhir = p
                                kemajuan(p)
                            }
                        }
                    }
                }
            }
            val sha = md.digest().joinToString("") { "%02x".format(it) }
            if (sha != i.sha) {
                f.delete()
                throw GagalPembaruan("sidik_jari", "diharapkan ${i.sha.take(12)}, didapat ${sha.take(12)}")
            }
        } catch (e: GagalPembaruan) {
            f.delete()
            throw e
        } catch (e: java.io.IOException) {
            f.delete()
            throw GagalPembaruan("jaringan", e.message ?: "")
        } finally {
            s.disconnect()
        }
        if (!tandaTanganSama(c, f)) {
            f.delete()
            throw GagalPembaruan("tanda_tangan")
        }
        return f
    }

    // Sidik jari sertifikat penanda tangan (SHA-256) dari APK yang terpasang atau dari berkas APK.
    @Suppress("DEPRECATION")
    private fun sertifikat(c: Context, berkas: File?): Set<String>? {
        val pm = c.packageManager
        val md = { b: ByteArray -> MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) } }
        return if (Build.VERSION.SDK_INT >= 28) {
            val info = if (berkas == null) pm.getPackageInfo(c.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            else pm.getPackageArchiveInfo(berkas.path, PackageManager.GET_SIGNING_CERTIFICATES) ?: return null
            if (berkas != null && info.packageName != c.packageName) return null
            val si = info.signingInfo ?: return null
            val tt = if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
            tt?.map { md(it.toByteArray()) }?.toSet()
        } else {
            val info = if (berkas == null) pm.getPackageInfo(c.packageName, PackageManager.GET_SIGNATURES)
            else pm.getPackageArchiveInfo(berkas.path, PackageManager.GET_SIGNATURES) ?: return null
            if (berkas != null && info.packageName != c.packageName) return null
            info.signatures?.map { md(it.toByteArray()) }?.toSet()
        }
    }

    fun tandaTanganSama(c: Context, f: File): Boolean = try {
        val ini = sertifikat(c, null)
        val baru = sertifikat(c, f)
        !ini.isNullOrEmpty() && !baru.isNullOrEmpty() && ini.intersect(baru).isNotEmpty()
    } catch (e: Exception) {
        false
    }

    fun bolehPasang(c: Context): Boolean = Build.VERSION.SDK_INT < 26 || c.packageManager.canRequestPackageInstalls()

    fun bukaIzinPasang(a: MainActivity) {
        try {
            a.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.packageName)))
        } catch (e: Exception) {
            a.startActivity(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS))
        }
    }

    // Membuka layar pemasangan Android. Pengguna tetap yang menekan Perbarui.
    fun pasang(a: MainActivity, f: File) {
        val uri = androidx.core.content.FileProvider.getUriForFile(a, a.packageName + ".berkas", f)
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        a.startActivity(i)
    }
}
