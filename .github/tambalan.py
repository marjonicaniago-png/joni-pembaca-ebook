#!/usr/bin/env python3
"""Membuat tambalan pembaruan JTB1 (hanya perbedaan antara dua APK).

  tambalan.py buat <apk lama> <apk baru> <keluar.jtb> [--naif]
  tambalan.py terapkan <apk lama> <tambalan.jtb> <keluar.apk>

Perbedaan dicari dengan bsdiff (paket Ubuntu "bsdiff"), lalu ditulis ulang dengan kompresi zlib
supaya aplikasi bisa membukanya tanpa pustaka tambahan. Setiap tambalan langsung diuji: hasil rakitannya
harus sama persis (SHA-256) dengan APK baru. --naif hanya untuk uji lokal (tanpa bsdiff).
"""
import hashlib, os, struct, subprocess, sys, tempfile, bz2, zlib
import numpy as np


def offtin(b):
    y = b[7] & 0x7F
    for i in range(6, -1, -1):
        y = y * 256 + b[i]
    return -y if b[7] & 0x80 else y


def tulis_jtb(keluar, ukuran_baru, kendali, selisih, tambah):
    ck = zlib.compress(b"".join(struct.pack(">qqq", *t) for t in kendali), 9)
    cs = zlib.compress(selisih, 9)
    ct = zlib.compress(tambah, 9)
    with open(keluar, "wb") as f:
        f.write(b"JTB1" + struct.pack(">qqqq", ukuran_baru, len(ck), len(cs), len(ct)))
        f.write(ck); f.write(cs); f.write(ct)


def dari_bsdiff(patch, keluar):
    d = open(patch, "rb").read()
    if d[:8] != b"BSDIFF40":
        raise SystemExit("bukan keluaran bsdiff")
    lk, ls, ukuran = offtin(d[8:16]), offtin(d[16:24]), offtin(d[24:32])
    p = 32
    kendali_b = bz2.decompress(d[p:p + lk]); p += lk
    selisih = bz2.decompress(d[p:p + ls]); p += ls
    tambah = bz2.decompress(d[p:])
    kendali = [(offtin(kendali_b[i:i + 8]), offtin(kendali_b[i + 8:i + 16]), offtin(kendali_b[i + 16:i + 24]))
               for i in range(0, len(kendali_b), 24)]
    tulis_jtb(keluar, ukuran, kendali, selisih, tambah)


def naif(lama, baru, keluar):
    a = open(lama, "rb").read(); b = open(baru, "rb").read()
    n = min(len(a), len(b))
    sel = (np.frombuffer(b[:n], np.uint8) - np.frombuffer(a[:n], np.uint8)).astype(np.uint8).tobytes()
    tulis_jtb(keluar, len(b), [(n, len(b) - n, 0)], sel, b[n:])


def terapkan(lama, tambalan, keluar):
    d = open(tambalan, "rb").read()
    assert d[:4] == b"JTB1"
    ukuran, lk, ls, lt = struct.unpack(">qqqq", d[4:36])
    p = 36
    kb = zlib.decompress(d[p:p + lk]); p += lk
    sel = np.frombuffer(zlib.decompress(d[p:p + ls]), np.uint8); p += ls
    tam = zlib.decompress(d[p:p + lt])
    tua = np.frombuffer(open(lama, "rb").read(), np.uint8)
    out = bytearray()
    pl = ps = pt = 0
    for i in range(0, len(kb), 24):
        x, y, z = struct.unpack(">qqq", kb[i:i + 24])
        blok = sel[ps:ps + x].copy(); ps += x
        a, b_ = max(0, pl), min(len(tua), pl + x)
        if b_ > a:
            blok[a - pl:b_ - pl] += tua[a:b_]
        out += blok.tobytes(); pl += x
        out += tam[pt:pt + y]; pt += y
        pl += z
    assert len(out) == ukuran, (len(out), ukuran)
    open(keluar, "wb").write(out)


def sha(f):
    return hashlib.sha256(open(f, "rb").read()).hexdigest()


def buat(lama, baru, keluar, pakai_naif=False):
    if pakai_naif:
        naif(lama, baru, keluar)
    else:
        with tempfile.TemporaryDirectory() as t:
            subprocess.run(["bsdiff", lama, baru, os.path.join(t, "p")], check=True)
            dari_bsdiff(os.path.join(t, "p"), keluar)
    with tempfile.TemporaryDirectory() as t:
        terapkan(lama, keluar, os.path.join(t, "hasil"))
        if sha(os.path.join(t, "hasil")) != sha(baru):
            os.remove(keluar)
            raise SystemExit("tambalan GAGAL diuji: hasil tidak sama")
    print(f"tambalan {os.path.basename(keluar)}: {os.path.getsize(keluar) / 1e6:.1f} MB (APK baru {os.path.getsize(baru) / 1e6:.1f} MB), hasil rakitan cocok")


if __name__ == "__main__":
    if sys.argv[1] == "buat":
        buat(sys.argv[2], sys.argv[3], sys.argv[4], "--naif" in sys.argv)
    elif sys.argv[1] == "terapkan":
        terapkan(sys.argv[2], sys.argv[3], sys.argv[4])
