package com.bangjoni.pembacaebook

import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Menyimpan isi buku ke berbagai format. Semua dibuat langsung di HP tanpa pustaka luar.
// PDF dibuat terpisah di EksporPdf.kt karena memakai alat gambar Android.
object Ekspor {
    class Format(val kode: String, val ekstensi: String, val mime: String)

    val TXT = Format("txt", "txt", "text/plain")
    val DOCX = Format("docx", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
    val PDF = Format("pdf", "pdf", "application/pdf")
    val HTML = Format("html", "html", "text/html")
    val EPUB = Format("epub", "epub", "application/epub+zip")
    val RTF = Format("rtf", "rtf", "application/rtf")
    val SEMUA = listOf(TXT, DOCX, PDF, HTML, EPUB, RTF)

    // Bagian buku yang disimpan: baris-baris dan judul bab yang jatuh di dalamnya (nomor baris relatif).
    class Bagian(val judul: String, val baris: List<String>, val bab: List<Bab>, val bahasa: String)

    fun potong(judul: String, isi: Isi, r: IntRange, bahasa: String): Bagian {
        val baris = isi.baris.subList(r.first, r.last + 1)
        val bab = isi.bab.filter { it.baris in r }.map { Bab(it.baris - r.first, it.judul) }
        return Bagian(judul, baris, bab, bahasa)
    }

    // Baris yang sebagian besar hurufnya Arab ditulis dari kanan ke kiri.
    fun kananKeKiri(s: String): Boolean {
        var arab = 0
        var lain = 0
        for (c in s) {
            if (!c.isLetter()) continue
            val b = Character.UnicodeBlock.of(c)
            if (b == Character.UnicodeBlock.ARABIC || b == Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_A ||
                b == Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_B || b == Character.UnicodeBlock.ARABIC_SUPPLEMENT ||
                b == Character.UnicodeBlock.HEBREW
            ) arab++ else lain++
        }
        return arab > lain
    }

    fun xml(s: String): String {
        val sb = StringBuilder(s.length + 16)
        for (c in s) {
            when (c) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                else -> if (c.code < 0x20 && c != '\t') sb.append(' ') else sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun judulBabDi(b: Bagian): Set<Int> = b.bab.map { it.baris }.toSet()

    fun buat(f: Format, b: Bagian): ByteArray = when (f.kode) {
        "docx" -> docx(b)
        "html" -> html(b).toByteArray(Charsets.UTF_8)
        "epub" -> epub(b)
        "rtf" -> rtf(b).toByteArray(Charsets.US_ASCII)
        else -> b.baris.joinToString("\n").toByteArray(Charsets.UTF_8)
    }

    // ---------- HTML ----------

    fun html(b: Bagian): String {
        val judulBab = judulBabDi(b)
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html>\n<html lang=\"").append(xml(b.bahasa)).append("\">\n<head>\n<meta charset=\"utf-8\">\n")
        sb.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n<title>").append(xml(b.judul)).append("</title>\n")
        sb.append("<style>body{font-family:sans-serif;line-height:1.7;max-width:46em;margin:auto;padding:1em}")
        sb.append("p[dir=rtl]{font-size:1.3em;text-align:right}</style>\n</head>\n<body>\n")
        sb.append("<h1>").append(xml(b.judul)).append("</h1>\n")
        for ((i, s) in b.baris.withIndex()) {
            val rtl = kananKeKiri(s)
            val tag = if (i in judulBab) "h2" else "p"
            sb.append('<').append(tag).append(" dir=\"").append(if (rtl) "rtl" else "auto").append("\">")
                .append(xml(s)).append("</").append(tag).append(">\n")
        }
        sb.append("</body>\n</html>\n")
        return sb.toString()
    }

    // ---------- RTF ----------

    fun rtf(b: Bagian): String {
        val judulBab = judulBabDi(b)
        val sb = StringBuilder()
        sb.append("{\\rtf1\\ansi\\ansicpg1252\\deff0\\uc1{\\fonttbl{\\f0\\fnil Arial;}}\n")
        sb.append("{\\b\\fs32 ").append(rtfTeks(b.judul)).append("\\par}\n\\par\n")
        for ((i, s) in b.baris.withIndex()) {
            val rtl = kananKeKiri(s)
            sb.append("\\pard").append(if (rtl) "\\rtlpar\\qr" else "\\ltrpar\\ql").append("\\sa120 ")
            if (i in judulBab) sb.append("{\\b\\fs28 ").append(rtfTeks(s)).append("}") else sb.append("\\fs24 ").append(rtfTeks(s))
            sb.append("\\par\n")
        }
        sb.append("}\n")
        return sb.toString()
    }

    fun rtfTeks(s: String): String {
        val sb = StringBuilder()
        for (c in s) {
            when {
                c == '\\' || c == '{' || c == '}' -> sb.append('\\').append(c)
                c == '\t' -> sb.append("\\tab ")
                c.code in 0x20..0x7e -> sb.append(c)
                c.code < 0x20 -> sb.append(' ')
                // Huruf di luar ASCII ditulis sebagai kode Unicode, dengan "?" sebagai pengganti untuk pembaca lama.
                else -> sb.append("\\u").append(c.code.toShort().toInt()).append('?')
            }
        }
        return sb.toString()
    }

    // ---------- Word (DOCX) ----------

    private fun zipTeks(z: ZipOutputStream, nama: String, isi: String) {
        z.putNextEntry(ZipEntry(nama))
        z.write(isi.toByteArray(Charsets.UTF_8))
        z.closeEntry()
    }

    fun docx(b: Bagian): ByteArray {
        val judulBab = judulBabDi(b)
        val keluar = ByteArrayOutputStream()
        ZipOutputStream(keluar).use { z ->
            zipTeks(z, "[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/><Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/></Types>""")
            zipTeks(z, "_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/></Relationships>""")
            zipTeks(z, "word/_rels/document.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            zipTeks(z, "docProps/core.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>${xml(b.judul)}</dc:title><dc:creator>JONI Pembaca Ebook</dc:creator></cp:coreProperties>""")
            zipTeks(z, "word/styles.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Arial" w:hAnsi="Arial" w:cs="Arial"/><w:sz w:val="24"/><w:szCs w:val="28"/><w:lang w:val="${xml(b.bahasa)}" w:bidi="ar-SA"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after="120" w:line="300" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults><w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style><w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:basedOn w:val="Normal"/><w:pPr><w:outlineLvl w:val="0"/></w:pPr><w:rPr><w:b/><w:sz w:val="36"/></w:rPr></w:style><w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:pPr><w:keepNext/><w:spacing w:before="240"/><w:outlineLvl w:val="1"/></w:pPr><w:rPr><w:b/><w:sz w:val="30"/></w:rPr></w:style></w:styles>""")
            val sb = StringBuilder()
            sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")
            fun paragraf(s: String, gaya: String?) {
                val rtl = kananKeKiri(s)
                sb.append("<w:p><w:pPr>")
                if (gaya != null) sb.append("<w:pStyle w:val=\"").append(gaya).append("\"/>")
                if (rtl) sb.append("<w:bidi/><w:jc w:val=\"right\"/>")
                sb.append("</w:pPr><w:r>")
                if (rtl) sb.append("<w:rPr><w:rtl/><w:sz w:val=\"30\"/><w:szCs w:val=\"32\"/></w:rPr>")
                sb.append("<w:t xml:space=\"preserve\">").append(xml(s)).append("</w:t></w:r></w:p>")
            }
            paragraf(b.judul, "Title")
            for ((i, s) in b.baris.withIndex()) paragraf(s, if (i in judulBab) "Heading1" else null)
            sb.append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>")
            zipTeks(z, "word/document.xml", sb.toString())
        }
        return keluar.toByteArray()
    }

    // ---------- EPUB 3 ----------

    fun epub(b: Bagian): ByteArray {
        // Satu berkas XHTML per bab supaya daftar isi di aplikasi pembaca ebook bisa dipakai.
        val awal = (listOf(0) + b.bab.map { it.baris }.filter { it > 0 }).distinct().sorted()
        val bagian = awal.mapIndexed { k, a ->
            val akhir = if (k + 1 < awal.size) awal[k + 1] else b.baris.size
            val judul = b.bab.firstOrNull { it.baris == a }?.judul ?: b.judul
            Triple(judul, a, akhir)
        }.filter { it.second < it.third || b.baris.isEmpty() }
        val id = "urn:uuid:" + UUID.nameUUIDFromBytes((b.judul + b.baris.size).toByteArray())
        val keluar = ByteArrayOutputStream()
        ZipOutputStream(keluar).use { z ->
            // "mimetype" wajib di depan dan tidak dimampatkan.
            val mt = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            val e = ZipEntry("mimetype")
            e.method = ZipEntry.STORED
            e.size = mt.size.toLong()
            e.compressedSize = mt.size.toLong()
            e.crc = CRC32().apply { update(mt) }.value
            z.putNextEntry(e)
            z.write(mt)
            z.closeEntry()
            zipTeks(z, "META-INF/container.xml", """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            val manifest = StringBuilder()
            val spine = StringBuilder()
            val nav = StringBuilder()
            for ((k, x) in bagian.withIndex()) {
                val nama = "bab%03d.xhtml".format(k + 1)
                manifest.append("<item id=\"b").append(k + 1).append("\" href=\"").append(nama).append("\" media-type=\"application/xhtml+xml\"/>")
                spine.append("<itemref idref=\"b").append(k + 1).append("\"/>")
                nav.append("<li><a href=\"").append(nama).append("\">").append(xml(x.first)).append("</a></li>")
                val h = StringBuilder()
                h.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!DOCTYPE html>\n<html xmlns=\"http://www.w3.org/1999/xhtml\" lang=\"")
                    .append(xml(b.bahasa)).append("\"><head><meta charset=\"utf-8\"/><title>").append(xml(x.first)).append("</title></head><body>")
                if (k == 0) h.append("<h1>").append(xml(b.judul)).append("</h1>")
                for (i in x.second until x.third) {
                    val s = b.baris[i]
                    val tag = if (b.bab.any { it.baris == i }) "h2" else "p"
                    h.append('<').append(tag).append(" dir=\"").append(if (kananKeKiri(s)) "rtl" else "auto").append("\">")
                        .append(xml(s)).append("</").append(tag).append('>')
                }
                h.append("</body></html>")
                zipTeks(z, "OEBPS/$nama", h.toString())
            }
            zipTeks(z, "OEBPS/nav.xhtml", """<?xml version="1.0" encoding="utf-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><meta charset="utf-8"/><title>${xml(b.judul)}</title></head><body><nav epub:type="toc"><ol>$nav</ol></nav></body></html>""")
            zipTeks(z, "OEBPS/content.opf", """<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">$id</dc:identifier><dc:title>${xml(b.judul)}</dc:title><dc:language>${xml(b.bahasa)}</dc:language><meta property="dcterms:modified">2026-01-01T00:00:00Z</meta></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>$manifest</manifest><spine>$spine</spine></package>""")
        }
        return keluar.toByteArray()
    }
}
