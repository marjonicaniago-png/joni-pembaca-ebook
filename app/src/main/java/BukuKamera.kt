package com.bangjoni.pembacaebook

import android.content.Context
import java.io.File

// Buku hasil kamera (Bacakan dan Simpan). Setiap buku punya folder sendiri berisi judul, satu berkas per halaman,
// dan satu berkas TXT gabungan yang dibuka di layar baca seperti buku biasa.
object BukuKamera {
    class Info(val id: String, val judul: String, val halaman: Int, val berkas: File)

    fun akar(c: Context): File = File(c.filesDir, "kamera").apply { mkdirs() }

    private fun namaAman(s: String): String = s.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), " ").trim().take(60).ifEmpty { "Buku Kamera" }

    private fun halamanDi(dir: File): List<File> =
        (dir.listFiles { f -> f.name.startsWith("hal_") && f.name.endsWith(".txt") } ?: emptyArray()).sortedBy { it.name }

    fun info(c: Context, id: String): Info? {
        val dir = File(akar(c), id)
        if (!dir.isDirectory) return null
        val judul = File(dir, "judul.txt").takeIf { it.exists() }?.readText()?.trim() ?: id
        return Info(id, judul, halamanDi(dir).size, File(dir, namaAman(judul) + ".txt"))
    }

    fun baru(c: Context, judul: String): Info {
        val id = "k" + System.currentTimeMillis()
        val dir = File(akar(c), id)
        dir.mkdirs()
        File(dir, "judul.txt").writeText(judul.trim())
        bangun(c, id)
        return info(c, id)!!
    }

    fun daftar(c: Context): List<Info> =
        (akar(c).listFiles { f -> f.isDirectory } ?: emptyArray()).sortedByDescending { it.lastModified() }.mapNotNull { info(c, it.name) }

    // Menambah halaman (atau mengganti halaman terakhir). Hasilnya nomor halaman.
    fun tambah(c: Context, id: String, baris: List<String>, gantiTerakhir: Boolean): Int {
        val dir = File(akar(c), id)
        dir.mkdirs()
        val ada = halamanDi(dir)
        val no = if (gantiTerakhir && ada.isNotEmpty()) ada.size else ada.size + 1
        File(dir, "hal_%04d.txt".format(no)).writeText(baris.joinToString("\n"))
        bangun(c, id)
        dir.setLastModified(System.currentTimeMillis())
        return no
    }

    // Menyusun berkas TXT gabungan. Setiap halaman diawali judul "Halaman N" supaya mudah dilompati lewat daftar isi.
    fun bangun(c: Context, id: String): File {
        val dir = File(akar(c), id)
        val judul = File(dir, "judul.txt").takeIf { it.exists() }?.readText()?.trim() ?: id
        val sb = StringBuilder()
        for ((i, f) in halamanDi(dir).withIndex()) {
            sb.append(t("kamera.halaman_n", i + 1)).append('\n')
            sb.append(f.readText().trim()).append("\n\n")
        }
        if (sb.isEmpty()) sb.append(judul).append('\n')
        val berkas = File(dir, namaAman(judul) + ".txt")
        dir.listFiles { f -> f.name.endsWith(".txt") && !f.name.startsWith("hal_") && f.name != "judul.txt" && f.name != berkas.name }?.forEach { it.delete() }
        berkas.writeText(sb.toString())
        return berkas
    }

    // Id buku kamera dari alamat berkas yang sedang dibaca, atau null bila bukan buku kamera.
    fun milik(c: Context, uri: String): String? {
        if (!uri.startsWith("file:")) return null
        val path = android.net.Uri.parse(uri).path ?: return null
        val f = File(path)
        val dir = f.parentFile ?: return null
        return if (dir.parentFile?.canonicalPath == akar(c).canonicalPath) dir.name else null
    }

    fun hapus(c: Context, id: String) {
        File(akar(c), id).deleteRecursively()
    }
}
