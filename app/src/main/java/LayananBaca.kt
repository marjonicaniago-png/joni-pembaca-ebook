package com.bangjoni.pembacaebook

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

// Mesin suara yang terpasang di HP. Tiap bahasa boleh punya mesin, suara, kecepatan, dan nada sendiri (seperti Pelita Muslim).
// Hanya mesin yang dipilih yang dibuka; tidak ada perpindahan diam-diam ke mesin lain.
class MesinSuara(val nama: String) {
    var tts: TextToSpeech? = null
    var siap = false
    var selesaiInit = false
    private val dukung = HashMap<String, Locale?>()

    // Locale yang dipakai untuk bahasa itu, atau null bila mesin tidak punya suaranya.
    // Dilihat dari daftar suara yang terpasang, karena sebagian mesin menolak kode bahasa tanpa negara.
    fun lokal(kode: String): Locale? {
        val t = tts ?: return null
        if (!siap) return null
        if (dukung.containsKey(kode)) return dukung[kode]
        val sama = setOf(kode, if (kode == "id") "in" else if (kode == "he") "iw" else kode)
        var hasil: Locale? = null
        try {
            val suara = t.voices?.filter { v ->
                v.locale.language in sama && !v.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
            } ?: emptyList()
            hasil = (suara.firstOrNull { !it.isNetworkConnectionRequired } ?: suara.firstOrNull())?.locale
        } catch (e: Exception) {
        }
        if (hasil == null) {
            for (l in listOf(Locale.forLanguageTag(kode), Locale(kode), Locale(kode, Locale.getDefault().country))) {
                val r = try {
                    t.isLanguageAvailable(l)
                } catch (e: Exception) {
                    TextToSpeech.LANG_NOT_SUPPORTED
                }
                if (r >= TextToSpeech.LANG_AVAILABLE) {
                    hasil = l
                    break
                }
            }
        }
        dukung[kode] = hasil
        return hasil
    }

    fun mendukung(kode: String) = lokal(kode) != null

    fun matikan() {
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (e: Exception) {
        }
        tts = null
        siap = false
    }

    companion object {
        const val GOOGLE = "com.google.android.tts"

        fun daftarPaket(c: Context): List<String> {
            val h = ArrayList<String>()
            try {
                for (r in c.packageManager.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)) {
                    val p = r.serviceInfo?.packageName ?: continue
                    if (p !in h) h.add(p)
                }
            } catch (e: Exception) {
            }
            return h
        }

        fun bawaan(c: Context): String = try {
            Settings.Secure.getString(c.contentResolver, "tts_default_synth") ?: ""
        } catch (e: Exception) {
            ""
        }

        // Mesin umum: pilihan pengguna; bila belum memilih, utamakan Google lalu mesin lain yang bukan mesin bawaan HP
        // (mesin bawaan HP biasanya juga dipakai pembaca layar).
        fun utama(c: Context): String {
            val semua = daftarPaket(c)
            val pilih = c.prefs.getString("mesin", "") ?: ""
            if (pilih in semua) return pilih
            val b = bawaan(c)
            return (listOf(GOOGLE) + semua).firstOrNull { it in semua && it != b } ?: b.ifEmpty { semua.firstOrNull() ?: "" }
        }

        // Mesin untuk satu bahasa: pilihan khusus bahasa itu, atau mesin umum.
        fun untukBahasa(c: Context, kode: String): String {
            val k = c.prefs.getString("mesin_$kode", "") ?: ""
            return if (k != "" && k in daftarPaket(c)) k else utama(c)
        }

        // Semua mesin yang dipakai: mesin umum ditambah pilihan khusus tiap bahasa.
        fun dipakai(c: Context): List<String> {
            val h = LinkedHashSet<String>()
            utama(c).let { if (it != "") h.add(it) }
            val semua = daftarPaket(c)
            for ((k, v) in c.prefs.all) if (k.startsWith("mesin_") && v is String && v in semua) h.add(v)
            return h.toList()
        }

