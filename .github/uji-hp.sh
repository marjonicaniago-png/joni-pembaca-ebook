#!/bin/bash
# Uji di emulator: buka setiap cara kamera, ambil gambar layar, catatan aplikasi, dan susunan tombol.
mkdir -p ujihp
APK=hasil/JONI-Pembaca-Ebook.apk
P=com.bangjoni.pembacaebook
adb install -r -g "$APK" > ujihp/pasang.txt 2>&1
adb shell pm grant $P android.permission.CAMERA >> ujihp/pasang.txt 2>&1
adb shell pm grant $P android.permission.POST_NOTIFICATIONS >> ujihp/pasang.txt 2>&1
adb shell appops set $P MANAGE_EXTERNAL_STORAGE allow >> ujihp/pasang.txt 2>&1
tekan() {
  # Menekan tombol berdasarkan tulisannya (bahasa Inggris di emulator).
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb pull /sdcard/ui.xml ujihp/ui_tmp.xml > /dev/null 2>&1
  XY=$(python3 - "$1" <<'PY'
import re,sys
s=open('ujihp/ui_tmp.xml',encoding='utf-8').read()
for m in re.finditer(r'<node [^>]*>',s):
    n=m.group(0)
    if sys.argv[1] in n:
        b=re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n)
        if b:
            x1,y1,x2,y2=map(int,b.groups()); print((x1+x2)//2,(y1+y2)//2); break
PY
)
  echo "tekan $1 di $XY" >> ujihp/langkah.txt
  if [ -n "$XY" ]; then adb shell input tap $XY; fi
}
adb logcat -c
adb shell am start -n $P/.MainActivity --ez uji_ocr true >> ujihp/langkah.txt 2>&1
sleep 130
adb logcat -d -s JONIKAMERA:I AndroidRuntime:E > ujihp/log_ocr.txt
for m in saja langsung uang simpan; do
  adb logcat -c
  adb shell am force-stop $P
  adb shell am start -n $P/.MainActivity --es uji_kamera $m >> ujihp/langkah.txt 2>&1
  sleep 25
  if [ "$m" = "saja" ] || [ "$m" = "simpan" ]; then
    sleep 30
  fi
  if [ "$m" = "saja" ]; then
    tekan "Take Photo Now"
    sleep 20
  fi
  adb exec-out screencap -p > ujihp/layar_$m.png
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb pull /sdcard/ui.xml ujihp/ui_$m.xml > /dev/null 2>&1
  adb logcat -d -s JONIKAMERA:I AndroidRuntime:E > ujihp/log_$m.txt
  (adb shell pidof $P || echo MATI) > ujihp/pid_$m.txt
done
# Uji buku: halaman berisi tulisan, foto otomatis, dibacakan, halaman dibalik, disimpan.
for m in saja simpan; do
  adb logcat -c
  adb shell am force-stop $P
  adb shell am start -n $P/.MainActivity --es uji_kamera $m --ez uji_buku true >> ujihp/langkah.txt 2>&1
  sleep 110
  adb exec-out screencap -p > ujihp/layarbuku_$m.png
  adb logcat -d -s JONIKAMERA:I AndroidRuntime:E > ujihp/logbuku_$m.txt
  (adb shell pidof $P || echo MATI) > ujihp/pidbuku_$m.txt
done
adb shell run-as $P find files/kamera > ujihp/berkas_buku.txt 2>&1
adb shell run-as $P sh -c 'cat files/kamera/*/hal_*.txt' >> ujihp/berkas_buku.txt 2>&1
# Tombol Selesai harus menutup kamera tanpa mogok.
adb shell input swipe 160 600 160 150 300
sleep 1
tekan "Done"
sleep 3
adb logcat -d -s JONIKAMERA:I AndroidRuntime:E > ujihp/log_selesai.txt
(adb shell pidof $P || echo MATI) > ujihp/pid_selesai.txt
adb exec-out screencap -p > ujihp/layar_selesai.png
exit 0
