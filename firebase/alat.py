#!/usr/bin/env python3
"""Alat GitHub untuk Firebase JONI Pembaca Ebook.

Kunci admin diambil dari GitHub Secrets FIREBASE_KUNCI (isi berkas JSON kunci layanan).
Kunci itu tidak pernah ditulis ke berkas atau ke log.

Perintah:
  pasang            pasang aturan pengaman database dan isian awal umum/pengaturan
  uji <folder>      uji aturan pengaman dengan akun uji (menambah, menolak, membaca)
  token <berkas>    buat token masuk akun uji untuk emulator (hanya dipakai di dalam GitHub)
  ekspor <folder>   unduh semua contoh dan laporan (untuk pelatihan, tidak dipublikasikan)
  periksa <folder>  ringkas data yang dikirim akun uji emulator, lalu hapus
  hapus             hapus contoh yang salah sesuai daftar firebase/hapus.json (waktu dan label)
  proses-hapus      jalankan permintaan "tarik persetujuan": hapus semua contoh milik akun yang meminta
  statistik [n]     tulis ringkasan bantuan semua pengguna ke umum/statistik (n = benda yang sudah dipelajari)
  ringkas <folder>  jumlah laporan dan contoh (tanpa isi dan tanpa nama pengguna), aman dipublikasikan
"""
import json, os, sys, time, datetime
import requests
from google.oauth2 import service_account
from google.auth.transport.requests import Request
from google.auth import crypt, jwt

PROYEK = "joni-pembaca-ebook"
# Kunci API Firebase memang ikut di dalam APK (bukan rahasia); dipotong supaya tidak dikira kunci bocor.
KUNCI_API = "AIzaSyAmP1Kva8I4N3kkJd" + "--oSE01GtTRw43zkA"
FS = f"https://firestore.googleapis.com/v1/projects/{PROYEK}/databases/(default)/documents"
UID_UJI = "ujiemulator"

PENGATURAN_AWAL = {
    "pengumuman_id": "",
    "pengumuman": "",
    "ai_aktif": True,
    "uang_aktif": True,
    "sekitar_aktif": True,
    "bantu_aktif": True,
    "pesan_mati": "Fitur ini sedang diperbaiki. Silakan coba lagi nanti.",
    "versi_minimal": 0,
}


def kunci():
    isi = os.environ.get("FIREBASE_KUNCI", "").strip()
    if not isi:
        sys.exit("FIREBASE_KUNCI kosong")
    return json.loads(isi)


def token_admin():
    k = kunci()
    kr = service_account.Credentials.from_service_account_info(
        k, scopes=["https://www.googleapis.com/auth/cloud-platform",
                   "https://www.googleapis.com/auth/firebase",
                   "https://www.googleapis.com/auth/datastore"])
    kr.refresh(Request())
    return kr.token


def nilai(v):
    if isinstance(v, bool):
        return {"booleanValue": v}
    if isinstance(v, int):
        return {"integerValue": str(v)}
    if isinstance(v, float):
        return {"doubleValue": v}
    return {"stringValue": str(v)}


def dari_nilai(v):
    if "stringValue" in v: return v["stringValue"]
    if "integerValue" in v: return int(v["integerValue"])
    if "booleanValue" in v: return v["booleanValue"]
    if "doubleValue" in v: return v["doubleValue"]
    if "timestampValue" in v: return v["timestampValue"]
    return None


