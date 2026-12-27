package com.bangjoni.pembacaebook

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import java.util.concurrent.TimeUnit

// Pengenal sekitar 400 jenis benda dengan letaknya, tanpa internet:
// 1. Pendeteksi benda Google menemukan kotak benda-benda yang menonjol (sampai 5).
// 2. Isi setiap kotak dikenali oleh pengenal benda Google (sekitar 400 nama).
// 3. Bila belum ketemu, gambar diperiksa per kotak 3x3 (benda kecil atau tidak menonjol).
object Pengenal400 {
    // Benda yang bisa dicari (nama asli dari pengenal Google). Yang sama dengan 80 benda memakai pengenal 80 benda (lebih tepat).
    val DAFTAR = listOf(
        "Toy", "Doll", "Stuffed toy", "Plush", "Lego", "Balloon", "Statue", "Cushion", "Pillow", "Curtain", "Lampshade", "Shelf", "Drawer",
        "Cabinetry", "Desk", "Countertop", "Bunk bed", "Armrest", "Tablecloth", "Placemat", "Doily", "Centrepiece", "Flowerpot", "Flower", "Plant",
        "Computer", "Piano", "Musical instrument", "Subwoofer", "Whiteboard", "Blackboard", "Poster", "Flag", "Newspaper", "Paper", "Menu",
        "Receipt", "Passport", "Money", "Cookware and bakeware", "Tableware", "Cutlery", "Saucer", "Porcelain", "Juice", "Coffee", "Cola",
        "Bread", "Cookie", "Pie", "Fruit", "Vegetable", "Food", "Sushi", "Bento", "Cheeseburger", "Sunglasses", "Glasses", "Goggles", "Hat",
        "Cap", "Beanie", "Helmet", "Scarf", "Jacket", "Blazer", "Outerwear", "Jersey", "Dress", "Gown", "Shorts", "Jeans", "Leggings", "Tights",
        "Shoe", "Sneakers", "Bag", "Necklace", "Bracelet", "Bangle", "Ring", "Jewellery", "Chain", "Strap", "Leather", "Lipstick", "Textile",
        "Laundry", "Wool", "Cotton", "Crochet", "Brick", "Tile", "Stairs", "Handrail", "Wheel", "Tire", "Wheelbarrow", "Van", "Vehicle",
        "Helicopter", "Aquarium", "Cage", "Pet", "Insect", "Butterfly", "Duck", "Turtle", "Monkey", "Cattle", "Baby", "Child", "Hand",
        "Wine", "Wreath"
    )

    private val detektor by lazy {
        ObjectDetection.getClient(ObjectDetectorOptions.Builder().setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE).enableMultipleObjects().build())
    }
    private val label by lazy { ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.45f).build()) }

    @Volatile var galat: String? = null

    class Temuan(val cx: Double, val cy: Double, val luas: Double, val skor: Float, val cara: String)

    private fun skorLabel(b: Bitmap, nama: String): Float {
        val r = Tasks.await(label.process(InputImage.fromBitmap(b, 0)), 5, TimeUnit.SECONDS)
        return r.filter { it.text.equals(nama, true) }.maxOfOrNull { it.confidence } ?: 0f
    }

    private fun potong(b: Bitmap, l: Int, a: Int, r: Int, bw: Int): Bitmap? {
        val x1 = l.coerceIn(0, b.width - 1)
        val y1 = a.coerceIn(0, b.height - 1)
        val x2 = r.coerceIn(x1 + 1, b.width)
        val y2 = bw.coerceIn(y1 + 1, b.height)
        if (x2 - x1 < 24 || y2 - y1 < 24) return null
        return Bitmap.createBitmap(b, x1, y1, x2 - x1, y2 - y1)
    }

    // grid: juga memeriksa per kotak 3x3 bila kotak benda tidak ada yang cocok (lebih lambat).
    fun cari(c: Context, b: Bitmap, nama: String, grid: Boolean): Temuan? = try {
        val w = b.width.toDouble()
        val h = b.height.toDouble()
        var terbaik: Temuan? = null
        val kotak = Tasks.await(detektor.process(InputImage.fromBitmap(b, 0)), 5, TimeUnit.SECONDS)
        for (o in kotak) {
            val k = o.boundingBox
            val lw = k.width() * 0.15
            val lh = k.height() * 0.15
            val p = potong(b, (k.left - lw).toInt(), (k.top - lh).toInt(), (k.right + lw).toInt(), (k.bottom + lh).toInt()) ?: continue
            val s = skorLabel(p, nama)
            p.recycle()
            if (s >= 0.55f && (terbaik == null || s > terbaik.skor))
                terbaik = Temuan((k.left + k.right) / 2.0 / w, (k.top + k.bottom) / 2.0 / h, (k.width() * k.height()).toDouble() / (w * h), s, "kotak")
        }
        if (terbaik == null && grid) {
            // Kotak 3x3 yang saling menindih (setengah lebar dan tinggi gambar).
            for (yi in 0..2) for (xi in 0..2) {
                val cx = 0.25 + 0.25 * xi
                val cy = 0.25 + 0.25 * yi
                val p = potong(b, ((cx - 0.25) * w).toInt(), ((cy - 0.25) * h).toInt(), ((cx + 0.25) * w).toInt(), ((cy + 0.25) * h).toInt()) ?: continue
                val s = skorLabel(p, nama)
                p.recycle()
                if (s >= 0.6f && (terbaik == null || s > terbaik.skor)) terbaik = Temuan(cx, cy, 0.08, s, "grid")
            }
        }
        terbaik
    } catch (e: Throwable) {
        galat = "pengenal 400 benda gagal: " + (e.message ?: e.toString())
        null
    }
}
