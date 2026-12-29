package mx.sisetracker.data.sentencias

import android.util.Base64
import java.time.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import mx.sisetracker.core.SiseDates
import mx.sisetracker.core.SiseParseException
import mx.sisetracker.core.SiseUrls

/** The portal's "Buscador de Sentencias" (https://ejusticia.cjf.gob.mx/BuscadorSISE/). */
object Buscador {
    const val ORIGIN = "https://ejusticia.cjf.gob.mx"
    const val HOST = "ejusticia.cjf.gob.mx"
    const val URL = "$ORIGIN/BuscadorSISE/#/BusqExpediente"

    /** Its page for one case. */
    fun caseUrl(neun: String): String = "$ORIGIN/BuscadorSISE/#/Detalle/$neun"

    /** The object the page's script reports to (see [SCRIPT]). */
    const val LISTENER = "acuerdario"

    /** Its visitor counter: not needed, and nobody else's business. */
    fun isAnalytics(host: String?): Boolean =
        host != null && ANALYTICS_HOSTS.any { host == it || host.endsWith(".$it") }

    private val ANALYTICS_HOSTS = listOf("googletagmanager.com", "google-analytics.com", "analytics.google.com")

    /**
     * Runs in the official page before its own code, and passes the app a copy
     * of what the page receives when the user asks for it: search results, a
     * case's data and its sentencias, the sentencia they open (and which one
     * they tapped), and the Excel files they export.
     *
     * It makes no request of its own and changes none. The page signs itself
     * in with its own credential: this never reads headers, the sign-in's
     * answer or any token. From the sign-in's body, only which sentencia it's for.
     */
    val SCRIPT = """
        (function () {
          var app = window.$LISTENER;
          if (!app || window.__acuerdario) return;
          window.__acuerdario = true;
          var kinds = [
            ['/bss/por-sentencia/buscar/', 'resultados'],
            ['/bss/por-numero-expediente/registro-info/', 'expediente'],
            ['/bss/por-numero-expediente/lista-resoluciones/', 'resoluciones'],
            ['/wsSentenceFinder/api/Sentencia', 'documento']
          ];
          function say(kind, data) { app.postMessage(JSON.stringify({ kind: kind, data: data })); }
          var proto = XMLHttpRequest.prototype, open = proto.open, send = proto.send;
          proto.open = function (method, url) {
            this.__acuerdarioUrl = String(url);
            return open.apply(this, arguments);
          };
          proto.send = function (body) {
            try {
              var url = this.__acuerdarioUrl || '';
              if (url.indexOf('/api/Login/Safe/System') >= 0) {
                var asked = JSON.parse(body);
                say('elegida', { Neun: asked.Neun, SintesisOrden: asked.SintesisOrden, NumeroOrden: asked.NumeroOrden });
              }
              if (url.indexOf('/exportar/') >= 0) {
                var neun = JSON.parse(body).AsuntoNeunId;
                this.addEventListener('load', function () {
                  if (this.status !== 200 || !(this.response instanceof Blob)) return;
                  var reader = new FileReader();
                  reader.onload = function () {
                    say('archivo', { Neun: neun, base64: String(reader.result).split(',')[1] });
                  };
                  reader.readAsDataURL(this.response);
                });
              }
              kinds.forEach(function (pair) {
                if (url.indexOf(pair[0]) < 0) return;
                this.addEventListener('load', function () {
                  try {
                    if (this.status !== 200) return;
                    say(pair[1], typeof this.response === 'string' ? JSON.parse(this.response) : this.response);
                  } catch (e) { }
                });
              }, this);
            } catch (e) { }
            return send.apply(this, arguments);
          };
        })();
    """.trimIndent()
}

/** What the user got on the official page, for the app to offer to keep. */
sealed interface PageFind

/** An Excel file the user exported. [neun] and [expediente] are null for a list of search results. */
class ExportedFile(val neun: String?, val expediente: String?, val bytes: ByteArray) : PageFind

/** The sentencia the user just opened on the official page, ready to save. */
data class FoundSentencia(
    val neun: String,
    val sintesisOrden: Int?,
    val expediente: String,
    val organoName: String,
    val tipoAsunto: String,
    val materia: String = "",
    val circuito: String = "",
    val fecha: LocalDate? = null,
    val tema: String = "",
    val sintesis: String = "",
    val document: SentenciaSource,
) : PageFind