        fun buat(c: Context, nama: List<String>, siapSemua: (List<MesinSuara>) -> Unit): List<MesinSuara> {
            val h = Handler(Looper.getMainLooper())
            val daftar = nama.map { MesinSuara(it) }
            var sudah = false
            fun periksa() {
                if (!sudah && daftar.all { it.selesaiInit }) {
                    sudah = true
                    siapSemua(daftar)
                }
            }
            for (m in daftar) {
                m.tts = try {
                    TextToSpeech(c.applicationContext, { st ->
                        h.post {
                            m.siap = st == TextToSpeech.SUCCESS
                            m.selesaiInit = true
                            periksa()
                        }
                    }, m.nama)
                } catch (e: Exception) {
                    m.selesaiInit = true
                    null
                }
            }
            // Mesin yang terlambat siap tetap dipakai begitu siap; batas waktu ini hanya supaya bacaan tidak menunggu selamanya.
            h.postDelayed({
                daftar.forEach { it.selesaiInit = true }
                periksa()
            }, 15000)
            if (daftar.isEmpty()) h.post { periksa() }
            return daftar
        }

        // Pengaturan bacaan ala Pelita Muslim: satu mesin untuk tulisan Latin, satu untuk tulisan Arab,
        // masing-masing dengan suara, kecepatan, dan nada sendiri. "" berarti mesin bawaan HP.
        fun mesinLatin(c: Context): String = c.prefs.getString("mesin_latin", null) ?: (c.prefs.getString("mesin", "") ?: "")
        fun mesinArab(c: Context): String = c.prefs.getString("mesin_arab", null) ?: mesinLatin(c)
        fun lajuLatin(c: Context): Int = c.prefs.getInt("laju_latin", c.prefs.getInt("laju", 100))
        fun lajuArab(c: Context): Int = c.prefs.getInt("laju_arab", lajuLatin(c))
        fun nadaLatin(c: Context): Int = c.prefs.getInt("nada_latin", c.prefs.getInt("nada", 100))
        fun nadaArab(c: Context): Int = c.prefs.getInt("nada_arab", nadaLatin(c))
        fun labelPaket(c: Context, paket: String): String =
            if (paket == "") t("sbc.bawaan_hp") + " (" + label(c, bawaan(c)) + ")" else label(c, paket)

        fun label(c: Context, paket: String): String = try {
            val ai = c.packageManager.getApplicationInfo(paket, 0)
            c.packageManager.getApplicationLabel(ai).toString()
        } catch (e: Exception) {
            paket
        }

        fun terapkanSuara(c: Context, t: TextToSpeech, kode: String) {
            val nm = c.prefs.getString("suara_$kode", "") ?: ""
            if (nm == "") return
            try {
                t.voices?.firstOrNull { it.name == nm }?.let { t.voice = it }
            } catch (e: Exception) {
            }
        }

        // Kecepatan dan nada: milik bahasa itu bila diatur, selain itu pengaturan umum.
        fun laju(c: Context, kode: String): Int = c.prefs.getInt("laju_$kode", 0).let { if (it > 0) it else c.prefs.getInt("laju", 100) }
        fun nada(c: Context, kode: String): Int = c.prefs.getInt("nada_$kode", 0).let { if (it > 0) it else c.prefs.getInt("nada", 100) }
    }
}

