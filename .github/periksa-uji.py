#!/usr/bin/env python3
"""Menilai hasil uji emulator secara otomatis (dipakai sebelum rilis otomatis).

GAGAL bila: aplikasi mogok (selain uji mogok yang disengaja), Kenali Uang menyebut nominal yang salah,
atau data uji tidak sampai di Firebase (bila akun uji dipakai).
"""
import glob, os, re, sys

d = sys.argv[1] if len(sys.argv) > 1 else "ujihp"
hasil = []


def cek(nama, ok):
    hasil.append(("LULUS " if ok else "GAGAL ") + nama)


def isi_log(n):
    f = os.path.join(d, f"log_{n}.txt")
    return open(f, encoding="utf-8", errors="replace").read() if os.path.exists(f) else None

mogok = []
for f in sorted(glob.glob(os.path.join(d, "log_*.txt"))):
    nama = os.path.basename(f)[4:-4]
    if nama.startswith("mogok") or nama.startswith("pembaruan"):
        continue
    if "FATAL EXCEPTION" in open(f, encoding="utf-8", errors="replace").read():
        mogok.append(nama)
cek("tidak ada mogok" + (": " + ", ".join(mogok) if mogok else ""), not mogok)

salah = []
jumlah_uang = 0
for f in sorted(glob.glob(os.path.join(d, "log_uang_*.txt"))):
    m = re.match(r"log_uang_(\d+)_", os.path.basename(f))
    if not m:
        continue
    benar = int(m.group(1))
    jumlah_uang += 1
    for baris in open(f, encoding="utf-8", errors="replace"):
        m2 = re.search(r"JONIKAMERA: uang: (.*)", baris)
        if m2:
            teks = m2.group(1)
            angka = [int(x.replace(",", "").replace(".", "")) for x in re.findall(r"\d[\d.,]*", teks)]
            if angka and angka[0] != benar:
                salah.append(f"{os.path.basename(f)}: {teks.strip()[:80]}")
cek(f"Kenali Uang tidak salah sebut ({jumlah_uang} gambar)" + (": " + "; ".join(salah) if salah else ""), not salah)

if os.path.exists(os.path.join(d, "log_masuk.txt")):
    masuk = open(os.path.join(d, "log_masuk.txt"), encoding="utf-8", errors="replace").read()
    cek("masuk akun uji", "masuk akun uji uid=" in masuk)
    cek("perjanjian pemakaian disetujui", "perjanjian disetujui" in masuk)
    fb = os.path.join(d, "firebase_uji.txt")
    isi = open(fb, encoding="utf-8").read() if os.path.exists(fb) else ""
    cek("laporan masalah sampai di Firebase", "laporan masalah" in isi)
    tarik = isi_log("tarik") or ""
    cek("tarik persetujuan: permintaan hapus sampai di Firebase", "persetujuan ditarik" in tarik and "laporan hapus" in isi)
    cek("laporan mogok otomatis sampai di Firebase", "laporan mogok" in isi and "Uji mogok JONI" in isi)
    cek("contoh uang dari AI sampai di Firebase", "contoh uang label='USD 100'" in isi)
    sai = isi_log("sekitarai") or ""
    cek("contoh benda dari AI sampai di Firebase", "contoh benda label='wooden table'" in isi)
    cek("contoh warna dari AI terkirim, atau dilewati karena HP sudah benar",
        "contoh warna label='cokelat'" in isi or "dilewati warna 'cokelat'" in sai)
    pusat = open(os.path.join(d, "log_pusat.txt"), encoding="utf-8", errors="replace").read() if os.path.exists(os.path.join(d, "log_pusat.txt")) else ""
    cek("pengaturan dari jauh terbaca", "pengaturan terbaca" in pusat)

cari = isi_log("cari")
if cari is not None:
    cek("Cari Benda: 'kursi' dikenali sebagai chair tanpa internet", "'kursi' menjadi 80 chair" in cari)
    cek("Cari Benda: kursi ditemukan di foto ruang tamu", "cari: ditemukan chair" in cari)
c4 = isi_log("cari400")
if c4 is not None:
    cek("Cari Benda: 'gorden' dicari dengan pengenal 400 benda", "'gorden' menjadi 400 Curtain" in c4)
    cek("Cari Benda: pengenal 400 benda berjalan tanpa galat", "pengenal 400 benda gagal" not in c4 and "bingkai 1:" in c4)
    print("INFO pengenal 400 benda:", "gorden ditemukan" if "cari: ditemukan Curtain" in c4 else "gorden belum terlihat di foto uji")
cai = isi_log("cariai")
if cai is not None:
    cek("Cari Benda: 'dompet cokelat' dicari dengan AI", "'dompet cokelat' menjadi ai" in cai)
    cek("Cari Benda: jawaban AI dibaca dan letaknya disebut", "cari: AI ada kiri" in cai and "ditemukan" in cai)
la = isi_log("langsungai")
if la is not None:
    cek("Baca Langsung: tabel dibaca rapi oleh AI", "Baca Langsung: AI dipanggil" in la and "baris" in la and "tidak dipakai" not in la)
st = isi_log("sajatabel")
if st is not None:
    cek("Bacakan Saja: tabel dibaca oleh AI", "AI dipanggil" in st and "dibaca Gemini" in st)

pb = os.path.join(d, "log_pembaruan_benar.txt")
if os.path.exists(pb):
    isi = open(pb, encoding="utf-8", errors="replace").read()
    if "rencana: tambalan" in isi:
        cek("pembaruan lewat tambalan: dirakit dan sidik jari cocok", "tambalan dirakit, sidik jari cocok" in isi and "tanda tangan cocok" in isi)
    cek("ukuran unduhan diketahui", "ukuran unduhan" in isi)

teks = "\n".join(hasil)
print(teks)
open(os.path.join(d, "penilaian.txt"), "w", encoding="utf-8").write(teks + "\n")
sys.exit(1 if any(h.startswith("GAGAL") for h in hasil) else 0)
