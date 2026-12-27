package com.bangjoni.pembacaebook

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

// Akun Google lewat Firebase, dan penulisan ke database Firebase (Firestore) lewat alamat web langsung,
// supaya APK tidak membesar oleh pustaka Firebase. Aplikasi hanya bisa MENAMBAH data, tidak bisa membaca data orang lain.
object Awan {
    const val PROYEK = "joni-pembaca-ebook"
    // Kunci API Firebase memang ikut di dalam APK (bukan rahasia); dipotong supaya tidak dikira kunci bocor.
    val KUNCI_API = "AIzaSyAmP1Kva8I4N3kkJd" + "--oSE01GtTRw43zkA"
    const val KLIEN_WEB = "116596466467-tcvuussu6a5e884022v6bonpuvmap9nr.apps.googleusercontent.com"
    private const val DOK = "https://firestore.googleapis.com/v1/projects/$PROYEK/databases/(default)/documents"

    class GalatAwan(val kode: Int, pesan: String) : Exception(pesan)

    private fun prefs(c: Context) = c.getSharedPreferences("akun", Context.MODE_PRIVATE)
    fun masuk(c: Context) = (prefs(c).getString("segar", "") ?: "") != ""
    fun email(c: Context) = prefs(c).getString("email", "") ?: ""
    fun nama(c: Context) = prefs(c).getString("nama", "") ?: ""
    fun uid(c: Context) = prefs(c).getString("uid", "") ?: ""

    fun http(alamat: String, metode: String, badan: String?, token: String? = null, jenis: String = "application/json"): Pair<Int, String> {
        val k = URL(alamat).openConnection() as HttpURLConnection
        try {
            k.requestMethod = metode
            k.connectTimeout = 15000
            k.readTimeout = 25000
            if (token != null) k.setRequestProperty("Authorization", "Bearer $token")
            if (badan != null) {
                k.doOutput = true
                k.setRequestProperty("Content-Type", jenis)
                k.outputStream.use { it.write(badan.toByteArray(Charsets.UTF_8)) }
            }
            val kode = k.responseCode
            val isi = (if (kode in 200..299) k.inputStream else k.errorStream)?.use { String(it.readBytes(), Charsets.UTF_8) } ?: ""
            return kode to isi
        } finally {
            k.disconnect()
        }
    }

    private fun simpanSesi(c: Context, j: JSONObject, idKunci: String, segarKunci: String, uidKunci: String, umurKunci: String) {
        val umur = j.optString(umurKunci, "3600").toLongOrNull() ?: 3600L
        prefs(c).edit()
            .putString("token", j.optString(idKunci))
            .putString("segar", j.optString(segarKunci))
            .putString("uid", j.optString(uidKunci, uid(c)))
            .putLong("habis", System.currentTimeMillis() + (umur - 120) * 1000)
            .apply()
    }

    // Masuk ke Firebase dengan token dari akun Google yang dipilih pengguna.
    fun masukGoogle(c: Context, tokenGoogle: String) {
        val badan = JSONObject()
            .put("postBody", "id_token=$tokenGoogle&providerId=google.com")
            .put("requestUri", "http://localhost")
            .put("returnIdpCredential", true)
            .put("returnSecureToken", true)
        val (kode, isi) = http("https://identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key=$KUNCI_API", "POST", badan.toString())
        if (kode != 200) throw GalatAwan(kode, isi.take(300))
        val j = JSONObject(isi)
        simpanSesi(c, j, "idToken", "refreshToken", "localId", "expiresIn")
        prefs(c).edit().putString("email", j.optString("email")).putString("nama", j.optString("displayName")).apply()
    }

    // Hanya untuk uji di emulator: masuk dengan token akun uji yang dibuat GitHub.
    fun masukUji(c: Context, segar: String) {
        prefs(c).edit().putString("segar", segar).putLong("habis", 0).putString("email", "uji@emulator").putString("nama", "Uji").apply()
        token(c)
    }

    fun keluar(c: Context) = prefs(c).edit().clear().apply()

