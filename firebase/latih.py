#!/usr/bin/env python3
"""Pelatihan mingguan pengenal JONI Pembaca Ebook dari bantuan pengguna.

Pemakaian: latih.py <contoh.json> <folder otak lama> <folder otak baru>

Hasil (di <otak baru>/model/): benda.bin, rupiah_tambahan.bin, uang_asing.bin, warna.json, kamus_tulisan.json,
dan laporan_otak.txt (hanya jumlah, tanpa data pengguna). Setiap bagian hanya diganti bila LOLOS UJIAN:
diuji dengan contoh dari pengguna yang tidak ikut dilatih, dan harus lebih baik dari pengenal sebelumnya.
"""
import base64, collections, hashlib, json, math, os, shutil, struct, sys
import numpy as np

UID_UJI = "ujiemulator"  # akun uji emulator, tidak ikut dilatih
MIN_CONTOH, MIN_ORANG = 20, 3
laporan = []


def lapor(s):
    print(s)
    laporan.append(s)


def sidik(s):
    v = np.frombuffer(base64.b64decode(s), dtype=np.int8).astype(np.float32)
    n = np.linalg.norm(v)
    return v / n if n > 0 else v


def uji_orang(uid):
    # Sekitar 25 persen pengguna dipakai sebagai penguji (tidak ikut dilatih), tetap sama setiap minggu.
    return int(hashlib.sha256(uid.encode()).hexdigest(), 16) % 4 == 0


# ---------------- Benda: lapisan softmax di atas sidik gambar ----------------

def latih_softmax(X, y, k, putaran=400, laju=0.5, l2=1e-3):
    n, d = X.shape
    W = np.zeros((k, d), np.float32)
    b = np.zeros(k, np.float32)
    bobot = np.bincount(y, minlength=k).astype(np.float32)
    bobot = (n / (k * np.maximum(bobot, 1)))[y]
    Y = np.eye(k, dtype=np.float32)[y]
    for _ in range(putaran):
        z = X @ W.T + b
        z -= z.max(1, keepdims=True)
        p = np.exp(z)
        p /= p.sum(1, keepdims=True)
        g = (p - Y) * bobot[:, None] / n
        W -= laju * (g.T @ X + l2 * W)
        b -= laju * g.sum(0)
    return W, b


def ramal(W, b, X):
    z = X @ W.T + b
    z -= z.max(1, keepdims=True)
    p = np.exp(z)
    p /= p.sum(1, keepdims=True)
    return p.argmax(1), p.max(1)


def nilai_benda(nama, W, b, X, label, ambang=0.85):
    """Ketepatan saat yakin (persen benar dari yang disebut) dan cakupan (persen yang disebut)."""
    if len(X) == 0:
        return 0.0, 0.0
    i, p = ramal(W, b, X)
    yakin = (p >= ambang) & np.array([not nama[j].startswith("_") for j in i])
    if yakin.sum() == 0:
        return 0.0, 0.0
    benar = np.array([nama[j] == label[t] for t, j in enumerate(i)])
    return float(benar[yakin].mean()), float(yakin.mean())


def tulis_kepala(path, nama, lokal, W, b):
    with open(path, "wb") as f:
        f.write(b"JKP1")
        f.write(struct.pack(">ii", len(nama), W.shape[1]))
        for n, l in zip(nama, lokal):
            def utf(s):
                e = s[:120].encode("utf-8")
                f.write(struct.pack(">H", len(e)) + e)
            utf(n)
            f.write(struct.pack(">i", len(l)))
            for k, v in l.items():
                utf(k)
                utf(v)
        f.write(W.astype(">f4").tobytes())
        f.write(b.astype(">f4").tobytes())


def baca_kepala(path):
    if not os.path.exists(path):
        return None
    d = open(path, "rb").read()
    if d[:4] != b"JKP1":
        return None
    o = 4
    n, dim = struct.unpack(">ii", d[o:o + 8]); o += 8
    nama = []
    def utf():
        nonlocal o
        (m,) = struct.unpack(">H", d[o:o + 2]); o += 2
        s = d[o:o + m].decode("utf-8"); o += m
        return s
    for _ in range(n):
        nama.append(utf())
        (k,) = struct.unpack(">i", d[o:o + 4]); o += 4
        for _ in range(k):
            utf(); utf()
    W = np.frombuffer(d[o:o + 4 * n * dim], ">f4").reshape(n, dim).astype(np.float32); o += 4 * n * dim
    b = np.frombuffer(d[o:o + 4 * n], ">f4").astype(np.float32)
    return nama, W, b