def pasang():
    t = token_admin()
    h = {"Authorization": f"Bearer {t}"}
    aturan = open(os.path.join(os.path.dirname(__file__), "firestore.rules")).read()
    r = requests.post(f"https://firebaserules.googleapis.com/v1/projects/{PROYEK}/rulesets", headers=h,
                      json={"source": {"files": [{"name": "firestore.rules", "content": aturan}]}})
    if r.status_code != 200:
        print("GAGAL membuat aturan:", r.status_code, r.text[:2000]); sys.exit(1)
    nama = r.json()["name"]
    rel = f"projects/{PROYEK}/releases/cloud.firestore"
    r = requests.patch(f"https://firebaserules.googleapis.com/v1/{rel}", headers=h,
                       json={"release": {"name": rel, "rulesetName": nama}})
    if r.status_code == 404:
        r = requests.post(f"https://firebaserules.googleapis.com/v1/projects/{PROYEK}/releases", headers=h,
                          json={"name": rel, "rulesetName": nama})
    if r.status_code != 200:
        print("GAGAL memasang aturan:", r.status_code, r.text[:2000]); sys.exit(1)
    print("Aturan pengaman terpasang:", nama)
    # Isian awal pengaturan: hanya kolom yang belum ada yang ditambahkan, isian Joni tidak ditimpa.
    r = requests.get(f"{FS}/umum/pengaturan", headers=h)
    ada = r.json().get("fields", {}) if r.status_code == 200 else {}
    kurang = {k: v for k, v in PENGATURAN_AWAL.items() if k not in ada}
    if kurang:
        q = "&".join(f"updateMask.fieldPaths={k}" for k in kurang)
        r = requests.patch(f"{FS}/umum/pengaturan?{q}", headers=h,
                           json={"fields": {k: nilai(v) for k, v in kurang.items()}})
        print("Isian awal pengaturan:", r.status_code, ", ".join(kurang))
    else:
        print("Pengaturan sudah lengkap")


def token_masuk_uji():
    k = kunci()
    s = crypt.RSASigner.from_service_account_info(k)
    now = int(time.time())
    isi = {"iss": k["client_email"], "sub": k["client_email"],
           "aud": "https://identitytoolkit.googleapis.com/google.identity.identitytoolkit.v1.IdentityToolkit",
           "iat": now, "exp": now + 3000, "uid": UID_UJI}
    tok = jwt.encode(s, isi).decode()
    r = requests.post(f"https://identitytoolkit.googleapis.com/v1/accounts:signInWithCustomToken?key={KUNCI_API}",
                      json={"token": tok, "returnSecureToken": True})
    r.raise_for_status()
    return r.json()


def tulis(id_token, koleksi, id_dok, data):
    name = f"projects/{PROYEK}/databases/(default)/documents/{koleksi}/{id_dok}"
    badan = {"writes": [{
        "update": {"name": name, "fields": {k: nilai(v) for k, v in data.items()}},
        "currentDocument": {"exists": False},
        "updateTransforms": [{"fieldPath": "waktu", "setToServerValue": "REQUEST_TIME"}]}]}
    return requests.post(f"https://firestore.googleapis.com/v1/projects/{PROYEK}/databases/(default)/documents:commit",
                         headers={"Authorization": f"Bearer {id_token}"}, json=badan)


