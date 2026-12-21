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
  adb logcat -d -s JONIKAMERA:I AndroidRuntime:E > ujihp/log_$1.txt
  (adb shell pidof $P || echo MATI) > ujihp/pid_$1.txt
}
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
# 5. Uang asing lewat AI tiruan (USD 100) + perkiraan Rupiah dari internet
jalan uangai 0 --es uji_kamera uang --ez uji_uang true --es uji_ai selalu --ez uji_ai_palsu true; sleep 45; simpanhasil uangai
# 6. Tombol Selesai menutup kamera tanpa mogok
adb shell input swipe 160 600 160 150 300; sleep 1; adb shell input swipe 160 600 160 150 300; sleep 1
tekan "Done"; sleep 3; simpanhasil selesai
exit 0
