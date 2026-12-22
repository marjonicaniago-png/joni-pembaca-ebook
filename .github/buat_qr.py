# Membuat gambar kode QR untuk uji di emulator: QRIS contoh (dengan CRC benar) dan tautan.
import sys, qrcode
def crc16(s):
    c = 0xFFFF
    for b in s.encode():
        c ^= b << 8
        for _ in range(8):
            c = ((c << 1) ^ 0x1021) if c & 0x8000 else (c << 1)
            c &= 0xFFFF
    return c
def tlv(t, v): return t + "%02d" % len(v) + v
q = (tlv("00","01") + tlv("01","11") + tlv("26", tlv("00","ID.CO.GOPAY.WWW") + tlv("01","936009140000000000")) +
     tlv("51", tlv("00","ID.CO.QRIS.WWW") + tlv("02","ID1020000000000")) + tlv("52","5812") + tlv("53","360") +
     tlv("58","ID") + tlv("59","PELITA MASSAGE") + tlv("60","PEKANBARU") + tlv("61","28111") + "6304")
q += "%04X" % crc16(q)
out = sys.argv[1]
for nama, isi in [("qris", q), ("tautan", "https://github.com/marjonicaniago-png")]:
    img = qrcode.make(isi, box_size=8, border=6)
    img.save(out + "/" + nama + ".png")
print("QRIS uji:", q)