// Mode Baca Terus: berjalan di latar belakang dengan kontrol di notifikasi, layar kunci, dan headset.
class LayananBaca : Service(), AudioManager.OnAudioFocusChangeListener {
    companion object {
        const val KANAL = "baca"
        const val NOMOR = 7
        const val MULAI = "mulai"
        const val JEDA = "jeda"
        const val LANJUT = "lanjut"
        const val TOGGLE = "toggle"
        const val MAJU = "maju"
        const val MUNDUR = "mundur"
        const val BERHENTI = "berhenti"
        const val UJI = "uji"
        const val TERAPKAN = "terapkan"
        const val SEKALI = "sekali"
        const val UJI_BAHASA = "uji_bahasa"
        const val UCAP = "ucap"

        // Teks yang dibacakan oleh aksi UCAP (misalnya membandingkan tulisan asli dan hasil AI).
        @Volatile
        var teksUcap: List<String> = emptyList()

        @Volatile
        var berjalan = false
        var bicara = false
        var posisi = 0
        var kunciBuku = ""
        var tidurSampai = 0L
        var tidurBab = false
        var padaUbah: (() -> Unit)? = null
        val bahasaKurang = LinkedHashSet<String>()
        var infoSuara = ""

        fun kirim(c: Context, aksi: String, pos: Int = -1) {
            if (aksi != MULAI && aksi != UJI && aksi != SEKALI && aksi != UJI_BAHASA && aksi != UCAP && !berjalan) return
            val i = Intent(c, LayananBaca::class.java).setAction(aksi).putExtra("pos", pos)
            try {
                c.startForegroundService(i)
            } catch (e: Exception) {
                Toast.makeText(c, t("suara.gagal_mulai") + " " + (e.message ?: ""), Toast.LENGTH_LONG).show()
            }
        }

        fun ujiBahasa(c: Context, kode: String) {
            val i = Intent(c, LayananBaca::class.java).setAction(UJI_BAHASA).putExtra("kode", kode)
            try {
                c.startForegroundService(i)
            } catch (e: Exception) {
            }
        }

        fun infoTidur(): String {
            if (tidurBab) return t("tidur.akhir_bab_aktif")
            if (tidurSampai <= 0) return ""
            val sisa = ((tidurSampai - System.currentTimeMillis()) / 60000L).coerceAtLeast(0) + 1
            return t("tidur.sisa", sisa)
        }
    }

    private val h = Handler(Looper.getMainLooper())
    private val pekerja = Executors.newSingleThreadExecutor()
    private var mLatin: TextToSpeech? = null
    private var mArab: TextToSpeech? = null
    private var paketLatin = ""
    private var paketArab = ""
    private var mesinSiap = false
    private var buku: BukuAktif? = null
    private var uji: List<String>? = null
    private var ujiKode: String? = null
    private var sekali = false
    private var gen = 0
    private var bagian: List<Format.Bagian> = emptyList()
    private var bagianKe = 0
    private var galatBeruntun = 0
    private var fokus: AudioFocusRequest? = null
    private var jedaSementara = false
    private var jedaPanggilan = false
    private var jedaSejak = 0L
    private var bangun: PowerManager.WakeLock? = null
    private lateinit var sesi: MediaSession
    private lateinit var am: AudioManager
    private var kamusTeks: String? = null
    private var kamus: List<Logika.Aturan> = emptyList()
    private val siapan = ConcurrentHashMap<String, List<Format.Bagian>>()
    private val sudahDiberitahu = HashSet<String>()

