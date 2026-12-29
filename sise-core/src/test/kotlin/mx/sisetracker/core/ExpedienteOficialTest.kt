package mx.sisetracker.core

import java.time.LocalDate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ExpedienteOficialTest {
    private val file = checkNotNull(javaClass.getResourceAsStream("/fixtures/buscador_exportar_1183-2025.xlsx")).use { it.readBytes() }
    private val official = ExpedienteOficial.acuerdos(file)
    private val page = (CasePageParser.parse(Fixtures.load("vercaptura_1183-2025_amparo-indirecto.html")) as CaseLookup.Found).page

    @Test
    fun `reads every acuerdo with its whole text`() {
        assertEquals(5, official.size)
        assertEquals(LocalDate.of(2026, 8, 31), official.first().fechaAuto)
        assertEquals(LocalDate.of(2026, 9, 1), official.first().fechaPublicacion)
        assertEquals("Incidental", official.last().tipoCuaderno)
        assertTrue(official.first().sintesis.endsWith("legales conducentes.\nNotifíquese."))
    }

    @Test
    fun `the text is the sintesis page's, word for word`() {
        val newest = page.acuerdos.single { it.orden == 38 }
        val sintesis = SintesisPageParser.parse(Fixtures.load("veracuerdo_1183-2025_orden38.html"))
        assertEquals(sintesis.text, ExpedienteOficial.sintesisFor(newest.fechaAuto, newest.resumen, official))
    }

    @Test
    fun `every acuerdo of this file is one of the page's`() {
        official.forEach { row -> assertEquals(1, page.acuerdos.count { ExpedienteOficial.isSame(row, it.fechaAuto, it.resumen) }) }
    }

    @Test
    fun `does not guess between acuerdos that start alike`() {
        val date = LocalDate.of(2026, 1, 5)
        val alike = listOf("Agréguese el oficio. Uno.", "Agréguese el oficio. Dos.").map { AcuerdoOficial(date, date, "Principal", it) }
        assertNull(ExpedienteOficial.sintesisFor(date, "Agréguese el oficio. ...", alike))
        assertEquals("Agréguese el oficio. Dos.", ExpedienteOficial.sintesisFor(date, "Agréguese el oficio. D ...", alike))
        // A whole résumé is a whole síntesis, not the start of another.
        assertFalse(ExpedienteOficial.isSame(alike[0], date, "Agréguese el oficio."))
    }

    @Test
    fun `another file has no acuerdos`() {
        assertTrue(ExpedienteOficial.acuerdos("not a workbook".toByteArray()).isEmpty())
    }
}