sealed interface SentenciaSource {
    /** The public version's link, over HTTPS (see `SiseUrls.secureDocument`). */
    data class Link(val url: String) : SentenciaSource

    /** The portal sent the page the file itself. */
    class File(val bytes: ByteArray) : SentenciaSource
}

/**
 * Puts together what the official page received during one visit, so that a
 * document the user opens has its órgano, expediente and date. It keeps
 * everything in memory, only until the screen closes.
 */
class BuscadorSession {
    private val rows = LinkedHashMap<Pair<String, Int?>, Row>()
    private val cases = HashMap<String, CaseHeader>()
    private val resoluciones = HashMap<String, List<Resolucion>>()

    /** When a case's captura says its sentencia was given. */
    private val dates = HashMap<String, String>()
    private var picked: Pick? = null

    /** Takes a message from [Buscador.SCRIPT]; returns what to offer when it's a sentencia or a file. */
    fun onMessage(text: String): PageFind? {
        val message = decode<Message>(text) ?: return null
        when (message.kind) {
            "resultados" -> decode<Answer<Results>>(message.data)?.data?.rows?.forEach { row ->
                row.neun?.let { rows[it to row.sintesisOrden] = row }
            }
            "expediente" -> decode<Answer<CaseInfo>>(message.data)?.data?.let { info ->
                info.header?.neun?.let { neun ->
                    cases[neun] = info.header
                    info.sentenciaDate()?.let { dates[neun] = it }
                }
            }
            "resoluciones" -> decode<Answer<Resoluciones>>(message.data)?.data?.table?.rows?.let { rows ->
                rows.firstOrNull()?.neun?.let { resoluciones[it] = rows }
            }
            "archivo" -> return decode<Export>(message.data)?.let(::exported)
            "elegida" -> picked = decode<Pick>(message.data)
            "documento" -> return decode<Answer<Document>>(message.data)?.data?.let(::found)
        }
        return null
    }

    private fun found(document: Document): FoundSentencia? {
        val source = document.source() ?: return null
        // The link's file name also has the NEUN, if the page ever stops saying which one it asked for.
        val neun = picked?.neun?.takeIf { it != "0" }
            ?: (rows.keys.map { it.first } + cases.keys).distinct().singleOrNull { it in document.link.orEmpty() }
            ?: return null
        val orden = picked?.takeIf { it.neun == neun }?.sintesisOrden
        val row = rows[neun to orden] ?: rows.entries.filter { it.key.first == neun }.map { it.value }.singleOrNull()
        val header = cases[neun]
        // Opened from the case's own page, with no search.
        val listed = resoluciones[neun].orEmpty()
        val resolucion = listed.firstOrNull { orden != null && it.sintesisOrden == orden } ?: listed.singleOrNull()
        val expediente = row?.expediente ?: header?.expediente ?: return null
        return FoundSentencia(
            neun = neun,
            sintesisOrden = orden ?: row?.sintesisOrden,
            expediente = expediente,
            organoName = row?.organo ?: header?.organo.orEmpty(),
            tipoAsunto = row?.tipoAsunto ?: header?.tipoAsunto.orEmpty(),
            materia = row?.materia.orEmpty(),
            circuito = row?.circuito.orEmpty(),
            // The captura has one date and doesn't say whose it is: with several sentencias, none is better than a wrong one.
            fecha = (row?.fecha ?: dates[neun]?.takeIf { listed.size == 1 })?.let(::date),
            tema = (row?.tema ?: resolucion?.tema)?.trim().orEmpty(),
            sintesis = row?.sintesis?.trim().orEmpty(),
            document = source,
        )
    }

    private fun exported(export: Export): ExportedFile? {
        val bytes = decodeBase64(export.base64)?.takeIf { it.size > 2 && it[0] == 'P'.code.toByte() && it[1] == 'K'.code.toByte() }
            ?: return null
        val neun = export.neun?.takeIf { it != "0" }
        return ExportedFile(neun, neun?.let { cases[it]?.expediente }, bytes)
    }

    private fun decodeBase64(text: String): ByteArray? = try {
        Base64.decode(text, Base64.DEFAULT)
    } catch (e: IllegalArgumentException) {
        null
    }

    private fun Document.source(): SentenciaSource? {
        link?.takeIf { it.isNotBlank() }?.let { return SiseUrls.secureDocument(it)?.let(SentenciaSource::Link) }
        val file = base64?.takeIf { it.isNotBlank() } ?: return null
        return decodeBase64(file)?.let(SentenciaSource::File)
    }

