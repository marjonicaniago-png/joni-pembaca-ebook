#!/bin/bash
# Uji di emulator: setiap cara kamera, Baca Bergiliran, pilihan AI (dengan AI tiruan), Tanya AI, dan uang dunia.
mkdir -p ujihp
APK=hasil/JONI-Pembaca-Ebook.apk
P=com.bangjoni.pembacaebook
adb install -r -g "$APK" > ujihp/pasang.txt 2>&1
adb shell pm grant $P android.permission.CAMERA >> ujihp/pasang.txt 2>&1
adb shell pm grant $P android.permission.POST_NOTIFICATIONS >> ujihp/pasang.txt 2>&1
adb shell appops set $P MANAGE_EXTERNAL_STORAGE allow >> ujihp/pasang.txt 2>&1
tekan() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb pull /sdcard/ui.xml ujihp/ui_tmp.xml > /dev/null 2>&1
  XY=$(python3 - "$1" <<'PY'
import re,sys
s=open('ujihp/ui_tmp.xml',encoding='utf-8').read()
for m in re.finditer(r'<node [^>]*>',s):
    n=m.group(0)
    if 'text="'+sys.argv[1]+'"' in n:
        b=re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n)
        if b:
            x1,y1,x2,y2=map(int,b.groups()); print((x1+x2)//2,(y1+y2)//2); break
PY
)
  echo "tekan $1 di $XY" >> ujihp/langkah.txt
  if [ -n "$XY" ]; then adb shell input tap $XY; fi
}
jalan() {
  # jalan NAMA DETIK argumen-am...
  N=$1; D=$2; shift 2
  adb logcat -c
  adb shell am force-stop $P
  adb shell am start -n $P/.MainActivity "$@" >> ujihp/langkah.txt 2>&1
}
simpanhasil() {
  adb exec-out screencap -p > ujihp/layar_$1.png
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb pull /sdcard/ui.xml ujihp/ui_$1.xml > /dev/null 2>&1
  adb logcat -d -s JONIKAMERA:I JONIAWAN:I AndroidRuntime:E > ujihp/log_$1.txt
  (adb shell pidof $P || echo MATI) > ujihp/pid_$1.txt
}
# 00. Masuk dengan akun uji (token dari GitHub) dan nyalakan Bantu Tingkatkan Pengenal
jalan layarmasuk 0; sleep 10; simpanhasil layarmasuk
if [ -s /tmp/token_uji ]; then
  jalan masuk 0 --es uji_masuk "$(cat /tmp/token_uji)"; sleep 20; simpanhasil perjanjian
  # Perjanjian pemakaian: gulir ke bawah lalu tekan Setuju dan Lanjutkan
  for k in 1 2 3 4 5; do adb shell input swipe 160 600 160 150 300; sleep 1; done
  echo "teks di layar perjanjian:" >> ujihp/langkah.txt; grep -o "text=\"[^\"]*\"" ujihp/ui_perjanjian.xml | head -40 >> ujihp/langkah.txt || true
  tekan "Agree and Continue"; sleep 6; simpanhasil masuk
  tekan "Account and Help"; sleep 8; simpanhasil akun
fi
# 0. Pengenal tulisan di dalam APK
jalan ocr 0 --ez uji_ocr true; sleep 25; simpanhasil ocr
# 1. Setiap cara kamera terbuka (tanpa AI)
for m in langsung saja simpan uang; do
  jalan $m 0 --es uji_kamera $m --es uji_ai mati; sleep 22; simpanhasil $m
