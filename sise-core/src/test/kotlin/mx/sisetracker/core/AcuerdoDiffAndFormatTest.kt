package mx.sisetracker.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AcuerdoDiffAndFormatTest {
    private val page = parseFound(Fixtures.load("vercaptura_1183-2025_amparo-indirecto.html"))

    @Test
    fun `new acuerdos are a set difference on orden`() {
        val stored = page.acuerdos.map { it.orden }.toSet() - setOf(37, 38)

        assertEquals(listOf(37, 38), AcuerdoDiff.newAcuerdos(stored, page.acuerdos).map { it.orden })
    }

    @Test
    fun `a late acuerdo filling a gap counts as new even below the highest orden`() {
        // Orden 3 never appeared on this page; pretend it was published late.
        val late = page.acuerdos.first().let { it.copy(link = it.link.copy(orden = 3)) }
        val stored = page.acuerdos.map { it.orden }.toSet()

        assertEquals(listOf(3), AcuerdoDiff.newAcuerdos(stored, page.acuerdos + late).map { it.orden })
    }

    @Test
    fun `nothing is new when every orden is stored`() {
        assertTrue(AcuerdoDiff.newAcuerdos(page.acuerdos.map { it.orden }.toSet(), page.acuerdos).isEmpty())
    }

    @Test
    fun `headings in the 21,507-character sintesis`() {
        val text = SintesisPageParser.parse(Fixtures.load("veracuerdo_1068-2025_orden1.html")).text

        assertEquals(
            listOf(
                "CUMPLIMIENTO AL ACUERDO GENERAL 12/2020.",
                "SUSPENSIÓN DE PLANO",
                "EXHORTOS.",
                "HABILITACIÓN.",
                "DOMICILIO Y AUTORIZADOS.",
                "AUTORIZACIÓN DE COPIAS",
            ),
            text.lines().filter(SintesisFormat::isHeading),
        )
    }

    @Test
    fun `ordinary lines are not headings`() {
        assertFalse(SintesisFormat.isHeading("Tribunal colegiado acusa recibo"))
        assertFalse(SintesisFormat.isHeading("[.]"))
        assertFalse(SintesisFormat.isHeading(""))
        assertTrue(SintesisFormat.isHeading("  EXHORTOS. "))
    }

    @Test
    fun `a preview leaves out a first line that is only place and date`() {
        val previews = page.acuerdos.associate { it.orden to SintesisFormat.preview(it.resumen) }

        assertTrue(previews.getValue(38).startsWith("Tribunal colegiado acusa recibo"), previews.getValue(38))
        assertTrue(previews.values.none { it.isBlank() })
        // Every other line of the résumé is still there, in order.
        page.acuerdos.forEach { acuerdo ->
            val lines = acuerdo.resumen.lines().map { it.trim() }.filter { it.isNotEmpty() }
            assertTrue(previews.getValue(acuerdo.orden) in listOf(lines, lines.drop(1)).map { it.joinToString("\n") })
        }
    }

    @Test
    fun `a preview keeps a text that only starts with a place and date`() {
        val text = "Ciudad de México, uno de julio de dos mil veintiséis. Agréguese el oficio."
        assertEquals(text, SintesisFormat.preview(text))
        assertEquals("Ciudad de México, uno de julio de dos mil veintiséis.", SintesisFormat.preview("Ciudad de México, uno de julio de dos mil veintiséis."))
    }

    @Test
    fun `a preview's title is its short first line`() {
        val preview = SintesisFormat.preview(page.acuerdos.single { it.orden == 38 }.resumen)
        assertEquals("Tribunal colegiado acusa recibo", preview.take(SintesisFormat.titleLength(preview)))
        assertEquals(0, SintesisFormat.titleLength("Único. Se declara sin materia la suspensión definitiva solicitada."))
        assertEquals(0, SintesisFormat.titleLength("Agréguese.\nNotifíquese."))
        assertEquals(0, SintesisFormat.titleLength(""))
    }
}
