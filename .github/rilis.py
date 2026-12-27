#!/usr/bin/env python3
"""Menyusun isi saluran pembaruan: APK universal, APK arm64, tambalan dari versi sebelumnya, dan versi.json.

rilis.py <folder apk baru> <folder saluran lama (boleh kosong)> <folder keluar> <nomor build> <catatan.txt>
Aplikasi versi lama hanya membaca "apk" dan "sha256" (APK universal), jadi tetap bisa memperbarui.
"""
import hashlib, json, os, shutil, subprocess, sys

baru, lama, keluar, n, catatan = sys.argv[1:6]
U, A = "JONI-Pembaca-Ebook.apk", "JONI-Pembaca-Ebook-arm64.apk"


def sha(f):
    return hashlib.sha256(open(f, "rb").read()).hexdigest()


os.makedirs(keluar, exist_ok=True)
for f in (U, A):
    if os.path.exists(os.path.join(baru, f)):
        shutil.copy(os.path.join(baru, f), os.path.join(keluar, f))
u = os.path.join(keluar, U)
j = {"versionCode": int(n), "versionName": "2.0." + n, "sha256": sha(u), "catatan": open(catatan, encoding="utf-8").read().strip(),
     "apk": U, "ukuran": os.path.getsize(u), "varian": {}, "tambalan": []}
# SDK minimal versi ini (dari app/build.gradle): aplikasi di HP yang lebih lama tidak menawarkan pembaruan yang pasti gagal dipasang.
import re as _re
_m = _re.search(r"minSdk\s+(\d+)", open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "build.gradle"), encoding="utf-8").read())
if _m:
    j["minSdk"] = int(_m.group(1))
if os.path.exists(os.path.join(keluar, A)):
    a = os.path.join(keluar, A)
    j["varian"]["arm64-v8a"] = {"apk": A, "sha256": sha(a), "ukuran": os.path.getsize(a)}

# Tambalan dari APK versi sebelumnya di saluran ini: universal ke universal, universal ke arm64, arm64 ke arm64.
if shutil.which("bsdiff"):
    pasangan = [(U, U, "universal"), (U, A, "arm64-v8a"), (A, A, "arm64-v8a")]
    for dari, ke, nama_ke in pasangan:
        fl, fb = os.path.join(lama, dari), os.path.join(keluar, ke)
        if not (os.path.exists(fl) and os.path.exists(fb)) or sha(fl) == sha(fb):
            continue
        nama = f"tambalan-{sha(fl)[:12]}-{nama_ke}.jtb"
        ft = os.path.join(keluar, nama)
        r = subprocess.run([sys.executable, os.path.join(os.path.dirname(__file__), "tambalan.py"), "buat", fl, fb, ft])
        if r.returncode == 0 and os.path.exists(ft) and os.path.getsize(ft) < 0.7 * os.path.getsize(fb):
            j["tambalan"].append({"dari": sha(fl), "ke": nama_ke, "berkas": nama, "sha256": sha(ft), "ukuran": os.path.getsize(ft)})
        elif os.path.exists(ft):
            os.remove(ft)
else:
    print("bsdiff tidak ada: rilis tanpa tambalan")
# Pengenal hasil belajar yang sudah dikirim ke saluran ini tetap dibawa (folder otak/ dan bagian "otak").
lj = os.path.join(lama, "versi.json")
if os.path.isdir(os.path.join(lama, "otak")) and os.path.exists(lj):
    try:
        jl = json.load(open(lj, encoding="utf-8"))
        if "otak" in jl:
            shutil.copytree(os.path.join(lama, "otak"), os.path.join(keluar, "otak"), dirs_exist_ok=True)
            j["otak"] = jl["otak"]
    except Exception as e:
        print("pengenal hasil belajar lama tidak dibawa:", e)
json.dump(j, open(os.path.join(keluar, "versi.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
print(json.dumps({k: v for k, v in j.items() if k != "catatan"}, indent=1))
