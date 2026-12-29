package mx.sisetracker.data.sentencias

import android.util.Base64
import java.time.LocalDate
import mx.sisetracker.testing.Fixtures
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The official page's answers, as its script passes them on. */
@RunWith(RobolectricTestRunner::class)
class BuscadorSessionTest {
    private val session = BuscadorSession()
    private val link = "https://sise.cjf.gob.mx/SVP/word1.aspx?arch=0767000040612904025.pdf&sec=*******_*******_******&svp=1"

    private fun say(kind: String, data: String) = session.onMessage("""{"kind":"$kind","data":$data}""")

    private fun pick(neun: String = "40612904", orden: String = "32") =
        say("elegida", """{"Neun":"$neun","SintesisOrden":"$orden","NumeroOrden":"24"}""")

    private fun open() = say("documento", Fixtures.load("buscador_sentencia.json"))

    @Test
    fun `a sentencia opened from the results has their data`() {
        assertNull(say("resultados", Fixtures.load("buscador_buscar.json")))
        assertNull(pick())

        assertEquals(
            FoundSentencia(
                neun = "40612904",
                sintesisOrden = 32,
                expediente = "1183/2025",
                organoName = "Juzgado Sexto de Distrito en Materia Penal en la Ciudad de México",
                tipoAsunto = "Amparo Indirecto",
                materia = "Penal",
                circuito = "PRIMER CIRCUITO",
                fecha = LocalDate.of(2026, 6, 12),
                tema = "Se concede el amparo respecto del acuerdo que concede la extradición internacional del quejoso a los " +
                    "Estados Unidos de América.",
                sintesis = "Único. La Justicia de la Unión ampara y protege al quejoso.",
                document = SentenciaSource.Link(link),
            ),
            open(),
        )
    }

    @Test
    fun `one opened from the case's own page has the case's data`() {
        say("expediente", Fixtures.load("buscador_registro_info_1183-2025.json"))
        say("resoluciones", Fixtures.load("buscador_lista_resoluciones_1183-2025.json"))
        pick()

        val found = open() as FoundSentencia
        assertEquals("1183/2025", found.expediente)
        assertEquals("Amparo Indirecto", found.tipoAsunto)
        assertEquals(LocalDate.of(2026, 6, 12), found.fecha)
        assertTrue(found.tema.startsWith("Se concede el amparo"))
    }

    @Test
    fun `with several sentencias it gives no date rather than another one's`() {
        say("expediente", Fixtures.load("buscador_registro_info_1183-2025.json"))
        val row = """{"Asunto":40612904,"FechaIngreso":"12-06-2026","Tema":"%s","SintesisOrden":%d,"NumeroOrden":1}"""
        say("resoluciones", """{"data":{"tabla":{"datosTabla":[${row.format("Uno", 32)},${row.format("Dos", 40)}]}}}""")
        pick(orden = "40")

        val found = open() as FoundSentencia
        assertNull(found.fecha)
        assertEquals("Dos", found.tema)
    }

    @Test
    fun `nothing is offered for a document it can't identify or fetch safely`() {
        assertNull(open())
        say("resultados", Fixtures.load("buscador_buscar.json"))
        pick()
        assertNull(say("documento", """{"data":{"idResultado":2,"sURLVesionPublica":"https://otro.example/a.pdf"}}"""))
        assertNull(say("documento", """{"data":{"idResultado":0,"sURLVesionPublica":null,"fileBase64":null}}"""))
        assertNull(session.onMessage("no es json"))
        assertNull(say("otra", "{}"))
    }

    @Test
    fun `a document the page got as a file is kept`() {
        say("resultados", Fixtures.load("buscador_buscar.json"))
        pick()
        val file = Base64.encodeToString("%PDF-1.7".toByteArray(), Base64.NO_WRAP)
        val found = say("documento", """{"data":{"idResultado":1,"fileExtension":1,"fileBase64":"$file"}}""") as FoundSentencia
        assertArrayEquals("%PDF-1.7".toByteArray(), (found.document as SentenciaSource.File).bytes)
    }

    @Test
    fun `the case's Excel file comes with its expediente, a list of results without one`() {
        say("expediente", Fixtures.load("buscador_registro_info_1183-2025.json"))
        val excel = Fixtures.bytes(Fixtures.EXPORT_1183)
        val base64 = Base64.encodeToString(excel, Base64.NO_WRAP)

        val export = say("archivo", """{"Neun":"40612904","base64":"$base64"}""") as ExportedFile
        assertEquals("40612904", export.neun)
        assertEquals("1183/2025", export.expediente)
        assertArrayEquals(excel, export.bytes)
        assertNull((say("archivo", """{"base64":"$base64"}""") as ExportedFile).neun)
        // An error page isn't a file.
        assertNull(say("archivo", """{"Neun":"40612904","base64":"${Base64.encodeToString("<html>".toByteArray(), Base64.NO_WRAP)}"}"""))
    }

    @Test
    fun `the page's script never touches the sign-in's headers or answer`() {
        listOf("setRequestHeader", "getResponseHeader", "localStorage", "Authorization", "token", "grecaptcha", "fetch(").forEach {
            assertFalse(it, Buscador.SCRIPT.contains(it, ignoreCase = true))
        }
        assertTrue(Buscador.isAnalytics("www.google-analytics.com"))
        assertFalse(Buscador.isAnalytics("apisise.cjf.gob.mx"))
        assertFalse(Buscador.isAnalytics(null))
    }
}