    private fun date(text: String): LocalDate? = try {
        SiseDates.parseGridOrNull(text)
    } catch (e: SiseParseException) {
        null
    }

    private inline fun <reified T> decode(text: String): T? = try {
        json.decodeFromString<T>(text)
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    private inline fun <reified T> decode(data: JsonElement): T? = decode<T>(data.toString())

    // Only the fields used, all optional: the page's format isn't the app's to rely on.

    @Serializable
    private class Message(val kind: String, val data: JsonElement)

    @Serializable
    private class Answer<T>(val data: T? = null)

    @Serializable
    private class Results(@SerialName("datosTabla") val rows: List<Row> = emptyList())

    @Serializable
    private class Row(
        @SerialName("AsuntoNeunId") private val neunValue: JsonPrimitive? = null,
        @SerialName("SintesisOrden") private val ordenValue: JsonPrimitive? = null,
        @SerialName("NumeroAlias") val expediente: String? = null,
        @SerialName("OrganoNombreOficial") val organo: String? = null,
        @SerialName("TipoAsunto") val tipoAsunto: String? = null,
        @SerialName("Materia") val materia: String? = null,
        @SerialName("CircuitoRegion") val circuito: String? = null,
        @SerialName("FechaDeLaSentencia") val fecha: String? = null,
        @SerialName("Tema") val tema: String? = null,
        @SerialName("Sintesis") val sintesis: String? = null,
    ) {
        val neun: String? get() = neunValue?.contentOrNull
        val sintesisOrden: Int? get() = ordenValue?.contentOrNull?.toIntOrNull()
    }

    @Serializable
    private class CaseInfo(
        @SerialName("detalle_esquema_encabezado") val header: CaseHeader? = null,
        @SerialName("tabla") val sections: List<Section> = emptyList(),
    ) {
        /** Only when there's one: a "sentencia" section may repeat it for each party. */
        fun sentenciaDate(): String? = sections.flatMap { it.fields }
            .filter { it.label == "Fecha de sentencia" && !it.value.isNullOrBlank() }
            .mapNotNull { it.value }
            .distinct()
            .singleOrNull()
    }

    @Serializable
    private class Section(@SerialName("dataSource") val fields: List<Field> = emptyList())

    @Serializable
    private class Field(@SerialName("Etiqueta") val label: String? = null, @SerialName("Valor") val value: String? = null)

    @Serializable
    private class Resoluciones(@SerialName("tabla") val table: ResolucionTable? = null)

    @Serializable
    private class ResolucionTable(@SerialName("datosTabla") val rows: List<Resolucion> = emptyList())

    @Serializable
    private class Resolucion(
        @SerialName("Asunto") private val neunValue: JsonPrimitive? = null,
        @SerialName("SintesisOrden") private val ordenValue: JsonPrimitive? = null,
        @SerialName("Tema") val tema: String? = null,
    ) {
        val neun: String? get() = neunValue?.contentOrNull
        val sintesisOrden: Int? get() = ordenValue?.contentOrNull?.toIntOrNull()
    }

    @Serializable
    private class Export(@SerialName("Neun") private val neunValue: JsonPrimitive? = null, val base64: String) {
        val neun: String? get() = neunValue?.contentOrNull
    }

    @Serializable
    private class CaseHeader(
        @SerialName("AsuntoNeunId") private val neunValue: JsonPrimitive? = null,
        @SerialName("AsuntoExpediente") val expediente: String? = null,
        @SerialName("OrganoNombreOficial") val organo: String? = null,
        @SerialName("TipoAsunto") val tipoAsunto: String? = null,
    ) {
        val neun: String? get() = neunValue?.contentOrNull
    }

    @Serializable
    private class Pick(
        @SerialName("Neun") private val neunValue: JsonPrimitive? = null,
        @SerialName("SintesisOrden") private val ordenValue: JsonPrimitive? = null,
    ) {
        val neun: String? get() = neunValue?.contentOrNull
        val sintesisOrden: Int? get() = ordenValue?.contentOrNull?.toIntOrNull()
    }

    @Serializable
    private class Document(
        @SerialName("sURLVesionPublica") val link: String? = null,
        @SerialName("fileBase64") val base64: String? = null,
    )

    private companion object {
        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }
}
