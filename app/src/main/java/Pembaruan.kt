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

    class Berkas(val url: String, val sha: String, val ukuran: Long)
    class Tambalan(val dari: String, val ke: String, val berkas: Berkas)

    class Info(val kode: Int, val nama: String, val sha: String, val catatan: String, val apk: String, val saluran: String,
               val ukuran: Long = 0, val varian: Map<String, Berkas> = emptyMap(), val tambalan: List<Tambalan> = emptyList(),
               val otakVersi: Int = 0, val otak: List<Pair<String, Berkas>> = emptyList(), val minSdk: Int = 0)

    // Cara mengunduh yang dipilih: tambalan (hanya perbedaan) bila cocok dengan APK terpasang, atau APK utuh
    // yang sesuai jenis HP (64-bit lebih kecil). penuh selalu diisi sebagai cadangan bila tambalan gagal.
    class Rencana(val penuh: Berkas, val ke: String, val tambalan: Berkas?) {
        val ukuranUnduh get() = tambalan?.ukuran ?: penuh.ukuran
    }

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
        val dasar = alamat.substringBeforeLast('/') + "/"
        // Berkas tambahan (varian per jenis HP dan tambalan) yang alamat atau sidik jarinya tidak sah diabaikan saja.
        fun berkas(o: JSONObject?, kunciUrl: String): Berkas? {
            if (o == null) return null
            val n = o.optString(kunciUrl)
            val url = if (n.startsWith("https://")) n else dasar + n
            val h = o.optString("sha256").lowercase()
            if (n.isBlank() || !url.startsWith(DASAR) || !Regex("^[0-9a-f]{64}$").matches(h)) return null
            return Berkas(url, h, o.optLong("ukuran", 0L))
        }
        val varian = HashMap<String, Berkas>()
        j.optJSONObject("varian")?.let { v -> for (k in v.keys()) berkas(v.optJSONObject(k), "apk")?.let { varian[k] = it } }
        val tambalan = ArrayList<Tambalan>()
        j.optJSONArray("tambalan")?.let { a ->
            for (x in 0 until a.length()) {
                val o = a.optJSONObject(x) ?: continue
                val b = berkas(o, "berkas") ?: continue
                tambalan.add(Tambalan(o.optString("dari").lowercase(), o.optString("ke"), b))
            }
        }
        // Pengenal hasil belajar (berkas kecil) bisa diperbarui tanpa APK baru.
        val otak = ArrayList<Pair<String, Berkas>>()
        val jo = j.optJSONObject("otak")
        jo?.optJSONArray("berkas")?.let { a ->
            for (x in 0 until a.length()) {
                val o = a.optJSONObject(x) ?: continue
                val nama = o.optString("nama")
                if (!Regex("^[a-z_]+\\.(bin|json|txt)$").matches(nama)) continue
                berkas(JSONObject().put("apk", "otak/$nama").put("sha256", o.optString("sha256")).put("ukuran", o.optLong("ukuran")), "apk")?.let { otak.add(nama to it) }
            }
        }
        return Info(j.optInt("versionCode"), j.optString("versionName"), sha, j.optString("catatan"), alamatApk, saluran,
            j.optLong("ukuran", 0L), varian, tambalan, jo?.optInt("versi", 0) ?: 0, otak, j.optInt("minSdk", 0))
    }

    // Sidik jari APK yang sedang terpasang (disimpan supaya tidak dihitung ulang setiap kali).
    fun shaTerpasang(c: Context): String {
        val f = File(c.applicationInfo.sourceDir)
        val tanda = "${f.length()}_${f.lastModified()}"
        val p = prefs(c)
        if (p.getString("sha_tanda", "") == tanda) p.getString("sha_terpasang", "")?.let { if (it.isNotEmpty()) return it }
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        val h = md.digest().joinToString("") { "%02x".format(it) }
        p.edit().putString("sha_tanda", tanda).putString("sha_terpasang", h).apply()
        return h
    }

    // Dipanggil dari utas latar (menghitung sidik jari APK terpasang).
    fun rencana(c: Context, i: Info): Rencana {
        val ke = Build.SUPPORTED_ABIS.firstOrNull { i.varian.containsKey(it) } ?: "universal"
        val penuh = i.varian[ke] ?: Berkas(i.apk, i.sha, i.ukuran)
        val tb = if (i.tambalan.isEmpty()) null else try {
            val h = shaTerpasang(c)
            i.tambalan.firstOrNull { it.dari == h && it.ke == ke }?.berkas
        } catch (e: Exception) {
            null
        }
        // Tambalan hanya dipakai bila jauh lebih kecil dari APK utuh.
        val pakai = if (tb != null && (penuh.ukuran <= 0 || tb.ukuran < penuh.ukuran * 7 / 10)) tb else null
        return Rencana(penuh, ke, pakai)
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
        // Pengenal hasil belajar terbaru diunduh di sini juga (kecil, tanpa memasang APK).
        calon.filter { it.otak.isNotEmpty() }.maxByOrNull { it.otakVersi }?.let { o ->
            try {
                Otak.perbarui(c, o.otakVersi, o.otak) { b, f -> unduhBerkas(b, f, {}, { false }) }
            } catch (e: Exception) {
                android.util.Log.i("JONIPEMBARUAN", "pengenal belajar gagal diunduh: ${e.message}")
            }
        }
        perluAndroid = 0
        val terbaik = calon.maxByOrNull { it.kode } ?: return null
        if (terbaik.kode <= BuildConfig.VERSION_CODE) return null
        // Versi baru memerlukan Android yang lebih baru dari HP ini: tidak ditawarkan (pemasangannya pasti gagal).
        if (terbaik.minSdk > android.os.Build.VERSION.SDK_INT) {
            perluAndroid = terbaik.minSdk
            return null
        }
        return terbaik
    }

    // SDK minimal versi baru bila HP ini terlalu lama untuk memasangnya (0 bila tidak).
    @Volatile var perluAndroid = 0

    fun namaAndroid(sdk: Int): String = when {
        sdk >= 36 -> "16"
        sdk == 35 -> "15"
        sdk == 34 -> "14"
        sdk == 33 -> "13"
        sdk == 32 -> "12L"
        sdk == 31 -> "12"
        sdk == 30 -> "11"
        sdk == 29 -> "10"
        else -> "9"
    }

    // Pemeriksaan otomatis: paling sering sekali sehari.
    fun perluPeriksa(c: Context): Boolean = System.currentTimeMillis() - prefs(c).getLong("terakhir", 0L) > 20 * 3600 * 1000L

    fun berkas(c: Context): File = File(File(c.cacheDir, "pembaruan").apply { mkdirs() }, "JONI-Pembaca-Ebook-baru.apk")

    // Mengunduh satu berkas. Bila sambungan putus, dicoba lagi sampai 5 kali dan dilanjutkan dari bagian terakhir
    // (bukan dari nol). Sidik jari dihitung dari berkas utuh setelah selesai.
    private fun unduhBerkas(b: Berkas, f: File, kemajuan: (Int) -> Unit, batal: () -> Boolean, catat: (String) -> Unit = {}) {
        f.delete()
        var percobaan = 0
        var total = b.ukuran
        var persenAkhir = -1
        while (true) {
            if (batal()) throw GagalPembaruan("batal")
            val sudah = if (f.exists()) f.length() else 0L
            val s = try {
                URL(b.url).openConnection() as HttpURLConnection
            } catch (e: Exception) {
                throw GagalPembaruan("jaringan", e.message ?: "")
            }
            try {
                s.connectTimeout = 20000
                s.readTimeout = 60000
                if (sudah > 0) s.setRequestProperty("Range", "bytes=$sudah-")
                val kode = s.responseCode
                val lanjut = kode == 206 && sudah > 0
                if (kode != 200 && !lanjut) {
                    if (kode == 416 && sudah > 0 && (total <= 0 || sudah >= total)) return
                    throw GagalPembaruan("server", "HTTP $kode")
                }
                if (!lanjut && sudah > 0) f.delete() // server tidak mendukung lanjutan: mulai dari awal
                if (!lanjut && s.contentLengthLong > 0) total = s.contentLengthLong
                s.inputStream.use { masuk ->
                    java.io.FileOutputStream(f, lanjut).use { keluar ->
                        val buf = ByteArray(64 * 1024)
                        var dapat = if (lanjut) sudah else 0L
                        while (true) {
                            if (batal()) throw GagalPembaruan("batal")
                            val n = masuk.read(buf)
                            if (n < 0) break
                            keluar.write(buf, 0, n)
                            dapat += n
                            if (total > 0) {
                                val p = (dapat * 100 / total).toInt().coerceAtMost(100)
                                if (p != persenAkhir) {
                                    persenAkhir = p
                                    kemajuan(p)
                                }
                            }
                        }
                    }
                }
                if (total > 0 && f.length() < total) throw java.io.IOException("terputus di ${f.length()} dari $total bita")
                break
            } catch (e: GagalPembaruan) {
                if (e.jenis == "batal") f.delete()
                throw e
            } catch (e: java.io.IOException) {
                val ruang = f.parentFile?.usableSpace ?: Long.MAX_VALUE
                if ((e.message ?: "").contains("ENOSPC") || (total > 0 && ruang < total - f.length())) {
                    f.delete()
                    throw GagalPembaruan("ruang", ukuranMbPolos(total * 2))
                }
                percobaan++
                catat("sambungan putus (${e.message}), percobaan ulang $percobaan dari 5, sudah ${f.length()} bita")
                if (percobaan >= 5) {
                    f.delete()
                    throw GagalPembaruan("putus", e.message ?: "")
                }
                try {
                    Thread.sleep(3000L * percobaan)
                } catch (x: InterruptedException) {
                }
            } finally {
                s.disconnect()
            }
        }
        val sha = shaBerkas(f)
        if (sha != b.sha) {
            f.delete()
            throw GagalPembaruan("sidik_jari", "diharapkan ${b.sha.take(12)}, didapat ${sha.take(12)}")
        }
    }

    private fun ukuranMbPolos(b: Long) = String.format(java.util.Locale.ROOT, "%.0f MB", b / 1_000_000.0)

    // Ruang kosong diperiksa sebelum mengunduh (berkas unduhan ditambah ruang untuk memasang).
    fun periksaRuang(c: Context, r: Rencana) {
        val perlu = (r.tambalan?.ukuran ?: 0L) + r.penuh.ukuran * 2 + 20_000_000L
        val ada = c.cacheDir.usableSpace
        if (r.penuh.ukuran > 0 && ada < perlu) throw GagalPembaruan("ruang", ukuranMbPolos(perlu - ada))
    }

    private fun shaBerkas(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    // Mengunduh pembaruan (tambalan lalu dirakit, atau APK utuh), lalu memeriksa sidik jari dan tanda tangannya.
    // Bila tambalan gagal dengan cara apa pun (selain dibatalkan), APK utuh diunduh sebagai cadangan.
    fun unduh(c: Context, i: Info, r: Rencana, kemajuan: (Int) -> Unit, batal: () -> Boolean, catat: (String) -> Unit = {}): File {
        periksaRuang(c, r)
        val f = berkas(c)
        val tb = r.tambalan
        var selesai = false
        if (tb != null) {
            val ft = File(f.parentFile, "tambalan.jtb")
            try {
                unduhBerkas(tb, ft, kemajuan, batal, catat)
                catat("tambalan terunduh ${tb.ukuran} bita, merakit APK")
                Tambal.terapkan(File(c.applicationInfo.sourceDir), ft, f) { batal() }
                val h = shaBerkas(f)
                if (h != r.penuh.sha) throw GagalPembaruan("sidik_jari", "hasil rakitan tidak cocok")
                catat("tambalan dirakit, sidik jari cocok")
                selesai = true
            } catch (e: Exception) {
                if (batal() || (e as? GagalPembaruan)?.jenis == "batal") {
                    ft.delete(); f.delete()
                    throw GagalPembaruan("batal")
                }
                catat("tambalan gagal (${e.message}), mengunduh APK utuh")
                f.delete()
            } finally {
                ft.delete()
            }
        }
        if (!selesai) unduhBerkas(r.penuh, f, kemajuan, batal, catat)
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