done
# 2. Baca Bergiliran tanpa AI: halaman 1 dibacakan, selesai, minta balik, halaman 2
jalan giliran 0 --es uji_kamera saja --ez uji_buku true --es uji_ai mati; sleep 100; simpanhasil giliran
# 3. AI Otomatis: HP membaca baik, AI tidak dipanggil. Tombol Balik Halaman ditekan saat membaca.
jalan otomatis 0 --es uji_kamera saja --ez uji_buku true --es uji_ai otomatis --ez uji_ai_palsu true; sleep 14
tekan "Turn Page"; sleep 40; simpanhasil otomatis
# 4. Selalu AI + Jelaskan Gambar + Simpan + Tanya AI (AI tiruan)
jalan selalu 0 --es uji_kamera simpan --ez uji_buku true --es uji_ai selalu --ez uji_ai_palsu true --ez uji_gambar true --ei uji_tanya 75; sleep 110; simpanhasil selalu
# 4b. Papan, label, dan tabel: Baca Langsung dan Bacakan Saja dengan AI Otomatis (AI tiruan); tulisan seperti tabel memanggil AI
jalan langsungai 0 --es uji_kamera langsung --ez uji_tabel true --es uji_ai otomatis --ez uji_ai_palsu true; sleep 40; simpanhasil langsungai
jalan sajatabel 0 --es uji_kamera saja --ez uji_tabel true --es uji_ai otomatis --ez uji_ai_palsu true; sleep 50; simpanhasil sajatabel
# 5. Uang asing lewat AI tiruan (USD 100) + perkiraan Rupiah dari internet
jalan uangai 0 --es uji_kamera uang --ez uji_uang true --es uji_ai selalu --ez uji_ai_palsu true; sleep 45; simpanhasil uangai
# 6. Jelaskan Sekitar tanpa AI: benda, warna, terang
jalan sekitar 0 --es uji_kamera sekitar --es uji_ai mati; sleep 30; simpanhasil sekitar
# 7. Jelaskan Sekitar dengan AI tiruan: AI dipanggil sendiri saat pemandangan baru, lalu Tanya
jalan sekitarai 0 --es uji_kamera sekitar --es uji_ai otomatis --ez uji_ai_palsu true --ei uji_tanya 30; sleep 50; simpanhasil sekitarai
# 6. Tombol Selesai menutup kamera tanpa mogok
adb shell input swipe 160 600 160 150 300; sleep 1; adb shell input swipe 160 600 160 150 300; sleep 1
tekan "Done"; sleep 3; simpanhasil selesai
# 7b. Jelaskan Sekitar tanpa AI dengan FOTO NYATA ruang tamu: benda, letak, warna, kalimat
if [ -d ujigambar ]; then
  adb shell mkdir -p /sdcard/Download/uji
  adb push ujigambar/. /sdcard/Download/uji/ > /dev/null
  U=/sdcard/Download/uji
  jalan sekitarfoto 0 --es uji_kamera sekitar --es uji_ai mati --es uji_gambar $U/ruang.jpg; sleep 25; simpanhasil sekitarfoto
  # 7c. Benda Saya: diajari foto kucing, lalu dikenali; diganti foto ruang tamu, tidak boleh disebut kucing saya
  jalan bendasaya 0 --es uji_kamera sekitar --es uji_ai mati --es uji_ajari_gambar $U/kucing.jpg --es uji_ajari_nama KucingSaya --es uji_gambar $U/kucing.jpg --es uji_gambar2 $U/ruang.jpg --ei uji_ganti 25; sleep 45; simpanhasil bendasaya
  # 7d. Cari Benda: kursi (tanpa internet) di foto ruang tamu, lalu "dompet cokelat" dengan bantuan AI tiruan
  jalan cari 0 --es uji_kamera cari --es uji_cari kursi --es uji_gambar $U/ruang.jpg; sleep 25; simpanhasil cari
  jalan cariai 0 --es uji_kamera cari --es uji_cari 'dompet\ cokelat' --ez uji_ai_palsu true --es uji_gambar $U/ruang.jpg; sleep 30; simpanhasil cariai
  jalan cari400 0 --es uji_kamera cari --es uji_cari gorden --es uji_gambar $U/ruang.jpg; sleep 30; simpanhasil cari400
  # 7d. QRIS: nama toko penerima; lalu tautan
  jalan qris 0 --es uji_kamera sekitar --es uji_ai mati --es uji_gambar $U/qris.png --es uji_gambar2 $U/tautan.png --ei uji_ganti 15; sleep 30; simpanhasil qris
  # 7f. Kenali Uang dengan gambar uang (bersih dan tertutup jari): harus benar atau "belum yakin", tidak boleh salah sebut
  for f in $(ls ujigambar | grep '^uang_'); do
    nama=$(basename $f .png)
    jalan $nama 0 --es uji_kamera uang --es uji_ai mati --es uji_gambar $U/$f; sleep 16; simpanhasil $nama
  done
