package com.bangjoni.pembacaebook

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedDispatcher

object W {
    const val LATAR = 0xFF0E1B3D.toInt()
    const val KARTU = 0xFF172850.toInt()
    const val TOMBOL = 0xFF263C74.toInt()
    const val EMAS = 0xFFF5C542.toInt()
    const val TEKS = 0xFFF2F4FA.toInt()
    const val REDUP = 0xFFB9C3DC.toInt()
    const val MERAH = 0xFFB3261E.toInt()
    const val NAVY = 0xFF0A142E.toInt()
    const val KERTAS = 0xFFFBF7EC.toInt()
    const val TINTA = 0xFF1B1B1B.toInt()
}

const val LP = ViewGroup.LayoutParams.MATCH_PARENT
const val WC = ViewGroup.LayoutParams.WRAP_CONTENT

// Satu baris daftar: tampil = yang terlihat, ucap = yang dibacakan pembaca layar, ikon = gambar di depan (tidak dibacakan).
class Baris(val tampil: String, val aksi: (() -> Unit)? = null, val aksiLama: (() -> Unit)? = null, ucap: String? = null, val ikon: Int = 0) {
    val ucap: String = ucap ?: Logika.tanpaIkon(tampil)
}

// Satu pilihan menu dengan ikon.
class Pilihan(val ikon: Int, val teks: String, val aksi: () -> Unit)

open class DasarActivity : Activity() {
    val tumpukan = ArrayList<() -> Unit>()