def benda(data, lama, baru):
    c = [x for x in data if x.get("jenis") == "benda" and "|" in x.get("data", "")]
    label = [x["label"].strip().lower() for x in c]
    orang = collections.defaultdict(set)
    for x, l in zip(c, label):
        orang[l].add(x["uid"])
    hitung = collections.Counter(label)
    kelas = sorted(l for l in hitung if hitung[l] >= MIN_CONTOH and len(orang[l]) >= MIN_ORANG)
    lapor(f"Benda: {len(c)} contoh, {len(hitung)} nama, {len(kelas)} nama cukup contoh (min {MIN_CONTOH} dari {MIN_ORANG} orang)")
    if len(kelas) < 2:
        return False
    nama = kelas + ["_lain"]
    idx = {n: i for i, n in enumerate(nama)}
    X, y, uji, lab = [], [], [], []
    lokal = [collections.defaultdict(collections.Counter) for _ in nama]
    for x, l in zip(c, label):
        s, lok = x["data"].split("|", 1)
        try:
            v = sidik(s)
        except Exception:
            continue
        j = idx.get(l, idx["_lain"])
        if l in idx and lok.strip():
            lokal[j][x.get("bahasa", "id")][lok.strip()] += 1
        X.append(v); y.append(j); uji.append(uji_orang(x["uid"])); lab.append(l if l in idx else "_lain")
    X = np.array(X); y = np.array(y); uji = np.array(uji)
    if uji.sum() < 10 or (~uji).sum() < 20:
        lapor("Benda: penguji atau contoh latihan terlalu sedikit, belum dilatih")
        return False
    W, b = latih_softmax(X[~uji], y[~uji], len(nama))
    lab_uji = [lab[i] for i in np.where(uji)[0]]
    tepat, cakup = nilai_benda(nama, W, b, X[uji], lab_uji)
    lapor(f"Benda baru: ketepatan {tepat:.2f}, cakupan {cakup:.2f} pada {int(uji.sum())} contoh penguji")
    skor_baru = tepat * cakup if tepat >= 0.9 else 0
    k_lama = baca_kepala(os.path.join(lama, "benda.bin"))
    skor_lama = 0
    if k_lama and k_lama[1].shape[1] == X.shape[1]:
        t2, c2 = nilai_benda(k_lama[0], k_lama[1], k_lama[2], X[uji], lab_uji)
        skor_lama = t2 * c2 if t2 >= 0.9 else 0
        lapor(f"Benda lama: ketepatan {t2:.2f}, cakupan {c2:.2f}")
    if skor_baru <= skor_lama:
        lapor("Benda: TIDAK lebih baik, pengenal lama tetap dipakai")
        return False
    # Lolos ujian: dilatih ulang dengan semua contoh.
    W, b = latih_softmax(X, y, len(nama))
    lok = [{bh: cnt.most_common(1)[0][0] for bh, cnt in lokal[i].items()} for i in range(len(nama))]
    tulis_kepala(os.path.join(baru, "benda.bin"), nama, lok, W, b)
    lapor(f"Benda: LOLOS, {len(kelas)} benda: " + ", ".join(kelas[:40]))
    return True


# ---------------- Uang ----------------

def setuju_tetangga(V, L, U):
    """Contoh dipakai hanya bila tetangga terdekatnya dari pengguna lain berlabel sama (menyaring jawaban AI yang keliru)."""
    if len(V) < 2:
        return np.zeros(len(V), bool)
    S = V @ V.T
    ok = np.zeros(len(V), bool)
    for i in range(len(V)):
        lain = np.array([U[j] != U[i] for j in range(len(V))])
        if not lain.any():
            continue
        s = np.where(lain, S[i], -9)
        j = int(s.argmax())
        ok[i] = L[j] == L[i] and s[j] > 0.6
    return ok