fi
# 7e. Buku dua kolom: dibaca kiri lalu kanan, nomor halaman dibuang, kata terpotong disambung
jalan kolom 0 --es uji_kamera saja --es uji_ai mati --ez uji_buku_kolom true; sleep 45; simpanhasil kolom
# 7g. Firebase: pengaturan dari jauh, laporan masalah, dan laporan mogok otomatis (dikirim saat dibuka lagi)
if [ -s /tmp/token_uji ]; then
  jalan pusat 0 --ez uji_pusat true; sleep 12; simpanhasil pusat
  jalan masalah 0 --es uji_masalah "Uji laporan masalah dari emulator"; sleep 25; simpanhasil masalah
  jalan mogok 0 --ez uji_mogok true; sleep 12; simpanhasil mogok
  adb logcat -c; adb shell am start -n $P/.MainActivity >> ujihp/langkah.txt 2>&1; sleep 30; simpanhasil mogok_lapor
  # Tarik persetujuan: permintaan hapus data terkirim, lalu perjanjian tampil lagi
  jalan tarik 0 --ez uji_tarik true; sleep 25; simpanhasil tarik
fi
# 8. Pembaruan: catatan rilis dengan sidik jari SALAH harus ditolak
if [ -n "$URL_SALAH" ]; then
  adb logcat -c; adb shell am force-stop $P
  adb shell am start -n $P/.MainActivity --es uji_pembaruan_url "$URL_SALAH" >> ujihp/langkah.txt 2>&1
  sleep 12; tekan "Download and Install"; sleep 60
  adb logcat -d -s JONIPEMBARUAN:I AndroidRuntime:E > ujihp/log_pembaruan_salah.txt
  adb exec-out screencap -p > ujihp/layar_pembaruan_salah.png
fi
# 9. Pembaruan benar: diunduh, diperiksa, layar pemasang Android terbuka, lalu Update ditekan
if [ -n "$URL_BENAR" ]; then
  adb shell appops set $P REQUEST_INSTALL_PACKAGES allow
  adb shell dumpsys package $P | grep -m1 lastUpdateTime > ujihp/waktu_pasang_sebelum.txt
  adb logcat -c; adb shell am force-stop $P
  adb shell am start -n $P/.MainActivity --es uji_pembaruan_url "$URL_BENAR" >> ujihp/langkah.txt 2>&1
  sleep 12; tekan "Download and Install"; sleep 70
  adb exec-out screencap -p > ujihp/layar_pemasang.png
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb pull /sdcard/ui.xml ujihp/ui_pemasang.xml > /dev/null 2>&1
  tekan "Update"; sleep 15
  adb exec-out screencap -p > ujihp/layar_play_protect.png
  # Google Play Protect di emulator meminta pemindaian aplikasi yang belum dikenalnya: pindai lalu pasang.
  tekan "Scan app"; sleep 40
  adb exec-out screencap -p > ujihp/layar_setelah_pindai.png
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb pull /sdcard/ui.xml ujihp/ui_setelah_pindai.xml > /dev/null 2>&1
  tekan "Install"; tekan "Update"; tekan "Install anyway"; tekan "Update anyway"; sleep 30
  adb exec-out screencap -p > ujihp/layar_setelah_pasang.png
  adb logcat -d -s JONIPEMBARUAN:I AndroidRuntime:E PackageInstaller:I > ujihp/log_pembaruan_benar.txt
  adb shell dumpsys package $P | grep -m1 lastUpdateTime > ujihp/waktu_pasang_sesudah.txt
fi
exit 0