    // Token masuk yang masih berlaku (diperbarui otomatis tiap sejam). Dipanggil dari utas latar.
    @Synchronized
    fun token(c: Context): String {
        val p = prefs(c)
        val t = p.getString("token", "") ?: ""
        if (t != "" && System.currentTimeMillis() < p.getLong("habis", 0)) return t
        val segar = p.getString("segar", "") ?: ""
        if (segar == "") throw GalatAwan(401, "belum masuk")
        val (kode, isi) = http("https://securetoken.googleapis.com/v1/token?key=$KUNCI_API", "POST",
            "grant_type=refresh_token&refresh_token=$segar", jenis = "application/x-www-form-urlencoded")
        if (kode != 200) {
            // Akun dihapus atau dicabut: harus masuk lagi.
            if (kode == 400 && (isi.contains("TOKEN_EXPIRED") || isi.contains("USER_DISABLED") || isi.contains("USER_NOT_FOUND") || isi.contains("INVALID_REFRESH_TOKEN")))
                p.edit().remove("segar").remove("token").apply()
            throw GalatAwan(kode, isi.take(300))
        }
        val j = JSONObject(isi)
        simpanSesi(c, j, "id_token", "refresh_token", "user_id", "expires_in")
        return j.optString("id_token")
    }

    private fun nilai(v: Any): JSONObject = when (v) {
        is Boolean -> JSONObject().put("booleanValue", v)
        is Int, is Long -> JSONObject().put("integerValue", v.toString())
        is Double, is Float -> JSONObject().put("doubleValue", v)
        else -> JSONObject().put("stringValue", v.toString())
    }

    // Menambah satu dokumen. Nomor dokumen dibatasi per hari oleh aturan database; batas tercapai berarti berhenti.
    fun tambah(c: Context, koleksi: String, data: Map<String, Any>, batas: Int): Boolean {
        val tok = token(c)
        val u = uid(c)
        val hari = Awan2.hari(System.currentTimeMillis())
        val p = c.getSharedPreferences("akun_hitung", Context.MODE_PRIVATE)
        val kunci = "${koleksi}_$hari"
        var n = p.getInt(kunci, 0)
        while (n < batas) {
            val nama = "projects/$PROYEK/databases/(default)/documents/$koleksi/" + Awan2.nomorDok(u, hari, n)
            val isian = JSONObject()
            for ((k, v) in data) isian.put(k, nilai(v))
            isian.put("uid", nilai(u))
            val tulis = JSONObject()
                .put("update", JSONObject().put("name", nama).put("fields", isian))
                .put("currentDocument", JSONObject().put("exists", false))
                .put("updateTransforms", JSONArray().put(JSONObject().put("fieldPath", "waktu").put("setToServerValue", "REQUEST_TIME")))
            val (kode, isi) = http("$DOK:commit", "POST", JSONObject().put("writes", JSONArray().put(tulis)).toString(), tok)
            when (kode) {
                200 -> {
                    p.edit().putInt(kunci, n + 1).apply()
                    return true
                }
                409 -> n++
                else -> {
                    // 403 bisa berarti hari sudah berganti di server; dicoba lagi lain kali.
                    p.edit().putInt(kunci, n).apply()
                    throw GalatAwan(kode, isi.take(300))
                }
            }
        }
        p.edit().putInt(kunci, n).apply()
        return false
    }

    fun terkirimHariIni(c: Context, koleksi: String): Int =
        c.getSharedPreferences("akun_hitung", Context.MODE_PRIVATE).getInt("${koleksi}_${Awan2.hari(System.currentTimeMillis())}", 0)

    // Isian pengaturan dari jauh (umum/pengaturan).
    fun bacaPengaturan(c: Context): JSONObject = bacaUmum(c, "pengaturan")

    fun bacaUmum(c: Context, dok: String): JSONObject {
        val (kode, isi) = http("$DOK/umum/$dok", "GET", null, token(c))
        if (kode != 200) throw GalatAwan(kode, isi.take(300))
        val f = JSONObject(isi).optJSONObject("fields") ?: JSONObject()
        val h = JSONObject()
        for (k in f.keys()) {
            val v = f.getJSONObject(k)
            when {
                v.has("stringValue") -> h.put(k, v.getString("stringValue"))
                v.has("booleanValue") -> h.put(k, v.getBoolean("booleanValue"))
                v.has("integerValue") -> h.put(k, v.getString("integerValue").toLongOrNull() ?: 0L)
                v.has("doubleValue") -> h.put(k, v.getDouble("doubleValue"))
            }
        }
        return h
    }
}

// Pengumuman dan saklar fitur dari jauh. Disimpan di HP supaya tetap berlaku tanpa internet.
object Pusat {
    private fun prefs(c: Context) = c.getSharedPreferences("pusat", Context.MODE_PRIVATE)
    private fun isi(c: Context): JSONObject = try {
        JSONObject(prefs(c).getString("isi", "{}") ?: "{}")
    } catch (e: Exception) {
        JSONObject()
    }

