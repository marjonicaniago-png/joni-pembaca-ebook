"""Membuat pengenal Rupiah bawaan dari gambar resmi Bank Indonesia.

Dijalankan oleh GitHub saat merakit APK. Hasil yang dimasukkan ke aplikasi hanya:
- rupiah_sidik.bin : sidik gambar (angka ciri) dari banyak variasi gambar uang, bukan gambarnya;
- rupiah.json      : profil warna setiap gambar uang dan keterangan.
Juga membuat laporan uji (ketepatan pada variasi yang tidak dipakai untuk belajar).

Pemakaian:
  python3 buat_rupiah.py model <folder_model> <folder_kerja>
  python3 buat_rupiah.py uji <folder_gambar_uji> <folder_kerja>
"""
import io, json, math, os, random, re, struct, sys, urllib.request

from PIL import Image, ImageDraw, ImageEnhance, ImageFilter

BI = "https://www.bi.go.id"
K16 = BI + "/id/rupiah/gambar-uang/PublishingImages/Lists/Uang%20Kertas/UangKertas2016TerbarudanUV/"
NOMINAL = [100000, 50000, 20000, 10000, 5000, 2000, 1000]
# Halaman rincian uang lama yang masih berlaku (nomor halaman di situs BI -> nominal).
LAMA = {37: 100000, 36: 100000, 146: 100000, 31: 50000, 35: 50000, 144: 20000, 147: 20000,
        30: 10000, 33: 10000, 148: 5000, 32: 2000, 149: 1000}


def ambil(url):
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 (JONI Pembaca Ebook build)"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read()


def daftar_gambar(log):
    """(nominal, nama, url) gambar uang: emisi 2022 dan 2016 depan-belakang, ditambah emisi lama dari halaman rinciannya."""
    hasil = []
    for n in NOMINAL:
        for sisi in ("depan", "belakang"):
            hasil.append((n, f"TE2022-{n}-{sisi}", f"{BI}/Gambar%20Uang/TE2022/TE-2022-{n}-{sisi}.JPG"))
            hasil.append((n, f"TE2016-{n}-{sisi}", f"{K16}{n}-TE2016-{sisi}.jpg"))
    for i, n in LAMA.items():
        try:
            html = ambil(f"{BI}/id/rupiah/gambar-uang/Detail-Uang.aspx?Bahan=Kertas&ID={i}").decode("utf-8", "ignore")
            urls = set(re.findall(r'(?:src|href)="([^"]+\.(?:jpg|JPG|jpeg|png|PNG))"', html))
            ke = 0
            for u in sorted(urls):
                if "UV" in u or "uv." in u.lower() or "/images/" in u or "Style%20Library" in u or "Menu%20Image" in u:
                    continue
                if "Gambar%20Uang" not in u and "Uang%20Kertas" not in u and "Gambar Uang" not in u and "Uang Kertas" not in u:
                    continue
                u = u if u.startswith("http") else BI + (u if u.startswith("/") else "/" + u)
                hasil.append((n, f"lama{i}-{ke}", u.replace(" ", "%20")))
                ke += 1
        except Exception as e:
            log.append(f"halaman lama {i} gagal: {e}")
    return hasil


def potong_uang(img):
    """Membuang tepi putih/transparan di sekitar gambar uang."""
    img = img.convert("RGBA")
    px = img.load()
    w, h = img.size
    minx, miny, maxx, maxy = w, h, 0, 0
    for y in range(0, h, 2):
        for x in range(0, w, 2):
            r, g, b, a = px[x, y]
            if a > 40 and not (r > 235 and g > 235 and b > 235):
                minx, miny, maxx, maxy = min(minx, x), min(miny, y), max(maxx, x), max(maxy, y)
    if maxx <= minx or maxy <= miny:
        return img
    return img.crop((minx, miny, maxx + 1, maxy + 1))


