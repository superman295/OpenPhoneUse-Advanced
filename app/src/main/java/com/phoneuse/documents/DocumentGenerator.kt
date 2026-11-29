package com.phoneuse.documents

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Real document writer for Markdown, HTML, minimal DOCX and simple text PDF. */
object DocumentGenerator {
    enum class Format(val extension: String) {
        MARKDOWN("md"), HTML("html"), DOCX("docx"), PDF("pdf");

        companion object {
            fun parse(value: String): Format = entries.firstOrNull { it.name.equals(value, true) || it.extension.equals(value, true) }
                ?: throw IllegalArgumentException("format must be markdown, html, docx, or pdf")
        }
    }

    fun write(format: Format, title: String, content: String, output: File): File {
        require(title.isNotBlank()) { "title is required" }
        require(content.isNotBlank()) { "content is required" }
        output.parentFile?.mkdirs()
        when (format) {
            Format.MARKDOWN -> output.writeText(markdown(title, content), Charsets.UTF_8)
            Format.HTML -> output.writeText(html(title, content), Charsets.UTF_8)
            Format.DOCX -> writeDocx(output, title, content)
            Format.PDF -> writePdf(output, title, content)
        }
        return output
    }

    fun markdown(title: String, content: String): String =
        if (content.trimStart().startsWith("#")) content.trim() + "\n" else "# ${title.trim()}\n\n${content.trim()}\n"

    fun html(title: String, content: String): String {
        val body = content.trim().lines().joinToString("\n") { line ->
            when {
                line.startsWith("### ") -> "<h3>${esc(line.removePrefix("### "))}</h3>"
                line.startsWith("## ") -> "<h2>${esc(line.removePrefix("## "))}</h2>"
                line.startsWith("# ") -> "<h1>${esc(line.removePrefix("# "))}</h1>"
                line.isBlank() -> ""
                else -> "<p>${esc(line)}</p>"
            }
        }
        return """<!doctype html>
<html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${esc(title)}</title>
<style>body{font-family:sans-serif;max-width:820px;margin:32px auto;padding:0 16px;line-height:1.55}h1,h2,h3{line-height:1.25}</style></head>
<body><h1>${esc(title)}</h1>
$body
</body></html>
"""
    }

    fun writeDocx(output: File, title: String, content: String) {
        ZipOutputStream(output.outputStream().buffered()).use { zip ->
            fun entry(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            entry("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
            entry("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
            entry("word/document.xml", docxDocument(title, content))
        }
    }

    fun docxDocument(title: String, content: String): String {
        fun para(text: String, style: String? = null): String {
            val pPr = style?.let { "<w:pPr><w:pStyle w:val=\"$it\"/></w:pPr>" }.orEmpty()
            return "<w:p>$pPr<w:r><w:t xml:space=\"preserve\">${esc(text)}</w:t></w:r></w:p>"
        }
        val paragraphs = buildString {
            append(para(title, "Title"))
            content.trim().lines().forEach { line ->
                when {
                    line.startsWith("# ") -> append(para(line.removePrefix("# "), "Heading1"))
                    line.startsWith("## ") -> append(para(line.removePrefix("## "), "Heading2"))
                    else -> append(para(line))
                }
            }
        }
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$paragraphs<w:sectPr/></w:body></w:document>"""
    }

    fun writePdf(output: File, title: String, content: String) {
        val doc = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11f
            typeface = Typeface.DEFAULT
        }
        val titlePaint = Paint(paint).apply {
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
        }
        val width = 595
        val height = 842
        val margin = 48f
        val lineHeight = 16
        val lines = ArrayList<String>()
        lines += title
        lines += ""
        content.trim().lines().forEach { raw ->
            if (raw.isBlank()) {
                lines += ""
            } else {
                var rest = raw.removePrefix("### ").removePrefix("## ").removePrefix("# ")
                while (rest.isNotEmpty()) {
                    val count = paint.breakText(rest, true, width - margin * 2, null)
                    if (count <= 0) break
                    lines += rest.take(count)
                    rest = rest.drop(count).trimStart()
                }
            }
        }
        var pageNo = 1
        var index = 0
        while (index < lines.size) {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(width, height, pageNo).create())
            var y = 68f
            while (index < lines.size && y < height - margin) {
                val line = lines[index]
                page.canvas.drawText(line, margin, y, if (pageNo == 1 && index == 0) titlePaint else paint)
                y += if (pageNo == 1 && index == 0) 26 else lineHeight
                index++
            }
            doc.finishPage(page)
            pageNo++
        }
        output.outputStream().buffered().use { doc.writeTo(it) }
        doc.close()
    }

    fun safeFileName(title: String): String = title.lowercase()
        .replace(Regex("""[^a-z0-9\p{IsLatin}]+"""), "-")
        .trim('-')
        .ifBlank { "document" }
        .take(60)

    private fun esc(text: String): String = buildString(text.length) {
        text.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }
}