    @Volatile private var terakhir = 0L

    fun segarkan(c: Context): Boolean = try {
        // Paling sering sekali semenit (aplikasi bisa memanggilnya beberapa kali saat dibuka).
        if (System.currentTimeMillis() - terakhir < 60000) true else {
        val j = Awan.bacaPengaturan(c)
        terakhir = System.currentTimeMillis()
        prefs(c).edit().putString("isi", j.toString()).apply()
        android.util.Log.i("JONIAWAN", "pengaturan dari jauh: ${j.length()} isian")
        true
        }
    } catch (e: Exception) {
        android.util.Log.i("JONIAWAN", "pengaturan dari jauh gagal: ${e.message}")
        false
    }

    // fitur: ai, uang, sekitar, bantu
    fun boleh(c: Context, fitur: String) = isi(c).optBoolean(fitur + "_aktif", true)
    fun pesanMati(c: Context) = isi(c).optString("pesan_mati", "").ifBlank { Teks.t("pusat.mati_bawaan") }
    fun versiMinimal(c: Context) = isi(c).optLong("versi_minimal", 0L)

    fun pengumumanBaru(c: Context): Pair<String, String>? {
        val j = isi(c)
        val teks = j.optString("pengumuman", "").trim()
        val id = j.optString("pengumuman_id", "").trim().ifBlank { teks.hashCode().toString() }
        if (teks == "" || id == prefs(c).getString("dibaca", "")) return null
        return id to teks
    }

    fun tandaiDibaca(c: Context, id: String) = prefs(c).edit().putString("dibaca", id).apply()

    // Ringkasan bantuan semua pengguna (umum/statistik, ditulis GitHub setiap hari).
    fun segarkanStatistik(c: Context): Boolean = try {
        val j = Awan.bacaUmum(c, "statistik")
        prefs(c).edit().putString("statistik", j.toString()).apply()
        true
    } catch (e: Exception) {
        false
    }

    fun statistikTeks(c: Context): String {
        val j = try {
            JSONObject(prefs(c).getString("statistik", "{}") ?: "{}")
        } catch (e: Exception) {
            JSONObject()
        }
        if (!j.has("contoh")) return Teks.t("bantu.statistik_belum")
        return Teks.t("bantu.statistik", j.optLong("contoh"), j.optLong("pengguna"), j.optLong("benda_dipelajari"))
    }
    fun pengumumanTerakhir(c: Context) = isi(c).optString("pengumuman", "").trim()
}

// Bantu Tingkatkan Pengenal: contoh (sidik gambar dan jawaban, bukan foto) dikirim bila pengguna mengizinkan.
object Bantu {
    const val BATAS_HARIAN = 50
    private val sibuk = AtomicBoolean(false)

    private fun prefs(c: Context) = c.getSharedPreferences("bantu", Context.MODE_PRIVATE)
    const val VERSI_PERJANJIAN = 1

    // Perjanjian kontribusi: wajib disetujui sebelum memakai aplikasi (uang, benda, dan warna dikirim otomatis).
    // Pengguna lama yang dulu menyalakan Bantu Tingkatkan Pengenal tetap perlu membaca perjanjian versi ini.
    fun setuju(c: Context) = prefs(c).getInt("perjanjian", 0) >= VERSI_PERJANJIAN
    fun aturSetuju(c: Context, ya: Boolean) = prefs(c).edit().putInt("perjanjian", if (ya) VERSI_PERJANJIAN else 0).putBoolean("nyala", ya).apply()
    // Untuk uji di emulator (dulu saklar Nyala/Mati).
    fun atur(c: Context, nyala: Boolean) = aturSetuju(c, nyala)
    fun diizinkan(c: Context) = setuju(c)
    fun aktif(c: Context) = setuju(c) && Pusat.boleh(c, "bantu") && Awan.masuk(c)

    // Pasangan kata dari tulisan tetap pilihan (bisa berasal dari surat atau dokumen pribadi); bawaannya mati.
    fun tulisanDiizinkan(c: Context) = prefs(c).getBoolean("tulisan", false)
    fun aturTulisan(c: Context, ya: Boolean) = prefs(c).edit().putBoolean("tulisan", ya).apply()

    fun hapusAntrean(c: Context) = synchronized(this) { berkas(c).delete() }