# ---------- Warna: sama persis dengan Sekitar2.namaWarna di aplikasi ----------
def nama_warna(r, g, b):
    maks, mn = max(r, g, b), min(r, g, b)
    v = maks / 255.0
    s = 0.0 if maks == 0 else (maks - mn) / maks
    if v < 0.16:
        return "hitam"
    if s < 0.14 or (s < 0.22 and v < 0.35):
        return "putih" if v > 0.86 else "abu_muda" if v > 0.62 else "abu" if v > 0.36 else "abu_tua"
    d = float(maks - mn)
    if maks == r:
        h = 60 * math.fmod((g - b) / d, 6)
    elif maks == g:
        h = 60 * ((b - r) / d + 2)
    else:
        h = 60 * ((r - g) / d + 4)
    if h < 0:
        h += 360
    if h < 14 or h >= 345:
        if v < 0.45:
            return "merah_tua" if s > 0.5 else "cokelat_tua"
        if s < 0.45 and v > 0.7:
            return "merah_muda"
        return "merah"
    if h < 45:
        if s < 0.4 and v > 0.72:
            return "krem"
        if v < 0.4:
            return "cokelat_tua"
        if v < 0.68:
            return "cokelat"
        if h < 30:
            return "oranye"
        return "cokelat_muda" if s < 0.6 else "oranye"
    if h < 70:
        if v < 0.5:
            return "cokelat"
        if s < 0.4 and v > 0.75:
            return "krem"
        return "kuning_muda" if s < 0.55 else "kuning"
    if h < 160:
        if v < 0.4:
            return "hijau_tua"
        if s < 0.4 and v > 0.7:
            return "hijau_muda"
        return "hijau"
    if h < 200:
        return "tosca"
    if h < 255:
        if v < 0.4:
            return "biru_tua"
        if s < 0.45 and v > 0.7:
            return "biru_muda"
        return "biru"
    if h < 290:
        return "ungu_muda" if (s < 0.45 and v > 0.7) else "ungu"
    return "merah_muda" if (v > 0.6 and s < 0.7) else ("ungu" if v < 0.45 else "merah_muda")


NETRAL = {"putih", "abu_muda", "abu", "abu_tua", "hitam"}


def profil_warna(img):
    kecil = img.convert("RGB").resize((48, 24))
    hit = {}
    for (r, g, b) in kecil.getdata():
        k = nama_warna(r, g, b)
        if k in NETRAL:
            continue
        hit[k] = hit.get(k, 0) + 1
    t = sum(hit.values()) or 1
    return {k: round(v / t, 4) for k, v in hit.items()}