    private val ATRIBUT = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    private val bising = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && bicara) jeda()
        }
    }

    private val periksa = object : Runnable {
        override fun run() {
            val sekarang = System.currentTimeMillis()
            val telepon = am.mode == AudioManager.MODE_RINGTONE || am.mode == AudioManager.MODE_IN_CALL
            if (telepon && bicara) {
                jeda(false)
                jedaPanggilan = true
            } else if (!telepon && jedaPanggilan && !bicara) {
                jedaPanggilan = false
                h.postDelayed({ if (!bicara && berjalan) mainkan() }, 1500)
            }
            if (tidurSampai in 1..sekarang) {
                tidurSampai = 0
                umumkan(t("tidur.selesai"))
                berhenti()
                return
            }
            if (!bicara && !jedaPanggilan && !jedaSementara && jedaSejak > 0 && sekarang - jedaSejak > 30 * 60000L) {
                berhenti()
                return
            }
            h.postDelayed(this, 2000)
        }
    }

    private val pendengar = object : UtteranceProgressListener() {
        override fun onStart(id: String?) {}
        override fun onDone(id: String?) {
            h.post { selesaiUcap(id, false) }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(id: String?) {
            h.post { selesaiUcap(id, true) }
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Laporan.pasang(this)
        Teks.muat(this)
        berjalan = true
        am = getSystemService(AudioManager::class.java)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(KANAL, t("notif.kanal"), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                setSound(null, null)
            })
        sesi = MediaSession(this, "JoniPembacaEbook")
        sesi.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = mainkan()
            override fun onPause() = jeda()
            override fun onSkipToNext() = geser(1)
            override fun onSkipToPrevious() = geser(-1)
            override fun onFastForward() = geserBab(1)
            override fun onRewind() = geserBab(-1)
            override fun onStop() = berhenti()
        })
        sesi.isActive = true
        val f = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(bising, f, Context.RECEIVER_EXPORTED) else registerReceiver(bising, f)
        bangun = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "joni:bacaan")
        h.postDelayed(periksa, 2000)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        tampilkanDepan()
        when (intent?.action) {
            MULAI -> {
                val b = Buku.aktif
                if (b == null || b.isi.baris.isEmpty()) {
                    berhenti()
                    return START_NOT_STICKY
                }
                uji = null
                sekali = false
                if (buku !== b) siapan.clear()
                buku = b
                kunciBuku = b.kunci
                val p = intent.getIntExtra("pos", -1)
                posisi = (if (p >= 0) p else posisi).coerceIn(0, b.isi.baris.size - 1)
                mainkan()
            }
            UJI -> {
                uji = listOf(t("uji.kalimat"), "This is an example of an English voice.", "بِسْمِ اللَّهِ الرَّحْمَنِ الرَّحِيمِ")
                ujiKode = null
                siapan.clear()
                posisi = 0
                mainkan()
            }
            UCAP -> {
                val isi = teksUcap.filter { it.isNotBlank() }
                if (isi.isEmpty()) {
                    if (!bicara) berhenti()
                    return START_NOT_STICKY
                }
                uji = isi
                ujiKode = Buku.aktif?.bahasa
                siapan.clear()
                posisi = 0
                mainkan()
            }
            UJI_BAHASA -> {
                val kode = intent.getStringExtra("kode") ?: Teks.kode
                val l = Locale.forLanguageTag(kode)
                uji = listOf(l.getDisplayLanguage(l).ifEmpty { kode } + ". JONI Pembaca Ebook. 1, 2, 3.")
                ujiKode = kode
                siapan.clear()
                posisi = 0
                diamkan()
                matikanMesin()
                mainkan()
            }
            SEKALI -> {
                // Saat dijeda: pindah ke baris itu dan bacakan sekali saja.
                val b = Buku.aktif
                if (b == null || b.isi.baris.isEmpty()) {
                    if (!bicara) berhenti()
                    return START_NOT_STICKY
                }
                uji = null
                if (buku !== b) siapan.clear()
                buku = b
                kunciBuku = b.kunci
                posisi = intent.getIntExtra("pos", posisi).coerceIn(0, b.isi.baris.size - 1)
                sekali = true
                mainkan()
            }
            TERAPKAN -> {
                // Pengaturan baru langsung berlaku: mesin dibuat ulang bila perlu, paragraf sekarang diulang dengan pengaturan baru.
                siapan.clear()
                if (mLatin != null && (MesinSuara.mesinLatin(this) != paketLatin || MesinSuara.mesinArab(this) != paketArab)) {
                    diamkan()
                    matikanMesin()
                    if (bicara) mainkan() else perbarui()
                } else if (bicara) {
                    diamkan()
                    ucapSekarang()
                }
            }
            JEDA -> jeda()
            LANJUT -> mainkan()
            TOGGLE -> if (bicara) jeda() else mainkan()
            MAJU -> geser(1)
            MUNDUR -> geser(-1)
            BERHENTI -> berhenti()
            else -> if (buku == null && uji == null) berhenti()
        }
        return START_NOT_STICKY
    }

    private fun tampilkanDepan() {
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOMOR, notif(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(NOMOR, notif())
        } catch (e: Exception) {
        }
    }

    // ---------- mesin suara ----------

    // Sama seperti Pelita Muslim: mesin Latin dan mesin Arab dinyalakan, ditunggu sampai keduanya siap, lalu langsung dipakai.
    private fun buatTts(paket: String, selesai: (Boolean) -> Unit): TextToSpeech? {
        var baru: TextToSpeech? = null
        val dengar = TextToSpeech.OnInitListener { st ->
            h.post {
                if (st == TextToSpeech.SUCCESS) {
                    try {
                        baru?.setAudioAttributes(ATRIBUT)
                        baru?.setOnUtteranceProgressListener(pendengar)
                    } catch (e: Exception) {
                    }
                    selesai(true)
                } else selesai(false)
            }
        }
        return try {
            val x = if (paket == "") TextToSpeech(applicationContext, dengar) else TextToSpeech(applicationContext, dengar, paket)
            baru = x
            x
        } catch (e: Exception) {
            h.post { selesai(false) }
            null
        }
    }

    private fun siapkanMesin() {
        if (mLatin != null) return
        mesinSiap = false
        val pl = MesinSuara.mesinLatin(this)
        val pa = MesinSuara.mesinArab(this)
        paketLatin = pl
        paketArab = pa
        var siapL = false
        var siapA = false
        fun cek() {
            if (mesinSiap || !siapL || !siapA) return
            mesinSiap = true
            if (bicara) ucapSekarang()
        }
        mLatin = buatTts(pl) { ok ->
            if (!ok) {
                umumkan(t("suara.tidak_ada_mesin"))
                matikanMesin()
                jeda()
            } else {
                siapL = true
                if (pa == pl) {
                    mArab = mLatin
                    siapA = true
                }
                cek()
            }
        }
        if (pa != pl) {
            mArab = buatTts(pa) { ok ->
                if (!ok) mArab = mLatin
                siapA = true
                cek()
            }
        }
    }

    private fun matikanMesin() {
        for (x in listOf(mLatin, mArab).distinct()) {
            try {
                x?.stop()
                x?.shutdown()
            } catch (e: Exception) {
            }
        }
        mLatin = null
        mArab = null
        mesinSiap = false
    }

    private fun aturanKamus(): List<Logika.Aturan> {
        val t = prefs.getString("kamus", Logika.KAMUS_BAWAAN) ?: ""
        if (t != kamusTeks) {
            kamusTeks = t
            kamus = Logika.siapkanKamus(Logika.bacaKamus(t))
        }
        return kamus
    }

    private fun sumber(): List<String> = uji ?: buku?.isi?.baris ?: emptyList()

    private fun bahasaBawaan(): String = if (uji != null) (ujiKode ?: Teks.kode) else buku?.bahasa ?: Teks.kode

    // Teks paragraf dipecah per bahasa lalu dibersihkan. Dikerjakan di utas lain karena pengenal bahasa butuh waktu.
    private fun olah(teks: String, bawaan: String): List<Format.Bagian> {
        var s = teks
        if (prefs.getBoolean("kamus_aktif", true)) s = Logika.terapkanKamus(s, aturanKamus())
        val bag = if (ujiKode == null && prefs.getBoolean("lafal_otomatis", true)) Format.segmenkan(s, bawaan) { Kenali.bahasa(it) }
        else listOf(Format.Bagian(bawaan, s))
        val tingkat = prefs.getInt("tanda_baca", 1)
        val emoji = prefs.getBoolean("lewati_emoji", true)
        val tautan = prefs.getBoolean("tautan_pendek", true)
        val lewatiRusak = prefs.getBoolean("lewati_arab_rusak", true)
        return bag.filter { b ->
            val rusak = lewatiRusak && b.teks.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.ARABIC } && Format.arabRusak(b.teks)
            if (rusak) h.post { beritahuSekali("arab_rusak", t("suara.arab_rusak")) }
            !rusak
        }.map { Format.Bagian(it.bahasa, Format.bersihSuara(Format.buangNomorDaftarIsi(it.teks), tingkat, t("suara.tautan"), emoji, tautan)) }
            .filter { it.teks.any { c -> c.isLetterOrDigit() } }
    }

    private fun kunciSiapan(i: Int) = "$kunciBuku#$i#${uji != null}"

    private fun siapkanBerikut(i: Int) {
        val s = sumber()
        if (i !in s.indices) return
        val k = kunciSiapan(i)
        if (siapan.containsKey(k)) return
        val teks = s[i]
        val bawaan = bahasaBawaan()
        pekerja.execute {
            try {
                siapan[k] = olah(teks, bawaan)
            } catch (e: Throwable) {
            }
        }
    }

    private fun ucapSekarang() {
        val s = sumber()
        if (!mesinSiap) return
        gen++
        val g = gen
        if (posisi >= s.size) {
            val selesaiUji = uji != null
            posisi = (s.size - 1).coerceAtLeast(0)
            bicara = false
            lepasBangun()
            if (selesaiUji) {
                uji = null
                ujiKode = null
                posisi = Simpan.posisi(this, kunciBuku)
                if (buku == null) berhenti() else perbarui()
                return
            }
            simpan()
            mLatin?.speak(t("suara.buku_selesai"), TextToSpeech.QUEUE_FLUSH, null, "akhir_$g")
            perbarui()
            return
        }
        perbarui()
        val k = kunciSiapan(posisi)
        val ada = siapan[k]
        if (ada != null) {
            mulaiBagian(ada, g)
            siapkanBerikut(posisi + 1)
            return
        }
        val teks = s[posisi]
        val bawaan = bahasaBawaan()
        pekerja.execute {
            val hasil = try {
                olah(teks, bawaan)
            } catch (e: Throwable) {
                listOf(Format.Bagian(bawaan, teks))
            }
            siapan[k] = hasil
            h.post {
                if (g == gen && bicara) {
                    mulaiBagian(hasil, g)
                    siapkanBerikut(posisi + 1)
                }
            }
        }
    }

    private fun mulaiBagian(b: List<Format.Bagian>, g: Int) {
        if (g != gen) return
        bagian = b
        bagianKe = 0
        ucapBagian(g)
    }

    private fun ucapBagian(g: Int) {
        if (g != gen || !bicara) return
        if (bagianKe >= bagian.size) {
            paragrafSelesai()
            return
        }
        val b = bagian[bagianKe]
        val kode = b.bahasa
        val hurufArab = b.teks.count { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.ARABIC }
        val arab = kode in setOf("ar", "ur", "fa", "ps", "ku", "sd", "ug") || hurufArab * 2 > b.teks.count { it.isLetter() }
        val t = (if (arab) mArab else mLatin) ?: return
        val paket = if (arab) paketArab else paketLatin
        var dipakai = kode
        try {
            if (arab) {
                // Tulisan Arab: mesin Arab. Bila mesin menolak bahasa Arab, bagian ini dilewati (seperti Pelita Muslim).
                var r = t.setLanguage(Locale.forLanguageTag(kode))
                if (r < 0 && kode != "ar") {
                    r = t.setLanguage(Locale("ar"))
                    dipakai = "ar"
                }
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    catatKurang(dipakai, paket)
                    bagianKe++
                    h.post { ucapBagian(g) }
                    return
                }
                pasangSuara(t, prefs.getString("suara_arab", "") ?: "", setOf("ar", dipakai))
                t.setSpeechRate(MesinSuara.lajuArab(this) / 100f)
                t.setPitch(MesinSuara.nadaArab(this) / 100f)
            } else {
                // Tulisan lain: mesin Latin dengan lafal bahasanya. Tulisan Latin tidak pernah dilewati:
                // bila mesin menolak lafalnya, dibaca dengan bahasa utama buku, lalu bahasa Indonesia.
                var r = t.setLanguage(Locale.forLanguageTag(kode))
                if (r < 0) {
                    val latin = b.teks.count { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN } * 2 > b.teks.count { it.isLetter() }
                    if (!latin) {
                        catatKurang(kode, paket)
                        bagianKe++
                        h.post { ucapBagian(g) }
                        return
                    }
                    val utama = bahasaBawaan()
                    r = t.setLanguage(Locale.forLanguageTag(utama))
                    dipakai = utama
                    if (r < 0) {
                        t.setLanguage(Locale("id", "ID"))
                        dipakai = "id"
                    }
                }
                pasangSuara(t, prefs.getString("suara_latin", "") ?: "", setOf(dipakai))
                t.setSpeechRate(MesinSuara.lajuLatin(this) / 100f)
                t.setPitch(MesinSuara.nadaLatin(this) / 100f)
            }
        } catch (e: Exception) {
        }
        infoSuara = t("suara.info", MesinSuara.labelPaket(this, paket), Teks.namaBahasa(dipakai))
        perbarui()
        val maks = try {
            minOf(3000, TextToSpeech.getMaxSpeechInputLength() - 20)
        } catch (e: Exception) {
            3000
        }
        val pot = Logika.potongUcapan(b.teks, maks)
        pot.forEachIndexed { j, s ->
            val id = if (j == pot.lastIndex) "a_${g}_$bagianKe" else "b_${g}_${bagianKe}_$j"
            t.speak(s, if (j == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
        }
    }

    // Varian suara pilihan pengguna hanya dipakai bila bahasanya sama dengan yang sedang dibacakan.
    private fun pasangSuara(t: TextToSpeech, nama: String, bahasa: Set<String>) {
        if (nama == "") return
        try {
            val v = t.voices?.firstOrNull { it.name == nama } ?: return
            val l = v.locale.language
            val cocok = bahasa.any { it == l || (it == "id" && l == "in") || (it == "in" && l == "id") }
            if (cocok) t.voice = v
        } catch (e: Exception) {
        }
    }

    private fun beritahuSekali(kunci: String, pesan: String) {
        if (sudahDiberitahu.add(kunci)) umumkan(pesan)
    }

    private fun catatKurang(kode: String, mesinNama: String) {
        bahasaKurang.add(kode)
        if (sudahDiberitahu.add(kode)) umumkan(t("suara.kurang_di", MesinSuara.labelPaket(this, mesinNama), Teks.namaBahasa(kode)))
    }

    private fun selesaiUcap(id: String?, galat: Boolean) {
        if (id == null || !bicara) return
        if (id != "a_${gen}_$bagianKe") return
        if (galat) {
            galatBeruntun++
            if (galatBeruntun >= 4) {
                galatBeruntun = 0
                umumkan(t("suara.sering_gagal"))
                jeda()
                return
            }
        } else galatBeruntun = 0
        bagianKe++
        ucapBagian(gen)
    }

    private fun paragrafSelesai() {
        if (sekali) {
            sekali = false
            jeda()
            return
        }
        val b = buku
        val baru = posisi + 1
        if (uji == null && b != null && tidurBab && b.isi.bab.any { it.baris == baru }) {
            tidurBab = false
            posisi = baru
            jeda()
            umumkan(t("tidur.akhir_bab"))
            return
        }
        posisi = baru
        simpan()
        val jedaMs = prefs.getInt("jeda_paragraf", 0).toLong()
        if (jedaMs > 0) {
            val g = gen
            h.postDelayed({ if (g == gen && bicara) ucapSekarang() }, jedaMs)
        } else ucapSekarang()
    }

    // ---------- kendali ----------

    private fun mainkan() {
        if (buku == null && uji == null) return berhenti()
        bicara = true
        jedaSementara = false
        jedaSejak = 0
        mintaFokus()
        ambilBangun()
        siapkanMesin()
        if (mesinSiap) ucapSekarang() else perbarui()
    }

    private fun diamkan() {
        gen++
        for (x in listOf(mLatin, mArab).distinct()) {
            try {
                x?.stop()
            } catch (e: Exception) {
            }
        }
    }

    private fun jeda(lepasFokusJuga: Boolean = true) {
        bicara = false
        infoSuara = ""
        diamkan()
        if (lepasFokusJuga) lepasFokus()
        lepasBangun()
        jedaSejak = System.currentTimeMillis()
        simpan()
        perbarui()
    }

    private fun geser(d: Int) {
        val n = sumber().size
        if (n == 0) return
        posisi = (posisi + d).coerceIn(0, n - 1)
        simpan()
        if (bicara) {
            diamkan()
            ucapSekarang()
        } else perbarui()
    }

    private fun geserBab(d: Int) {
        val b = buku ?: return
        val bab = b.isi.bab
        if (bab.isEmpty()) return geser(d * 10)
        val tujuan = if (d > 0) bab.firstOrNull { it.baris > posisi }?.baris else bab.lastOrNull { it.baris < posisi }?.baris
        posisi = tujuan ?: if (d > 0) b.isi.baris.size - 1 else 0
        simpan()
        if (bicara) {
            diamkan()
            ucapSekarang()
        } else perbarui()
    }

    private fun berhenti() {
        bicara = false
        diamkan()
        simpan()
        matikanMesin()
        lepasFokus()
        lepasBangun()
        tidurSampai = 0
        tidurBab = false
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (e: Exception) {
        }
        stopSelf()
    }

    override fun onDestroy() {
        berjalan = false
        bicara = false
        h.removeCallbacksAndMessages(null)
        simpan()
        matikanMesin()
        pekerja.shutdownNow()
        lepasFokus()
        lepasBangun()
        try {
            unregisterReceiver(bising)
        } catch (e: Exception) {
        }
        try {
            sesi.isActive = false
            sesi.release()
        } catch (e: Exception) {
        }
        padaUbah?.invoke()
        super.onDestroy()
    }

    private fun simpan() {
        if (uji != null) return
        val b = buku ?: return
        val teks = b.isi.baris.getOrNull(posisi) ?: return
        Simpan.simpanPosisi(this, b.kunci, posisi, Format.cuplikan(teks))
    }

    private fun umumkan(s: String) {
        h.post { Toast.makeText(applicationContext, s, Toast.LENGTH_LONG).show() }
    }

    // ---------- fokus audio ----------

    private fun mintaFokus() {
        if (fokus != null) return
        val f = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(ATRIBUT)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(this, h).build()
        fokus = f
        try {
            am.requestAudioFocus(f)
        } catch (e: Exception) {
        }
    }

    private fun lepasFokus() {
        val f = fokus ?: return
        fokus = null
        try {
            am.abandonAudioFocusRequest(f)
        } catch (e: Exception) {
        }
    }

    override fun onAudioFocusChange(f: Int) {
        if (prefs.getBoolean("abaikan_suara_lain", true)) return
        when (f) {
            AudioManager.AUDIOFOCUS_LOSS -> if (bicara) jeda()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (bicara) {
                jeda(false)
                jedaSementara = true
            }
            AudioManager.AUDIOFOCUS_GAIN -> if (jedaSementara && !bicara) {
                jedaSementara = false
                mainkan()
            }
        }
    }

    private fun ambilBangun() {
        try {
            if (bangun?.isHeld == true) bangun?.release()
            bangun?.acquire(4 * 60 * 60 * 1000L)
        } catch (e: Exception) {
        }
    }

    private fun lepasBangun() {
        try {
            if (bangun?.isHeld == true) bangun?.release()
        } catch (e: Exception) {
        }
    }

    // ---------- notifikasi dan sesi media ----------

    private fun teksPosisi(): String {
        val n = sumber().size
        if (n == 0) return ""
        return t("baca.posisi", posisi + 1, n, Logika.persen(posisi, n))
    }

    private fun judul(): String = if (uji != null) t("uji.judul") else buku?.judul ?: "JONI Pembaca Ebook"

    private fun perbarui() {
        try {
            sesi.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                            PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or PlaybackState.ACTION_STOP
                    )
                    .setState(if (bicara) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                    .build()
            )
            sesi.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, judul())
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, teksPosisi())
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, "JONI Pembaca Ebook")
                    .build()
            )
            getSystemService(NotificationManager::class.java).notify(NOMOR, notif())
        } catch (e: Exception) {
        }
        padaUbah?.invoke()
    }

    private fun aksi(ikon: Int, judul: String, perintah: String, kode: Int): Notification.Action {
        val i = Intent(this, LayananBaca::class.java).setAction(perintah)
        val pi = PendingIntent.getForegroundService(this, kode, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(Icon.createWithResource(this, ikon), judul, pi).build()
    }

    private fun notif(): Notification {
        val buka = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).putExtra("ke_baca", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val tidur = infoTidur()
        val isi = (if (bicara && infoSuara != "") "$infoSuara. " else if (bicara) t("notif.sedang") + " " else t("notif.dijeda") + " ") + teksPosisi() + (if (tidur != "") ". $tidur" else "")
        return Notification.Builder(this, KANAL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(judul())
            .setContentText(isi)
            .setContentIntent(buka)
            .setDeleteIntent(PendingIntent.getForegroundService(this, 9, Intent(this, LayananBaca::class.java).setAction(BERHENTI), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(bicara)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(aksi(R.drawable.ic_mundur, t("notif.sebelum"), MUNDUR, 1))
            .addAction(if (bicara) aksi(R.drawable.ic_jeda, t("umum.jeda"), JEDA, 2) else aksi(R.drawable.ic_main, t("notif.lanjut"), LANJUT, 3))
            .addAction(aksi(R.drawable.ic_maju, t("notif.berikut"), MAJU, 4))
            .addAction(aksi(R.drawable.ic_henti, t("notif.berhenti"), BERHENTI, 5))
            .setStyle(Notification.MediaStyle().setMediaSession(sesi.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }
}
