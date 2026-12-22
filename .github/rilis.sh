#!/bin/bash
# Merilis APK yang sudah lolos uji ke saluran pembaruan.
# Pemakaian: bash .github/rilis.sh <uji|rilis> <berkas-catatan.txt>
# Mengambil APK terakhir dari cabang "apk" (universal dan arm64), membuat tambalan dari versi sebelumnya di saluran itu,
# menghitung sidik jari SHA-256, lalu menaruh semuanya beserta versi.json di cabang saluran.
set -e
SALURAN=$1; CATATAN=$(readlink -f "$2")
[ "$SALURAN" = "uji" ] || [ "$SALURAN" = "rilis" ] || { echo "saluran harus uji atau rilis"; exit 1; }
# Di GitHub, URL_DORONG berisi alamat dengan token (folder baru tidak membawa izin dari checkout).
REPO=${URL_DORONG:-$(git config --get remote.origin.url)}
DIR=$(cd "$(dirname "$0")" && pwd)
T=$(mktemp -d)
git clone -q --depth 1 -b apk "$REPO" "$T/apk"
grep -q '^BERHASIL' "$T/apk/status.txt" || { echo "build terakhir tidak berhasil"; exit 1; }
N=$(grep -o 'build [0-9]*' "$T/apk/status.txt" | cut -d' ' -f2)
mkdir -p "$T/lama"
git clone -q --depth 1 -b "$SALURAN" "$REPO" "$T/lama" 2>/dev/null || echo "saluran $SALURAN belum ada isinya"
python3 "$DIR/rilis.py" "$T/apk" "$T/lama" "$T/out" "$N" "$CATATAN"
cd "$T/out"
git init -q; git checkout -q -b "$SALURAN"
git config user.name "Rilis JONI"; git config user.email rilis@joni
git add -A; git commit -qm "Rilis 2.0.$N ke saluran $SALURAN"
git push -qf "$REPO" "$SALURAN"
echo "Dirilis 2.0.$N ke $SALURAN"