    // Tombol tambahan di bawah tombol Kembali untuk layar berikutnya saja.
    var tambahKepala: ((LinearLayout) -> Unit)? = null
    val tangan = Handler(Looper.getMainLooper())
    var padaTutup: (() -> Unit)? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { kembali() }
        }
        window.decorView.setBackgroundColor(W.LATAR)
        Teks.muat(this)
    }

    // Ikon gambar di depan tulisan. Gambar seperti ini tidak dibacakan pembaca layar.
    fun pasangIkon(v: TextView, ikon: Int, warna: Int) {
        if (ikon == 0) {
            v.setCompoundDrawablesRelative(null, null, null, null)
            return
        }
        val d = getDrawable(ikon)?.mutate() ?: return
        val uk = dp(24)
        d.setBounds(0, 0, uk, uk)
        d.setTint(warna)
        v.setCompoundDrawablesRelative(d, null, null, null)
        v.compoundDrawablePadding = dp(12)
    }

    fun pindah(layar: () -> Unit) {
        tumpukan.add(layar)
        layar()
    }

    fun ganti(layar: () -> Unit) {
        if (tumpukan.isNotEmpty()) tumpukan.removeAt(tumpukan.size - 1)
        pindah(layar)
    }

    fun keAwal(layar: () -> Unit) {
        tumpukan.clear()
        pindah(layar)
    }

    fun segarkan() {
        tumpukan.lastOrNull()?.invoke()
    }

    fun kembali() {
        if (tumpukan.size > 1) {
            tumpukan.removeAt(tumpukan.size - 1)
            tumpukan[tumpukan.size - 1].invoke()
        } else {
            padaTutup?.invoke()
            moveTaskToBack(true)
        }
    }

    @Deprecated("Untuk Android 12 ke bawah")
    override fun onBackPressed() = kembali()

    fun dp(n: Int): Int = (n * resources.displayMetrics.density).toInt()

    fun bentuk(warna: Int, sudut: Int): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(warna)
        g.cornerRadius = dp(sudut).toFloat()
        return g
    }

    fun jarak(bawah: Int = 10): LinearLayout.LayoutParams {
        val l = LinearLayout.LayoutParams(LP, WC)
        l.bottomMargin = dp(bawah)
        return l
    }

    @Suppress("DEPRECATION")
    fun pasangTepi(v: View) {
        v.setOnApplyWindowInsetsListener { x, s ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = s.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                x.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                x.setPadding(s.systemWindowInsetLeft, s.systemWindowInsetTop, s.systemWindowInsetRight, s.systemWindowInsetBottom)
            }
            s
        }
        v.requestApplyInsets()
    }

    fun sembunyikanPapanKetik() {
        currentFocus?.let { getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0) }
    }

    fun fokuskan(v: View, tunda: Long = 350) {
        tangan.postDelayed({ v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }, tunda)
    }

    // Kerangka setiap layar: judul (dibaca sebagai heading) dan tombol Kembali.
    fun kerangka(judul: String, fokusJudul: Boolean = true): LinearLayout {
        padaTutup?.invoke()
        padaTutup = null
        tangan.removeCallbacksAndMessages(null)
        sembunyikanPapanKetik()
        val luar = LinearLayout(this)
        luar.orientation = LinearLayout.VERTICAL
        luar.setBackgroundColor(W.LATAR)
        luar.layoutDirection = if (Teks.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        val kepala = LinearLayout(this)
        kepala.orientation = LinearLayout.VERTICAL
        kepala.setPadding(dp(16), dp(10), dp(16), dp(4))
        val t = TextView(this)
        t.text = judul
        t.textSize = 22f
        t.setTextColor(W.EMAS)
        t.setTypeface(null, Typeface.BOLD)
        t.isFocusable = true
        if (Build.VERSION.SDK_INT >= 28) t.isAccessibilityHeading = true
        kepala.addView(t, jarak(6))
        if (tumpukan.size > 1) {
            val b = buatTombol(t("umum.kembali"), W.KARTU, W.TEKS, R.drawable.ic_kembali) { kembali() }
            kepala.addView(b, jarak(6))
        }
        tambahKepala?.let { f ->
            tambahKepala = null
            f(kepala)
        }
        luar.addView(kepala)
        if (fokusJudul) fokuskan(t)
        return luar
    }

    fun pasang(luar: View) {
        setContentView(luar)
        pasangTepi(luar)
    }

    fun tampil(judul: String, isi: LinearLayout.() -> Unit) {
        val luar = kerangka(judul)
        val g = ScrollView(this)
        g.isFillViewport = true
        val k = LinearLayout(this)
        k.orientation = LinearLayout.VERTICAL
        k.setPadding(dp(16), dp(6), dp(16), dp(28))
        k.isi()
        g.addView(k)
        luar.addView(g, LinearLayout.LayoutParams(LP, 0, 1f))
        pasang(luar)
    }

    // ---------- daftar panjang yang ramah pembaca layar ----------

    fun barisDaftar(): TextView {
        val x = TextView(this)
        x.setTextColor(W.TEKS)
        x.textSize = 18f
        x.minHeight = dp(56)
        x.setPadding(dp(18), dp(10), dp(18), dp(10))
        x.setLineSpacing(0f, 1.15f)
        return x
    }

    inner class Penyesuai(var isi: List<Baris>) : BaseAdapter() {
        override fun getCount() = isi.size
        override fun getItem(i: Int): Any = isi[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, v: View?, p: ViewGroup?): View {
            val x = (v as? TextView) ?: barisDaftar()
            val b = isi[i]
            x.text = b.tampil
            x.contentDescription = if (b.ucap != b.tampil) b.ucap else null
            pasangIkon(x, b.ikon, W.EMAS)
            return x
        }
    }

    // atas = isi bagian atas yang tidak ikut bergulir (tombol, keterangan).
    fun tampilDaftar(
        judul: String,
        item: List<Baris>,
        kosong: String = t("daftar.kosong"),
        saring: Boolean = false,
        atas: (LinearLayout.() -> Unit)? = null
    ): ListView {
        val luar = kerangka(judul)
        val kepala = LinearLayout(this)
        kepala.orientation = LinearLayout.VERTICAL
        kepala.setPadding(dp(16), 0, dp(16), 0)
        atas?.invoke(kepala)
        val jumlah = TextView(this)
        jumlah.setTextColor(W.REDUP)
        jumlah.textSize = 15f
        jumlah.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        val lv = ListView(this)
        val ad = Penyesuai(item)
        lv.adapter = ad
        fun hitung() {
            jumlah.text = if (ad.isi.isEmpty()) kosong else t("daftar.jumlah", ad.isi.size)
        }
        if (saring && item.size > 5) {
            val cari = EditText(this)
            gayaIsian(cari)
            cari.hint = t("daftar.saring_petunjuk")
            cari.contentDescription = t("daftar.saring")
            cari.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            kepala.addView(cari, jarak(4))
            var tugas: Runnable? = null
            saatDiketik(cari) { q ->
                tugas?.let { tangan.removeCallbacks(it) }
                val r = Runnable {
                    val k = q.trim()
                    ad.isi = if (k == "") item else item.filter { it.ucap.contains(k, true) }
                    ad.notifyDataSetChanged()
                    hitung()
                }
                tugas = r
                tangan.postDelayed(r, 300)
            }
        }
        kepala.addView(jumlah, jarak(4))
        hitung()
        luar.addView(kepala)
        lv.setOnItemClickListener { _, _, i, _ -> ad.isi.getOrNull(i)?.aksi?.invoke() }
        lv.setOnItemLongClickListener { _, _, i, _ ->
            val b = ad.isi.getOrNull(i)
            (b?.aksiLama ?: b?.aksi)?.invoke()
            true
        }
        luar.addView(lv, LinearLayout.LayoutParams(LP, 0, 1f))
        pasang(luar)
        return lv
    }

    // ---------- bagian-bagian layar ----------

    fun buatTombol(t: String, latar: Int, warna: Int, ikon: Int = 0, aksi: () -> Unit): Button {
        val b = Button(this)
        b.isAllCaps = false
        b.textSize = 18f
        b.setTextColor(warna)
        b.setTypeface(null, Typeface.BOLD)
        b.stateListAnimator = null
        b.background = RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), bentuk(latar, 16), null)
        b.minHeight = dp(56)
        b.setPadding(dp(12), dp(10), dp(12), dp(10))
        beriTeks(b, t)
        if (ikon != 0) {
            pasangIkon(b, ikon, warna)
            b.gravity = android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.START
            b.setPadding(dp(16), dp(10), dp(12), dp(10))
        }
        b.setOnClickListener { aksi() }
        return b
    }

    // Teks tampil boleh berikon, tetapi pembaca layar hanya membacakan kata-katanya.
    fun beriTeks(v: TextView, t: String) {
        v.text = t
        val u = Logika.tanpaIkon(t)
        v.contentDescription = if (u != t) u else null
    }

    fun LinearLayout.tombol(t: String, ikon: Int = 0, aksi: () -> Unit): Button {
        val b = buatTombol(t, W.TOMBOL, W.TEKS, ikon, aksi)
        addView(b, jarak())
        return b
    }

    fun LinearLayout.tombolUtama(t: String, ikon: Int = 0, aksi: () -> Unit): Button {
        val b = buatTombol(t, W.EMAS, W.NAVY, ikon, aksi)
        addView(b, jarak())
        return b
    }

    fun LinearLayout.tombolBahaya(t: String, ikon: Int = 0, aksi: () -> Unit): Button {
        val b = buatTombol(t, W.MERAH, Color.WHITE, ikon, aksi)
        addView(b, jarak())
        return b
    }

    fun LinearLayout.teks(t: String, warna: Int = W.TEKS, ukuran: Float = 17f): TextView {
        val v = TextView(this@DasarActivity)
        v.textSize = ukuran
        v.setTextColor(warna)
        v.setLineSpacing(0f, 1.15f)
        beriTeks(v, t)
        addView(v, jarak())
        return v
    }

    fun LinearLayout.bagian(t: String): TextView {
        val v = teks(t, W.EMAS, 19f)
        v.setTypeface(null, Typeface.BOLD)
        v.setPadding(0, dp(12), 0, 0)
        if (Build.VERSION.SDK_INT >= 28) v.isAccessibilityHeading = true
        return v
    }

    // Kartu dibaca sebagai satu kesatuan supaya tidak perlu mengusap berkali-kali.
    fun LinearLayout.kartu(judul: String, isi: String, ikon: Int = 0, aksi: (() -> Unit)? = null): TextView {
        val v = TextView(this@DasarActivity)
        beriTeks(v, if (isi == "") judul else judul + "\n" + isi)
        v.textSize = 17f
        v.setTextColor(W.TEKS)
        v.setLineSpacing(0f, 1.2f)
        v.setPadding(dp(16), dp(14), dp(16), dp(14))
        pasangIkon(v, ikon, W.EMAS)
        val dasar = bentuk(W.KARTU, 16)
        if (aksi != null) {
            v.background = RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), dasar, null)
            v.setOnClickListener { aksi() }
            v.setAccessibilityDelegate(object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.widget.Button"
                }
            })
        } else {
            v.background = dasar
        }
        addView(v, jarak())
        return v
    }

    fun gayaIsian(e: EditText) {
        e.textSize = 18f
        e.setTextColor(W.TEKS)
        e.setHintTextColor(W.REDUP)
        e.background = bentuk(W.KARTU, 14)
        e.setPadding(dp(14), dp(12), dp(14), dp(12))
        e.minHeight = dp(56)
    }

    fun saatDiketik(e: EditText, f: (String) -> Unit) {
        e.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = f(s.toString())
        })
    }

    fun LinearLayout.isian(label: String, awal: String, banyak: Boolean = false): EditText {
        val l = teks(label, W.REDUP, 16f)
        val e = EditText(this@DasarActivity)
        e.id = View.generateViewId()
        l.labelFor = e.id
        gayaIsian(e)
        e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            (if (banyak) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        if (banyak) {
            e.minLines = 6
            e.gravity = android.view.Gravity.TOP or android.view.Gravity.START
        }
        e.setText(awal)
        addView(e, jarak())
        return e
    }

    fun LinearLayout.centang(t: String, awal: Boolean, ubah: (Boolean) -> Unit): CheckBox {
        val c = CheckBox(this@DasarActivity)
        c.text = t
        c.textSize = 17f
        c.setTextColor(W.TEKS)
        c.buttonTintList = ColorStateList.valueOf(W.EMAS)
        c.minHeight = dp(52)
        c.isChecked = awal
        c.setOnCheckedChangeListener { _, b -> ubah(b) }
        addView(c, jarak(6))
        return c
    }

    // ---------- dialog dan pengumuman ----------

    fun umumkan(t: String) {
        android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_LONG).show()
    }

    fun pesan(judul: String, isi: String, lalu: (() -> Unit)? = null) {
        AlertDialog.Builder(this).setTitle(judul).setMessage(isi)
            .setPositiveButton(t("umum.tutup")) { _, _ -> lalu?.invoke() }.show()
    }

    fun tanya(judul: String, isi: String, ya: String, aksi: () -> Unit) {
        AlertDialog.Builder(this).setTitle(judul).setMessage(isi)
            .setPositiveButton(ya) { _, _ -> aksi() }.setNegativeButton(t("umum.batal"), null).show()
    }

    fun pilih(judul: String, item: List<String>, aksi: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(judul)
            .setItems(item.map { Logika.tanpaIkon(it) }.toTypedArray()) { _, i -> aksi(i) }
            .setNegativeButton(t("umum.batal"), null).show()
    }

    // Menu dengan ikon gambar; pembaca layar hanya membacakan tulisannya.
    fun menu(judul: String, isi: List<Pilihan>) {
        val ad = object : ArrayAdapter<Pilihan>(this, android.R.layout.select_dialog_item, isi) {
            override fun getView(i: Int, v: View?, p: ViewGroup): View {
                val x = super.getView(i, v, p) as TextView
                x.text = isi[i].teks
                x.minHeight = dp(56)
                pasangIkon(x, isi[i].ikon, x.currentTextColor)
                return x
            }
        }
        AlertDialog.Builder(this).setTitle(judul)
            .setAdapter(ad) { _, i -> isi[i].aksi() }
            .setNegativeButton(t("umum.batal"), null).show()
    }

    fun masukan(judul: String, keterangan: String, awal: String, angka: Boolean = false, ok: (String) -> Unit) {
        val e = EditText(this)
        e.setText(awal)
        e.setSelection(e.text.length)
        e.hint = keterangan
        e.contentDescription = keterangan
        e.inputType = if (angka) InputType.TYPE_CLASS_TEXT else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        val wadah = LinearLayout(this)
        wadah.setPadding(dp(20), dp(8), dp(20), 0)
        wadah.addView(e, LinearLayout.LayoutParams(LP, WC))
        AlertDialog.Builder(this).setTitle(judul).setMessage(keterangan).setView(wadah)
            .setPositiveButton(t("umum.ok")) { _, _ -> ok(e.text.toString()) }
            .setNegativeButton(t("umum.batal"), null).show()
    }

    fun tunggu(teks: String): AlertDialog = AlertDialog.Builder(this).setMessage(teks).setCancelable(false).show()
}
