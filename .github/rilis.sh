#!/bin/bash
# Merilis APK yang sudah lolos uji ke saluran pembaruan.
# Pemakaian: bash .github/rilis.sh <uji|rilis> <berkas-catatan.txt>
# Mengambil APK terakhir dari cabang "apk", menghitung sidik jari SHA-256, lalu menaruh APK + versi.json di cabang saluran.
set -e
SALURAN=$1; CATATAN=$2
[ "$SALURAN" = "uji" ] || [ "$SALURAN" = "rilis" ] || { echo "saluran harus uji atau rilis"; exit 1; }
REPO=$(git config --get remote.origin.url)
T=$(mktemp -d)
git clone -q --depth 1 -b apk "$REPO" "$T/apk"
grep -q '^BERHASIL' "$T/apk/status.txt" || { echo "build terakhir tidak berhasil"; exit 1; }
N=$(grep -o 'build [0-9]*' "$T/apk/status.txt" | cut -d' ' -f2)
SHA=$(sha256sum "$T/apk/JONI-Pembaca-Ebook.apk" | cut -d' ' -f1)
mkdir "$T/out" && cp "$T/apk/JONI-Pembaca-Ebook.apk" "$T/out/"
python3 - "$N" "$SHA" "$CATATAN" "$T/out/versi.json" <<'PY'
import json,sys
n,sha,cat,out=sys.argv[1:]
json.dump({"versionCode":int(n),"versionName":"2.0."+n,"sha256":sha,"catatan":open(cat,encoding='utf-8').read().strip(),"apk":"JONI-Pembaca-Ebook.apk"},open(out,'w',encoding='utf-8'),ensure_ascii=False,indent=1)
PY
cd "$T/out"
git init -q; git checkout -q -b "$SALURAN"
git config user.name "Rilis JONI"; git config user.email rilis@joni
git add -A; git commit -qm "Rilis 2.0.$N ke saluran $SALURAN"
git push -qf "$REPO" "$SALURAN"
echo "Dirilis 2.0.$N ke $SALURAN, sha256 $SHA"