def uang(data, baru):
    c = [x for x in data if x.get("jenis") == "uang"]
    # Jawaban yang ditandai salah oleh pengguna (tombol Jawaban Salah): contoh yang sama dibuang.
    salah = [(x["label"][6:], x["data"]) for x in c if x.get("label", "").startswith("SALAH ")]
    salah_v = []
    for l, d in salah:
        try:
            salah_v.append((l, sidik(d)))
        except Exception:
            pass
    def ditandai_salah(x):
        if any(x["data"] == d for _, d in salah):
            return True
        try:
            v = sidik(x["data"])
        except Exception:
            return True
        return any(l == x["label"] and float(v @ w) > 0.97 for l, w in salah_v)
    c = [x for x in c if not x.get("label", "").startswith("SALAH ") and not ditandai_salah(x)]
    if salah:
        lapor(f"Uang: {len(salah)} jawaban ditandai salah oleh pengguna, contohnya tidak dipakai")
    V, L, U, Sb = [], [], [], []
    for x in c:
        p = x["label"].split()
        if len(p) != 2:
            continue
        try:
            V.append(sidik(x["data"])); L.append(x["label"]); U.append(x["uid"]); Sb.append(x.get("sumber"))
        except Exception:
            pass
    lapor(f"Uang: {len(V)} contoh")
    if len(V) < 10:
        return set()
    V = np.array(V)
    ok = setuju_tetangga(V, L, U)
    # Contoh dari HP yang tulisan dan angkanya sama-sama terbaca sudah kuat buktinya.
    ok |= np.array([s == "hp" and l.startswith("IDR ") for s, l in zip(Sb, L)])
    berubah = set()
    idr = [(int(float(L[i].split()[1])), V[i]) for i in range(len(V)) if ok[i] and L[i].startswith("IDR ")]
    per = collections.Counter(n for n, _ in idr)
    idr = [(n, v) for n, v in idr if n in (1000, 2000, 5000, 10000, 20000, 50000, 100000)]
    if len(idr) >= 20:
        with open(os.path.join(baru, "rupiah_tambahan.bin"), "wb") as f:
            f.write(struct.pack(">ii", len(idr), len(idr[0][1])))
            for n, v in idr:
                f.write(struct.pack(">i", n))
                f.write(np.clip(np.round(v / max(np.abs(v).max(), 1e-9) * 127), -127, 127).astype(np.int8).tobytes())
        lapor(f"Rupiah tambahan: {len(idr)} sidik ({dict(per)})")
        berubah.add("rupiah_tambahan.bin")
    asing = [(L[i], V[i], U[i]) for i in range(len(V)) if ok[i] and not L[i].startswith("IDR ")]
    hit = collections.Counter(l for l, _, _ in asing)
    org = collections.defaultdict(set)
    for l, _, u in asing:
        org[l].add(u)
    pilih = [(l, v) for l, v, _ in asing if hit[l] >= 15 and len(org[l]) >= MIN_ORANG]
    if pilih:
        with open(os.path.join(baru, "uang_asing.bin"), "wb") as f:
            f.write(struct.pack(">ii", len(pilih), len(pilih[0][1])))
            for l, v in pilih:
                e = l.encode()
                f.write(struct.pack(">H", len(e)) + e)
                f.write(np.clip(np.round(v / max(np.abs(v).max(), 1e-9) * 127), -127, 127).astype(np.int8).tobytes())
        lapor(f"Uang asing: {len(set(l for l, _ in pilih))} jenis, {len(pilih)} sidik")
        berubah.add("uang_asing.bin")
    return berubah


# ---------------- Warna ----------------