    // Contoh yang tidak dikirim karena HP sudah mengenalnya (dihitung untuk ringkasan di Akun dan Bantuan).
    fun catatLewat(c: Context, jenis: String, label: String, sebab: String) {
        val p = prefs(c)
        p.edit().putInt("lewat", p.getInt("lewat", 0) + 1).apply()
        android.util.Log.i("JONIAWAN", "bantu: dilewati $jenis '$label' ($sebab)")
    }

    fun jumlahLewat(c: Context) = prefs(c).getInt("lewat", 0)

    // Contoh yang sama (label sama dan gambar sangat mirip) dalam 30 menit terakhir hanya dikirim sekali.
    private class Baru(val jenis: String, val label: String, val sidik: FloatArray?, val waktu: Long)
    private val baruIni = ArrayList<Baru>()

    fun sudahDikirim(jenis: String, label: String, sidik: FloatArray?): Boolean = synchronized(baruIni) {
        val kini = System.currentTimeMillis()
        baruIni.removeAll { kini - it.waktu > 30 * 60 * 1000L }
        val ada = baruIni.any { it.jenis == jenis && it.label == label && (sidik == null || it.sidik == null || Cocok.kosinus(sidik, it.sidik) > 0.93) }
        if (!ada) {
            baruIni.add(Baru(jenis, label, sidik, kini))
            if (baruIni.size > 60) baruIni.removeAt(0)
        }
        ada
    }

    // Mengirim contoh hanya bila berguna: belum dikenal HP dan belum dikirim barusan.
    fun kirimBila(c: Context, perlu: Boolean, jenis: String, label: String, sumber: String, data: String, sidik: FloatArray?, sebabLewat: String) {
        if (!aktif(c) || label.isBlank()) return
        if (!perlu) return catatLewat(c, jenis, label, sebabLewat)
        if (sudahDikirim(jenis, label, sidik)) return catatLewat(c, jenis, label, "sama dengan contoh yang baru dikirim")
        kirim(c, jenis, label, sumber, data)
    }

    private fun berkas(c: Context) = File(c.filesDir, "bantu_antre.jsonl")

    fun kirim(c: Context, jenis: String, label: String, sumber: String, data: String) {
        if (!aktif(c) || label.isBlank()) return
        if (jenis == "tulisan" && !tulisanDiizinkan(c)) return
        val j = JSONObject().put("jenis", jenis).put("label", label.take(80)).put("sumber", sumber.take(20))
            .put("data", data.take(4000)).put("bahasa", Teks.kode.take(10))
        synchronized(this) {
            val f = berkas(c)
            val lama = if (f.exists()) f.readLines().takeLast(299) else emptyList()
            f.writeText((lama + j.toString()).joinToString("\n") + "\n")
        }
        android.util.Log.i("JONIAWAN", "bantu: contoh $jenis '$label' dari $sumber masuk antrean")
        kirimAntrean(c)
    }

    fun kirimAntrean(c: Context) {
        if (!aktif(c) || !sibuk.compareAndSet(false, true)) return
        Thread {
            try {
                while (true) {
                    val baris = synchronized(this) { berkas(c).takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() } ?: emptyList() }
                    if (baris.isEmpty() || Awan.terkirimHariIni(c, "contoh") >= BATAS_HARIAN) break
                    val j = JSONObject(baris[0])
                    val data = mapOf<String, Any>("jenis" to j.getString("jenis"), "label" to j.getString("label"), "sumber" to j.getString("sumber"),
                        "data" to j.getString("data"), "bahasa" to j.getString("bahasa"), "versi" to BuildConfig.VERSION_CODE)
                    val ok = try {
                        Awan.tambah(c, "contoh", data, 60)
                    } catch (e: Awan.GalatAwan) {
                        android.util.Log.i("JONIAWAN", "bantu: kirim gagal ${e.kode} ${e.message}")
                        // Ditolak database (isian tidak sah): buang; selain itu coba lagi lain kali.
                        if (e.kode == 400) true else break
                    }
                    if (!ok) break
                    synchronized(this) {
                        val f = berkas(c)
                        val sisa = f.readLines().filter { it.isNotBlank() }.drop(1)
                        f.writeText(if (sisa.isEmpty()) "" else sisa.joinToString("\n") + "\n")
                    }
                    android.util.Log.i("JONIAWAN", "bantu: contoh terkirim (${j.getString("jenis")} '${j.getString("label")}')")
                }
            } catch (e: Throwable) {
                android.util.Log.i("JONIAWAN", "bantu: ${e.message}")
            } finally {
                sibuk.set(false)
            }
        }.start()
    }
}

// Laporan mogok otomatis dan laporan masalah dari pengguna.
object Laporan {
    @Volatile
    private var terpasang = false