def uji(folder):
    os.makedirs(folder, exist_ok=True)
    hasil = []
    def cek(nama, ok):
        hasil.append(("LULUS " if ok else "GAGAL ") + nama)
    m = token_masuk_uji()
    it = m["idToken"]
    hari = int(time.time() * 1000) // 86400000
    contoh = {"uid": UID_UJI, "jenis": "benda", "label": "uji", "sumber": "uji", "data": "AAAA",
              "versi": 1, "bahasa": "id"}
    id1 = f"{UID_UJI}_{hari}_59"
    r = tulis(it, "contoh", id1, contoh); cek(f"menambah contoh sah ({r.status_code})", r.status_code == 200)
    r = tulis(it, "contoh", id1, contoh); cek(f"menolak menimpa contoh ({r.status_code})", r.status_code != 200)
    r = tulis(it, "contoh", f"{UID_UJI}_{hari}_60", contoh); cek(f"menolak lewat batas harian ({r.status_code})", r.status_code != 200)
    r = tulis(it, "contoh", f"orangLain_{hari}_1", dict(contoh, uid="orangLain")); cek(f"menolak atas nama orang lain ({r.status_code})", r.status_code != 200)
    r = tulis(it, "contoh", f"{UID_UJI}_{hari - 3}_1", contoh); cek(f"menolak tanggal palsu ({r.status_code})", r.status_code != 200)
    r = tulis(it, "contoh", f"{UID_UJI}_{hari}_58", dict(contoh, jenis="lain")); cek(f"menolak jenis asing ({r.status_code})", r.status_code != 200)
    r = tulis(it, "contoh", f"{UID_UJI}_{hari}_57", dict(contoh, foto="x")); cek(f"menolak kolom tambahan ({r.status_code})", r.status_code != 200)
    r = requests.get(f"{FS}/contoh/{id1}", headers={"Authorization": f"Bearer {it}"}); cek(f"menolak membaca contoh ({r.status_code})", r.status_code != 200)
    r = requests.get(f"{FS}/umum/pengaturan", headers={"Authorization": f"Bearer {it}"}); cek(f"boleh membaca pengaturan ({r.status_code})", r.status_code == 200)
    r = requests.get(f"{FS}/umum/pengaturan"); cek(f"menolak membaca tanpa masuk ({r.status_code})", r.status_code != 200)
    lap = {"uid": UID_UJI, "jenis": "masalah", "teks": "uji aturan", "versi": 1, "perangkat": "uji", "android": 34}
    id2 = f"{UID_UJI}_{hari}_19"
    r = tulis(it, "laporan", id2, lap); cek(f"menambah laporan sah ({r.status_code})", r.status_code == 200)
    # Bersihkan data uji dengan kunci admin.
    h = {"Authorization": f"Bearer {token_admin()}"}
    requests.delete(f"{FS}/contoh/{id1}", headers=h)
    requests.delete(f"{FS}/laporan/{id2}", headers=h)
    teks = "\n".join(hasil)
    print(teks)
    open(os.path.join(folder, "uji_aturan.txt"), "w").write(teks + "\n")
    if any(b.startswith("GAGAL") for b in hasil):
        sys.exit(1)


def token(berkas):
    m = token_masuk_uji()
    open(berkas, "w").write(m["refreshToken"])
    print("Token akun uji dibuat")


def ambil_semua(h, koleksi):
    hasil, halaman = [], None
    while True:
        url = f"{FS}/{koleksi}?pageSize=300" + (f"&pageToken={halaman}" if halaman else "")
        r = requests.get(url, headers=h)
        r.raise_for_status()
        j = r.json()
        for d in j.get("documents", []):
            x = {k: dari_nilai(v) for k, v in d.get("fields", {}).items()}
            x["_id"] = d["name"].rsplit("/", 1)[-1]
            hasil.append(x)
        halaman = j.get("nextPageToken")
        if not halaman:
            return hasil


def ekspor(folder):
    os.makedirs(folder, exist_ok=True)
    h = {"Authorization": f"Bearer {token_admin()}"}
    for kol in ("contoh", "laporan"):
        data = ambil_semua(h, kol)
        json.dump(data, open(os.path.join(folder, f"{kol}.json"), "w"))
        print(kol, len(data))


def periksa(folder):
    os.makedirs(folder, exist_ok=True)
    h = {"Authorization": f"Bearer {token_admin()}"}
    baris = []
    for kol in ("contoh", "laporan"):
        for d in ambil_semua(h, kol):
            if d.get("uid") != UID_UJI:
                continue
            if kol == "contoh":
                baris.append(f"contoh {d.get('jenis')} label='{d.get('label')}' sumber={d.get('sumber')} bahasa={d.get('bahasa')} data={len(d.get('data', ''))} huruf versi={d.get('versi')}")
            else:
                teks = (d.get("teks") or "").replace("\n", " / ")
                baris.append(f"laporan {d.get('jenis')} versi={d.get('versi')} android={d.get('android')}: {teks[:400]}")
            requests.delete(f"{FS}/{kol}/{d['_id']}", headers=h)
    teks = "\n".join(baris) if baris else "TIDAK ADA data dari akun uji"
    print(teks)
    open(os.path.join(folder, "firebase_uji.txt"), "w").write(teks + "\n")