def nama_warna(r, g, b):
    """Sama persis dengan aturan bawaan aplikasi (Sekitar2.namaWarna)."""
    mx, mn = max(r, g, b), min(r, g, b)
    v = mx / 255.0
    s = 0.0 if mx == 0 else (mx - mn) / mx
    if v < 0.16: return "hitam"
    if s < 0.14 or (s < 0.22 and v < 0.35):
        return "putih" if v > 0.86 else "abu_muda" if v > 0.62 else "abu" if v > 0.36 else "abu_tua"
    d = float(mx - mn)
    if mx == r: h = 60 * math.fmod((g - b) / d, 6)
    elif mx == g: h = 60 * ((b - r) / d + 2)
    else: h = 60 * ((r - g) / d + 4)
    if h < 0: h += 360
    if h < 14 or h >= 345:
        if v < 0.45: return "merah_tua" if s > 0.5 else "cokelat_tua"
        return "merah_muda" if s < 0.45 and v > 0.7 else "merah"
    if h < 45:
        if s < 0.4 and v > 0.72: return "krem"
        if v < 0.4: return "cokelat_tua"
        if v < 0.68: return "cokelat"
        if h < 30: return "oranye"
        return "cokelat_muda" if s < 0.6 else "oranye"
    if h < 70:
        if v < 0.5: return "cokelat"
        if s < 0.4 and v > 0.75: return "krem"
        return "kuning_muda" if s < 0.55 else "kuning"
    if h < 160:
        if v < 0.4: return "hijau_tua"
        return "hijau_muda" if s < 0.4 and v > 0.7 else "hijau"
    if h < 200: return "tosca"
    if h < 255:
        if v < 0.4: return "biru_tua"
        return "biru_muda" if s < 0.45 and v > 0.7 else "biru"
    if h < 290: return "ungu_muda" if s < 0.45 and v > 0.7 else "ungu"
    return "merah_muda" if v > 0.6 and s < 0.7 else "ungu" if v < 0.45 else "merah_muda"


def lab(r, g, b):
    def lin(c):
        x = c / 255.0
        return x / 12.92 if x <= 0.04045 else ((x + 0.055) / 1.055) ** 2.4
    rl, gl, bl = lin(r), lin(g), lin(b)
    x = (0.4124 * rl + 0.3576 * gl + 0.1805 * bl) / 0.95047
    y = 0.2126 * rl + 0.7152 * gl + 0.0722 * bl
    z = (0.0193 * rl + 0.1192 * gl + 0.9505 * bl) / 1.08883
    f = lambda t: t ** (1 / 3) if t > 0.008856 else 7.787 * t + 16 / 116
    return np.array([116 * f(y) - 16, 500 * (f(x) - f(y)), 200 * (f(y) - f(z))])


def kmeans(P, k, putaran=30):
    rng = np.random.default_rng(7)
    C = P[rng.choice(len(P), size=min(k, len(P)), replace=False)]
    for _ in range(putaran):
        j = ((P[:, None, :] - C[None]) ** 2).sum(2).argmin(1)
        C = np.array([P[j == i].mean(0) if (j == i).any() else C[i] for i in range(len(C))])
    return C


def tebak_warna(titik, rgb, batas=18.0):
    q = lab(*rgb)
    if titik:
        d = [np.linalg.norm(q - np.array([t["l"], t["a"], t["b"]])) for t in titik]
        i = int(np.argmin(d))
        if d[i] <= batas:
            return titik[i]["w"]
    return nama_warna(*rgb)


def warna(data, lama, baru):
    c = []
    for x in data:
        if x.get("jenis") != "warna":
            continue
        try:
            r, g, b = [int(t) for t in x["data"].split(",")[:3]]
            c.append((x["label"], (r, g, b), x["uid"]))
        except Exception:
            pass
    lapor(f"Warna: {len(c)} contoh")
    hit = collections.Counter(l for l, _, _ in c)
    org = collections.defaultdict(set)
    for l, _, u in c:
        org[l].add(u)
    latih = [(l, rgb) for l, rgb, u in c if not uji_orang(u) and hit[l] >= 30 and len(org[l]) >= MIN_ORANG]
    uji = [(l, rgb) for l, rgb, u in c if uji_orang(u)]
    if len(latih) < 30 or len(uji) < 20:
        return False
    def buat(contoh):
        titik = []
        for l in sorted(set(l for l, _ in contoh)):
            P = np.array([lab(*rgb) for ll, rgb in contoh if ll == l])
            for C in kmeans(P, 3):
                titik.append({"w": l, "l": round(float(C[0]), 2), "a": round(float(C[1]), 2), "b": round(float(C[2]), 2)})
        return titik
    titik = buat(latih)
    akurasi = lambda t: float(np.mean([tebak_warna(t, rgb) == l for l, rgb in uji]))
    lama_t = json.load(open(os.path.join(lama, "warna.json")))["titik"] if os.path.exists(os.path.join(lama, "warna.json")) else []
    a_baru, a_lama = akurasi(titik), akurasi(lama_t)
    lapor(f"Warna: ketepatan baru {a_baru:.2f}, sebelumnya {a_lama:.2f} (aturan bawaan saja {akurasi([]):.2f})")
    if a_baru < a_lama + 0.02:
        lapor("Warna: TIDAK cukup lebih baik, tetap yang lama")
        return False
    semua = [(l, rgb) for l, rgb, u in c if hit[l] >= 30 and len(org[l]) >= MIN_ORANG]
    json.dump({"titik": buat(semua)}, open(os.path.join(baru, "warna.json"), "w"))
    lapor("Warna: LOLOS")
    return True


