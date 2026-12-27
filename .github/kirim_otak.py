#!/usr/bin/env python3
"""Mengirim pengenal hasil belajar ke saluran pembaruan (tanpa APK baru).

kirim_otak.py <folder model> <versi> <alamat repo saluran>
Berkas model ditaruh di folder otak/ cabang rilis (dan uji bila ada), lalu versi.json diberi bagian "otak"
berisi versi dan sidik jari setiap berkas. Aplikasi mengunduhnya sendiri dan memeriksa sidik jarinya.
"""
import hashlib, json, os, shutil, subprocess, sys, tempfile

model, versi, repo = sys.argv[1], int(sys.argv[2]), sys.argv[3]
berkas = sorted(f for f in os.listdir(model) if f.endswith((".bin", ".json", ".txt")))
for saluran in ("rilis", "uji"):
    t = tempfile.mkdtemp()
    if subprocess.run(["git", "clone", "-q", "--depth", "1", "-b", saluran, repo, t], capture_output=True).returncode != 0:
        print(f"saluran {saluran} tidak ada, dilewati")
        continue
    o = os.path.join(t, "otak")
    shutil.rmtree(o, ignore_errors=True)
    os.makedirs(o)
    daftar = []
    for f in berkas:
        shutil.copy(os.path.join(model, f), os.path.join(o, f))
        d = open(os.path.join(o, f), "rb").read()
        daftar.append({"nama": f, "sha256": hashlib.sha256(d).hexdigest(), "ukuran": len(d)})
    p = os.path.join(t, "versi.json")
    j = json.load(open(p, encoding="utf-8"))
    j["otak"] = {"versi": versi, "berkas": daftar}
    json.dump(j, open(p, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    for k in (["git", "-C", t, "add", "-A"], ["git", "-C", t, "-c", "user.name=Latih JONI", "-c", "user.email=latih@joni", "commit", "-qm", f"Pengenal hasil belajar versi {versi}"],
              ["git", "-C", t, "push", "-q", repo, saluran]):
        subprocess.run(k, check=True)
    print(f"saluran {saluran}: pengenal versi {versi}, {len(daftar)} berkas, {sum(x['ukuran'] for x in daftar)} bita")