# ---------- Variasi gambar seperti foto kamera ----------
def adegan(uang, rnd, tutup=0):
    """Uang diletakkan di bidang 480x640 (bingkai kamera tegak), diputar, diperkecil, kadang sebagian tertutup jari."""
    latar = tuple(rnd.randint(40, 230) for _ in range(3))
    kanvas = Image.new("RGB", (480, 640), latar)
    # Tekstur latar (meja, kain).
    dr = ImageDraw.Draw(kanvas)
    for _ in range(rnd.randint(0, 30)):
        x, y = rnd.randint(0, 480), rnd.randint(0, 640)
        c = tuple(max(0, min(255, latar[i] + rnd.randint(-40, 40))) for i in range(3))
        dr.ellipse((x, y, x + rnd.randint(10, 80), y + rnd.randint(10, 80)), fill=c)
    u = uang.convert("RGBA")
    # Uang dipegang tegak (diputar 90 derajat) atau mendatar.
    if rnd.random() < 0.5:
        u = u.rotate(90, expand=True)
    lebar_target = rnd.uniform(0.55, 0.98) * (480 if u.width < u.height else 480 * 1.15)
    sk = lebar_target / u.width
    u = u.resize((max(10, int(u.width * sk)), max(10, int(u.height * sk))))
    u = u.rotate(rnd.uniform(-18, 18), expand=True, resample=Image.BICUBIC)
    # Bagian uang yang terlihat saja (sebagian keluar bingkai atau terlipat).
    if rnd.random() < 0.25:
        w, h = u.size
        u = u.crop((int(w * rnd.uniform(0, 0.25)), 0, int(w * rnd.uniform(0.75, 1)), h))
    x = int((480 - u.width) / 2 + rnd.uniform(-60, 60))
    y = int((640 - u.height) / 2 + rnd.uniform(-60, 60))
    kanvas.paste(u, (x, y), u)
    # Jari menutupi sebagian.
    dr = ImageDraw.Draw(kanvas)
    for _ in range(tutup):
        kulit = rnd.choice([(224, 172, 140), (198, 134, 100), (141, 85, 60), (240, 200, 170)])
        cx, cy = rnd.randint(x, x + u.width), rnd.randint(y, y + u.height)
        rw, rh = rnd.randint(40, 90), rnd.randint(60, 140)
        dr.ellipse((cx - rw // 2, cy - rh // 2, cx + rw // 2, cy + rh // 2), fill=kulit)
    # Cahaya dan ketajaman berbeda-beda.
    kanvas = ImageEnhance.Brightness(kanvas).enhance(rnd.uniform(0.6, 1.3))
    kanvas = ImageEnhance.Contrast(kanvas).enhance(rnd.uniform(0.7, 1.2))
    kanvas = ImageEnhance.Color(kanvas).enhance(rnd.uniform(0.75, 1.25))
    if rnd.random() < 0.4:
        kanvas = kanvas.filter(ImageFilter.GaussianBlur(rnd.uniform(0.5, 1.8)))
    return kanvas


def tengah70(img):
    w, h = img.size
    cw, ch = int(w * 0.7), int(h * 0.7)
    return img.crop(((w - cw) // 2, (h - ch) // 2, (w - cw) // 2 + cw, (h - ch) // 2 + ch))


def kos(a, b):
    return sum(x * y for x, y in zip(a, b))


def kumpulkan(kerja, log):
    os.makedirs(kerja, exist_ok=True)
    gambar = []
    for n, nama, url in daftar_gambar(log):
        try:
            data = ambil(url)
            img = potong_uang(Image.open(io.BytesIO(data)))
            if img.width < 200 or img.height < 80:
                log.append(f"{nama}: gambar terlalu kecil, dilewati")
                continue
            if img.height > img.width:
                img = img.rotate(90, expand=True)
            gambar.append((n, nama, img))
            log.append(f"{nama}: {img.width}x{img.height} dari {url}")
        except Exception as e:
            log.append(f"{nama}: gagal diunduh ({e})")
    return gambar


def model(folder_model, kerja):
    import mediapipe as mp
    from mediapipe.tasks import python as mpt
    from mediapipe.tasks.python import vision
    log = []
    gambar = kumpulkan(kerja, log)
    opsi = vision.ImageEmbedderOptions(
        base_options=mpt.BaseOptions(model_asset_path=os.path.join(folder_model, "mobilenet_v3_small.tflite")),
        l2_normalize=True, quantize=False)
    pen = vision.ImageEmbedder.create_from_options(opsi)

    def sidik(img):
        arr = __import__("numpy").asarray(tengah70(img).convert("RGB"))
        r = pen.embed(mp.Image(image_format=mp.ImageFormat.SRGB, data=arr))
        return list(r.embeddings[0].embedding)

    rnd = random.Random(2026)
    latih, profil = [], []
    for n, nama, img in gambar:
        profil.append({"n": n, "nama": nama, "w": profil_warna(img)})
        for i in range(24):
            latih.append((n, sidik(adegan(img, rnd, tutup=1 if i % 3 == 0 else 0))))
    # Uji: variasi lain (benih berbeda), termasuk yang tertutup jari lebih banyak.
    rnd2 = random.Random(777)
    hitung = {"benar": 0, "belum_yakin": 0, "salah": 0}
    salah_contoh = []
    per = {}
    for n, nama, img in gambar:
        for i in range(6):
            q = sidik(adegan(img, rnd2, tutup=i % 3))
            skor = {}
            for (m, v) in latih:
                s = kos(q, v)
                skor.setdefault(m, []).append(s)
            nilai = {m: (sorted(l, reverse=True)[0] + sorted(l, reverse=True)[1]) / 2 for m, l in skor.items()}
            urut = sorted(nilai.items(), key=lambda x: -x[1])
            terbaik, s1 = urut[0]
            s2 = urut[1][1] if len(urut) > 1 else 0
            if s1 >= 0.70 and s1 - s2 >= 0.03:
                if terbaik == n:
                    hitung["benar"] += 1
                else:
                    hitung["salah"] += 1
                    salah_contoh.append(f"{nama} -> {terbaik} ({s1:.2f} vs {s2:.2f})")
            else:
                hitung["belum_yakin"] += 1
            per.setdefault(n, []).append(round(s1, 2))
    # Simpan sidik: jumlah, dimensi, lalu tiap sidik: nominal (int32) + angka int8.
    dim = len(latih[0][1]) if latih else 0
    with open(os.path.join(folder_model, "rupiah_sidik.bin"), "wb") as f:
        f.write(struct.pack(">ii", len(latih), dim))
        for n, v in latih:
            f.write(struct.pack(">i", n))
            f.write(bytes((max(-127, min(127, int(round(x * 127)))) & 0xFF) for x in v))
    with open(os.path.join(folder_model, "rupiah.json"), "w") as f:
        json.dump({"sumber": "Gambar resmi Bank Indonesia (bi.go.id)", "jumlah_gambar": len(gambar),
                   "jumlah_sidik": len(latih), "profil_warna": profil}, f, ensure_ascii=False)
    lap = [f"Gambar resmi terkumpul: {len(gambar)}", f"Sidik dibuat: {len(latih)}",
           f"Uji sidik saja (tanpa angka dan warna): {hitung}"] + ["Salah: " + s for s in salah_contoh[:30]] + \
          [f"Skor terbaik per nominal {k}: {v}" for k, v in per.items()] + ["", "Catatan unduhan:"] + log
    with open(os.path.join(kerja, "laporan_rupiah.txt"), "w") as f:
        f.write("\n".join(lap))
    print("\n".join(lap[:40]))


def uji(folder, kerja):
    """Gambar uji untuk emulator: uang bersih, uang tertutup jari, dan sisi belakang."""
    log = []
    gambar = kumpulkan(kerja, log)
    os.makedirs(folder, exist_ok=True)
    rnd = random.Random(4242)
    pilih = {}
    for n, nama, img in gambar:
        if nama.startswith("TE2022") or nama.startswith("TE2016"):
            pilih.setdefault(nama, (n, img))
    dibuat = []
    for nama, (n, img) in sorted(pilih.items()):
        if nama in ("TE2022-100000-depan", "TE2016-50000-belakang", "TE2022-2000-depan", "TE2016-20000-depan"):
            adegan(img, rnd, tutup=0).save(os.path.join(folder, f"uang_{n}_{nama}_bersih.png"))
            dibuat.append(nama + " bersih")
        if nama in ("TE2022-100000-depan", "TE2022-10000-depan", "TE2016-100000-depan"):
            for i in range(2):
                adegan(img, rnd, tutup=2).save(os.path.join(folder, f"uang_{n}_{nama}_tertutup{i}.png"))
            dibuat.append(nama + " tertutup")
    print("Gambar uji uang:", dibuat)
    print("\n".join(log))


if __name__ == "__main__":
    if sys.argv[1] == "model":
        model(sys.argv[2], sys.argv[3])
    else:
        uji(sys.argv[2], sys.argv[3])