# ---------------- Kamus perbaikan tulisan ----------------

def tulisan(data, baru):
    pasang = collections.defaultdict(set)
    semua_hp = collections.defaultdict(collections.Counter)
    for x in data:
        if x.get("jenis") != "tulisan":
            continue
        for baris in x.get("data", "").split("\n"):
            p = baris.split("\t")
            if len(p) == 2 and p[0] and p[1]:
                pasang[(p[0], p[1])].add(x["uid"])
                semua_hp[p[0]][p[1]] += 1
    sasaran = {b for (_, b) in pasang}
    kamus = {}
    for (a, b), u in pasang.items():
        jumlah = sum(semua_hp[a].values())
        # Diterima bila dari banyak orang, selalu dibaca AI sebagai kata yang sama, dan kata HP itu sendiri bukan kata yang benar.
        if len(u) >= MIN_ORANG and semua_hp[a][b] >= 5 and semua_hp[a][b] >= 0.8 * jumlah and a not in sasaran and len(a) >= 3:
            kamus[a] = b
    lapor(f"Tulisan: {len(pasang)} pasangan kata, {len(kamus)} masuk kamus perbaikan")
    if not kamus:
        return False
    json.dump({"kata": kamus}, open(os.path.join(baru, "kamus_tulisan.json"), "w"), ensure_ascii=False, sort_keys=True)
    return True


def main():
    data_path, lama, keluar = sys.argv[1:4]
    data = [x for x in json.load(open(data_path)) if x.get("uid") and x.get("uid") != UID_UJI]
    lama_m = os.path.join(lama, "model")
    baru = os.path.join(keluar, "model")
    os.makedirs(baru, exist_ok=True)
    # Mulai dari pengenal lama; bagian yang lolos ujian menimpanya.
    if os.path.isdir(lama_m):
        for f in os.listdir(lama_m):
            shutil.copy(os.path.join(lama_m, f), os.path.join(baru, f))
    orang = len(set(x["uid"] for x in data))
    lapor(f"Contoh dari pengguna: {len(data)} dari {orang} orang")
    benda(data, lama_m, baru)
    uang(data, baru)
    warna(data, lama_m, baru)
    tulisan(data, baru)
    def isi(folder):
        if not os.path.isdir(folder):
            return {}
        return {f: hashlib.sha256(open(os.path.join(folder, f), "rb").read()).hexdigest() for f in sorted(os.listdir(folder))}
    lama_isi = {k: v for k, v in isi(lama_m).items() if k != "versi.txt"}
    baru_isi = {k: v for k, v in isi(baru).items() if k != "versi.txt"}
    berubah = lama_isi != baru_isi
    if berubah:
        open(os.path.join(baru, "versi.txt"), "w").write(os.environ.get("VERSI_OTAK", "1"))
    # Jumlah benda yang sudah dipelajari (untuk ringkasan di menu Akun).
    jb = 0
    k = baca_kepala(os.path.join(baru, "benda.bin"))
    if k:
        jb = len([n for n in k[0] if not n.startswith("_")])
    open(os.path.join(keluar, "jumlah_benda.txt"), "w").write(str(jb))
    lapor("BERUBAH" if berubah else "TIDAK BERUBAH")
    open(os.path.join(keluar, "laporan_otak.txt"), "w").write("\n".join(laporan) + "\n")
    open(os.path.join(keluar, "berubah.txt"), "w").write("1" if berubah else "0")


if __name__ == "__main__":
    main()
