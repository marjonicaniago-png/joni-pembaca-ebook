package com.bangjoni.pembacaebook

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import java.io.File

// Satu isi folder: bisa berkas biasa (izin semua berkas) atau dokumen dari pemilih bawaan HP.
abstract class Simpul {
    abstract val nama: String
    abstract val folder: Boolean
    abstract val ukuran: Long
    abstract val uri: Uri
    abstract fun anak(c: Context): List<Simpul>
    val jenis: String get() = Logika.jenis(nama)
    val buku: Boolean get() = !folder && (jenis in Logika.JENIS_BUKU || jenis == "zip")
}

class SimpulBerkas(val f: File) : Simpul() {
    override val nama: String get() = f.name
    override val folder: Boolean get() = f.isDirectory
    override val ukuran: Long get() = f.length()
    override val uri: Uri get() = Uri.fromFile(f)
    override fun anak(c: Context): List<Simpul> = (f.listFiles() ?: emptyArray()).map { SimpulBerkas(it) }
}

class SimpulDok(val pohon: Uri, val id: String, override val nama: String, override val folder: Boolean, override val ukuran: Long) : Simpul() {
    override val uri: Uri get() = DocumentsContract.buildDocumentUriUsingTree(pohon, id)
    override fun anak(c: Context): List<Simpul> {
        val h = ArrayList<Simpul>()
        val u = DocumentsContract.buildChildDocumentsUriUsingTree(pohon, id)
        c.contentResolver.query(
            u, arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE
            ), null, null, null
        )?.use { k ->
            while (k.moveToNext()) {
                val n = k.getString(1) ?: continue
                h.add(SimpulDok(pohon, k.getString(0), n, k.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR, if (k.isNull(3)) 0 else k.getLong(3)))
            }
        }
        return h
    }

    companion object {
        fun akar(pohon: Uri): SimpulDok {
            val id = DocumentsContract.getTreeDocumentId(pohon)
            val s = id.substringAfter(':', id).trimEnd('/')
            return SimpulDok(pohon, id, if (s == "") t("simpan.internal") else s.substringAfterLast('/'), true, 0)
        }
    }
}

// Memori internal, kartu memori, dan flashdisk.
// akar = folder yang bisa dibuka langsung; null bila HP hanya mengizinkan lewat jendela izin bawaan (sering terjadi pada flashdisk).
class Penyimpanan(val nama: String, val jenis: Int, val akar: File?, val volume: StorageVolume?, val kunci: String) {
    companion object {
        const val HP = 0
        const val KARTU = 1
        const val USB = 2

        fun bisaDibaca(f: File?): Boolean = try {
            f != null && f.isDirectory && f.canRead() && f.listFiles() != null
        } catch (e: Exception) {
            false
        }

        fun daftar(c: Context): List<Penyimpanan> {
            val h = ArrayList<Penyimpanan>()
            val sm = c.getSystemService(StorageManager::class.java)
            try {
                for (v in sm.storageVolumes) {
                    val st = v.state
                    if (st != Environment.MEDIA_MOUNTED && st != Environment.MEDIA_MOUNTED_READ_ONLY) continue
                    val dir: File? = try {
                        if (Build.VERSION.SDK_INT >= 30) v.directory
                        else (v.javaClass.getMethod("getPath").invoke(v) as? String)?.let { File(it) }
                    } catch (e: Exception) {
                        null
                    }
                    val ket = try {
                        v.getDescription(c) ?: ""
                    } catch (e: Exception) {
                        ""
                    }
                    val jenis = when {
                        v.isPrimary -> HP
                        ket.contains("usb", true) || (dir?.path ?: "").contains("usb", true) -> USB
                        else -> KARTU
                    }
                    val nama = when (jenis) {
                        HP -> t("simpan.internal")
                        USB -> t("simpan.usb") + (if (ket != "") ", $ket" else "")
                        else -> t("simpan.kartu") + (if (ket != "") ", $ket" else "")
                    }
                    val kunci = v.uuid ?: dir?.path ?: nama
                    if (h.none { it.kunci == kunci }) h.add(Penyimpanan(nama, jenis, if (bisaDibaca(dir)) dir else null, v, kunci))
                }
            } catch (e: Exception) {
            }
            if (h.none { it.jenis == HP }) h.add(0, Penyimpanan(t("simpan.internal"), HP, Environment.getExternalStorageDirectory(), null, "primary"))
            return h.sortedBy { it.jenis }
        }

        // Nama tampilan untuk sebuah folder: folder utama penyimpanan memakai nama penyimpanannya.
        fun judul(c: Context, f: File): String = daftar(c).firstOrNull { it.akar == f }?.nama ?: f.name

        fun akarDari(c: Context, f: File): File? = daftar(c).mapNotNull { it.akar }.filter { f.path == it.path || f.path.startsWith(it.path + "/") }.maxByOrNull { it.path.length }

        fun izinSemua(c: Context): Boolean = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else c.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

        // Folder yang tidak perlu ditampilkan.
        fun disembunyikan(s: Simpul): Boolean {
            val n = s.nama
            if (n.startsWith(".")) return true
            if (s.folder && (n == "LOST.DIR" || n == "Android" || n == "System Volume Information" || n == "\$RECYCLE.BIN")) return true
            return false
        }
    }
}