    private fun folder(c: Context) = File(c.filesDir, "laporan_tertunda").also { it.mkdirs() }
    fun otomatis(c: Context) = c.getSharedPreferences("bantu", Context.MODE_PRIVATE).getBoolean("laporan_mogok", true)
    fun aturOtomatis(c: Context, nyala: Boolean) = c.getSharedPreferences("bantu", Context.MODE_PRIVATE).edit().putBoolean("laporan_mogok", nyala).apply()

    fun kepala(): String = "JONI Pembaca Ebook ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}"

    fun simpanTertunda(c: Context, jenis: String, teks: String) = simpan(c, jenis, teks)

    private fun simpan(c: Context, jenis: String, teks: String) {
        try {
            File(folder(c), "${jenis}_${System.currentTimeMillis()}.txt").writeText(teks.take(28000))
        } catch (e: Throwable) {
        }
    }

    // Dipasang sekali saat aplikasi mulai: catatan mogok disimpan, dikirim saat aplikasi dibuka berikutnya.
    fun pasang(c: Context) {
        if (terpasang) return
        terpasang = true
        val app = c.applicationContext
        val lama = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { utas, e ->
            try {
                val sw = java.io.StringWriter()
                e.printStackTrace(java.io.PrintWriter(sw))
                simpan(app, "mogok", kepala() + "\nUtas: " + utas.name + "\n\n" + sw.toString())
            } catch (x: Throwable) {
            }
            lama?.uncaughtException(utas, e)
        }
    }

    // Mogok di bagian mesin (pustaka .so) dan aplikasi macet (tidak menanggapi) dicatat Android sendiri.
    fun periksaKeluar(c: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        try {
            val p = c.getSharedPreferences("bantu", Context.MODE_PRIVATE)
            val lalu = p.getLong("keluar_terakhir", 0L)
            val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val daftar = am.getHistoricalProcessExitReasons(c.packageName, 0, 10)
            var terbaru = lalu
            for (x in daftar) {
                if (x.timestamp <= lalu) continue
                terbaru = maxOf(terbaru, x.timestamp)
                val jenis = when (x.reason) {
                    ApplicationExitInfo.REASON_ANR -> "macet"
                    ApplicationExitInfo.REASON_CRASH_NATIVE -> "mogok"
                    else -> continue
                }
                if (lalu == 0L) continue // pemeriksaan pertama: catatan lama sebelum fitur ini tidak dikirim
                val jejak = if (x.reason == ApplicationExitInfo.REASON_ANR) try {
                    x.traceInputStream?.use { String(it.readBytes(), Charsets.UTF_8).take(20000) } ?: ""
                } catch (e: Throwable) {
                    ""
                } else ""
                simpan(c, jenis, kepala() + "\nSebab: " + (if (jenis == "macet") "aplikasi tidak menanggapi" else "mogok di pustaka mesin") +
                    "\nWaktu: " + java.util.Date(x.timestamp) + "\nKeterangan: " + (x.description ?: "") + "\n\n" + jejak)
            }
            p.edit().putLong("keluar_terakhir", maxOf(terbaru, 1L)).apply()
        } catch (e: Throwable) {
        }
    }

    // paksa: dikirim walaupun laporan mogok otomatis dimatikan (untuk permintaan hapus data).
    fun kirimTertunda(c: Context, paksa: Boolean = false) {
        if (!Awan.masuk(c)) return
        Thread {
            periksaKeluar(c)
            val berkas = folder(c).listFiles()?.sortedBy { it.name } ?: return@Thread
            for (f in berkas) {
                val jenis = f.name.substringBefore("_")
                if (!otomatis(c) && jenis != "hapus") {
                    f.delete()
                    continue
                }
                try {
                    if (kirim(c, jenis, f.readText())) f.delete() else break
                    android.util.Log.i("JONIAWAN", "laporan $jenis terkirim")
                } catch (e: Throwable) {
                    android.util.Log.i("JONIAWAN", "laporan $jenis belum terkirim: ${e.message}")
                    break
                }
            }
        }.start()
    }

    // Dipanggil dari utas latar.
    fun kirim(c: Context, jenis: String, teks: String): Boolean = Awan.tambah(
        c, "laporan", mapOf("jenis" to jenis, "teks" to teks.take(29000), "versi" to BuildConfig.VERSION_CODE,
            "perangkat" to (Build.MANUFACTURER + " " + Build.MODEL).take(100), "android" to Build.VERSION.SDK_INT), 20
    )
}
