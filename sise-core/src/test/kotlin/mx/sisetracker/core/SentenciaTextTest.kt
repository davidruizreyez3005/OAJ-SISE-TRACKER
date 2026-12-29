package mx.sisetracker.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SentenciaTextTest {
    /** Lines 20 points apart from x 100 to 500, unless said otherwise. */
    private fun page(vararg lines: PdfLine) = lines.mapIndexed { i, line -> if (line.y == 0f) line.copy(y = 100f + i * 20) else line }

    private fun full(text: String) = PdfLine(text, 100f, 500f, 0f)

    private fun indented(text: String) = PdfLine(text, 130f, 500f, 0f)

    private fun last(text: String) = PdfLine(text, 100f, 300f, 0f)

    @Test
    fun `lines are joined into paragraphs by indent and short last line`() {
        val pages = listOf(
            page(
                indented("El quejoso planteó que el acto reclamado"),
                full("vulnera los derechos de legalidad y"),
                last("seguridad jurídica."),
                indented("Es fundado el concepto de violación,"),
                full("como se explica enseguida."),
            ),
        )
        assertEquals(
            listOf(
                "El quejoso planteó que el acto reclamado vulnera los derechos de legalidad y seguridad jurídica.",
                "Es fundado el concepto de violación, como se explica enseguida.",
            ),
            SentenciaText.paragraphs(pages).single(),
        )
    }

    @Test
    fun `a quoted block is its own paragraph and the text goes on after it`() {
        val pages = listOf(
            page(
                full("Al respecto, la tesis citada señala lo que"),
                full("a continuación se transcribe en su parte útil"),
                PdfLine("EXTRADICIÓN. El acuerdo que la concede debe", 160f, 500f, 0f),
                PdfLine("estar fundado y motivado conforme al tratado", 160f, 500f, 0f),
                PdfLine("aplicable entre ambos Estados, en su texto", 160f, 500f, 0f),
                full("De lo anterior se sigue que la autoridad debe"),
                last("fundar su determinación."),
            ),
        )
        assertEquals(3, SentenciaText.paragraphs(pages).single().size)
        assertEquals("De lo anterior se sigue que la autoridad debe fundar su determinación.", SentenciaText.paragraphs(pages).single().last())
    }

    @Test
    fun `a ragged line goes on, and one-line paragraphs stay apart`() {
        val pages = listOf(
            page(
                indented("Se admitió la demanda como el juicio de amparo y se"),
                PdfLine("radicó con el número que le correspondió; se", 100f, 420f, 0f),
                full("solicitó el informe justificado a la autoridad"),
                last("responsable."),
                PdfLine("Por tanto, los actos reclamados están probados.", 130f, 480f, 0f),
                PdfLine("Cuarto. Improcedencia del juicio.", 130f, 350f, 0f),
                indented("Las partes no hicieron valer causas de"),
                last("improcedencia."),
            ),
        )
        assertEquals(
            listOf(
                "Se admitió la demanda como el juicio de amparo y se radicó con el número que le correspondió; se " +
                    "solicitó el informe justificado a la autoridad responsable.",
                "Por tanto, los actos reclamados están probados.",
                "Cuarto. Improcedencia del juicio.",
                "Las partes no hicieron valer causas de improcedencia.",
            ),
            SentenciaText.paragraphs(pages).single(),
        )
    }

    @Test
    fun `headers, stamps, signature codes and page numbers are left out`() {
        val pages = (1..4).map { n ->
            page(
                full("Indirecto penal: *********"),
                full("Quejoso: ******* *******, hoja $n"),
                full("PJF - Versión Pública"),
                last("Considerando número ${"abcd"[n - 1]}."),
                full("706a6620636a66330000000000000000000190fb"),
                full("19/05/29 15:26:05"),
                full("$n"),
            )
        }
        assertEquals(
            listOf("a", "b", "c", "d").map { listOf("Considerando número $it.") },
            SentenciaText.paragraphs(pages),
        )
    }

    @Test
    fun `a number alone on its line stays in a quoted source`() {
        val pages = listOf(page(full("Libro 50, Junio de 2025, Tomo II, Volumen 1, página"), PdfLine("15", 100f, 112f, 0f), last("Tipo: Jurisprudencia."), full("7")))
        assertEquals(
            listOf("Libro 50, Junio de 2025, Tomo II, Volumen 1, página 15", "Tipo: Jurisprudencia."),
            SentenciaText.paragraphs(pages).single(),
        )
    }

    @Test
    fun `a short document keeps repeated lines, and an empty page stays empty`() {
        val pages = listOf(page(last("Notifíquese.")), emptyList(), page(last("Notifíquese.")))
        assertEquals(listOf(listOf("Notifíquese."), emptyList(), listOf("Notifíquese.")), SentenciaText.paragraphs(pages))
    }

    @Test
    fun `a word document gives its paragraphs`() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
            <w:body><w:p><w:r><w:t xml:space="preserve">Único. </w:t></w:r><w:r><w:t>La Justicia de la Unión</w:t><w:tab/><w:t>ampara &amp; protege.</w:t></w:r></w:p>
            <w:p/><w:p><w:r><w:t>Notifíquese.</w:t></w:r></w:p></w:body></w:document>"""
        val docx = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("[Content_Types].xml"))
                zip.putNextEntry(ZipEntry("word/document.xml"))
                zip.write(xml.toByteArray())
            }
        }.toByteArray()
        assertEquals(
            listOf("Único. La Justicia de la Unión ampara & protege.", "Notifíquese."),
            DocxText.paragraphs(ByteArrayInputStream(docx)),
        )
        assertEquals(emptyList<String>(), DocxText.paragraphs(ByteArrayInputStream("no es zip".toByteArray())))
    }

    @Test
    fun `a citation has the organo, the asunto, the date and the page`() {
        val reference = SentenciaCita.reference(
            "Juzgado Sexto de Distrito en Materia Penal en la Ciudad de México",
            "Amparo Indirecto",
            "1183/2025",
            LocalDate.of(2026, 6, 12),
        )
        assertEquals(
            "Juzgado Sexto de Distrito en Materia Penal en la Ciudad de México, amparo indirecto 1183/2025, sentencia de 12 de junio de 2026",
            reference,
        )
        assertEquals("«Texto exacto.» ($reference, p. 14 de la versión pública).", SentenciaCita.quote("Texto exacto.", reference, 14))
        assertEquals("«Texto.» (Pleno, sentencia de 1 de enero de 2020).", SentenciaCita.quote("Texto.", "Pleno, sentencia de 1 de enero de 2020", null))
    }
}