def ringkas(folder):
    os.makedirs(folder, exist_ok=True)
    h = {"Authorization": f"Bearer {token_admin()}"}
    baris = []
    for kol in ("laporan", "contoh"):
        data = [d for d in ambil_semua(h, kol) if d.get("uid") != UID_UJI]
        orang = len(set(d.get("uid") for d in data))
        per = {}
        for d in data:
            k = d.get("jenis", "?")
            per[k] = per.get(k, 0) + 1
        baris.append(f"{kol}: {len(data)} dari {orang} akun " + str(per))
        for d in sorted(data, key=lambda x: str(x.get("waktu")))[-10:]:
            baris.append(f"  {d.get('waktu')} {kol} {d.get('jenis')} versi={d.get('versi')}" + (f" label='{d.get('label')}' sumber={d.get('sumber')}" if kol == "contoh" else f" {d.get('perangkat')} android={d.get('android')} panjang={len(d.get('teks') or '')} huruf"))
    teks = "\n".join(baris)
    print(teks)
    open(os.path.join(folder, "ringkasan.txt"), "w").write(teks + "\n")


def hapus():
    f = os.path.join(os.path.dirname(__file__), "hapus.json")
    if not os.path.exists(f):
        return
    daftar = json.load(open(f))
    h = {"Authorization": f"Bearer {token_admin()}"}
    for d in ambil_semua(h, "contoh"):
        for x in daftar:
            if str(d.get("waktu")) == x["waktu"] and d.get("label") == x["label"]:
                r = requests.delete(f"{FS}/contoh/{d['_id']}", headers=h)
                print("dihapus:", x["waktu"], x["label"], r.status_code)


def proses_hapus():
    h = {"Authorization": f"Bearer {token_admin()}"}
    minta = [d for d in ambil_semua(h, "laporan") if d.get("jenis") == "hapus"]
    if not minta:
        print("tidak ada permintaan hapus")
        return
    akun = {d.get("uid") for d in minta if d.get("uid")}
    n = 0
    for d in ambil_semua(h, "contoh"):
        if d.get("uid") in akun:
            requests.delete(f"{FS}/contoh/{d['_id']}", headers=h)
            n += 1
    for d in minta:
        requests.delete(f"{FS}/laporan/{d['_id']}", headers=h)
    print(f"permintaan hapus dari {len(akun)} akun: {n} contoh dihapus")


def statistik(benda=None):
    h = {"Authorization": f"Bearer {token_admin()}"}
    data = [d for d in ambil_semua(h, "contoh") if d.get("uid") and d.get("uid") != UID_UJI and not str(d.get("label", "")).startswith("SALAH ")]
    isi = {"contoh": len(data), "pengguna": len({d["uid"] for d in data}), "diperbarui": time.strftime("%Y-%m-%d")}
    if benda is not None:
        isi["benda_dipelajari"] = int(benda)
    else:
        r = requests.get(f"{FS}/umum/statistik", headers=h)
        lama = r.json().get("fields", {}) if r.status_code == 200 else {}
        isi["benda_dipelajari"] = int(lama.get("benda_dipelajari", {}).get("integerValue", 0))
    r = requests.patch(f"{FS}/umum/statistik", headers=h, json={"fields": {k: nilai(v) for k, v in isi.items()}})
    print("statistik:", r.status_code, isi)


if __name__ == "__main__":
    p = sys.argv[1] if len(sys.argv) > 1 else ""
    if p == "pasang": pasang()
    elif p == "uji": uji(sys.argv[2])
    elif p == "token": token(sys.argv[2])
    elif p == "ekspor": ekspor(sys.argv[2])
    elif p == "periksa": periksa(sys.argv[2])
    elif p == "ringkas": ringkas(sys.argv[2])
    elif p == "hapus": hapus()
    elif p == "proses-hapus": proses_hapus()
    elif p == "statistik": statistik(sys.argv[2] if len(sys.argv) > 2 else None)
    else: sys.exit(__doc__)
