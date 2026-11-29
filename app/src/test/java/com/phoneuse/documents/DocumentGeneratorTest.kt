package com.phoneuse.documents

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipInputStream

class DocumentGeneratorTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun markdownAddsTitleAndHtmlEscapesContent() {
        val md = DocumentGenerator.markdown("Relatório", "Achados <reais>")
        assertTrue(md.startsWith("# Relatório"))
        val html = DocumentGenerator.html("T & C", "# Achados\nTexto <seguro>")
        assertTrue(html.contains("T &amp; C"))
        assertTrue(html.contains("Texto &lt;seguro&gt;"))
    }

    @Test fun docxIsValidZipPackageWithEscapedText() {
        val out = File(tmp.root, "report.docx")
        DocumentGenerator.write(DocumentGenerator.Format.DOCX, "Relatório", "# Título\nConteúdo <real>", out)
        val names = mutableListOf<String>()
        var documentXml = ""
        ZipInputStream(out.inputStream()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                names += e.name
                if (e.name == "word/document.xml") documentXml = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertTrue("[Content_Types].xml" in names)
        assertTrue("_rels/.rels" in names)
        assertTrue("word/document.xml" in names)
        assertTrue(documentXml.contains("Conteúdo &lt;real&gt;"))
    }

    @Test fun filenamesAreSafeAndFormatParsingIsCaseInsensitive() {
        assertEquals(DocumentGenerator.Format.PDF, DocumentGenerator.Format.parse("pdf"))
        assertTrue(DocumentGenerator.safeFileName("../Relatório Final!").endsWith("relatório-final"))
    }
}
