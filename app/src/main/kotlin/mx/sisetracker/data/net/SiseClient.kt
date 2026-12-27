package mx.sisetracker.data.net

import java.io.File
import java.io.IOException
import java.nio.charset.Charset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mx.sisetracker.core.FormRequest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.coroutines.executeAsync

/** The app's only way to reach the portal. */
interface SiseClient {
    /**
     * GETs an ASP.NET page (UTF-8): a case page or a síntesis page. Throws
     * [PortalBusyException] for an answer too slow to be trusted.
     */
    suspend fun getPage(url: String): String

    /** GETs a classic ASP search page (windows-1252): a circuit's órgano list. */
    suspend fun getFormPage(url: String): String

    /** POSTs one of the classic ASP search forms (windows-1252). */
    suspend fun postForm(request: FormRequest): String

    /** GETs a resolución's document (see `SiseUrls.secureDocument`) into [file]. */
    suspend fun getDocument(url: String, file: File)
}

/** The portal answered with an HTTP error. */
class SiseHttpException(val code: Int, url: String) : IOException("HTTP $code for $url")

/**
 * The portal is overloaded: what it answered, if anything, says nothing
 * about the case. When a query times out on the server (30 s each), its
 * ASP.NET pages don't fail: they render as if the data didn't exist, a real
 * case as "not found" or with no acuerdos (seen December 2026).
 */
class PortalBusyException(message: String) : IOException(message)

class OkHttpSiseClient(
    private val http: OkHttpClient,
    private val queue: PoliteRequestQueue,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    private val userAgent: () -> String,
) : SiseClient {

    override suspend fun getPage(url: String): String =
        execute(Request.Builder().url(url).get(), Charsets.UTF_8, busyAfterMillis = BUSY_AFTER_MILLIS)

    override suspend fun getFormPage(url: String): String =
        execute(Request.Builder().url(url).get(), formPageCharset)

    // The body is already percent-encoded from windows-1252 bytes; it goes out as-is.
    override suspend fun postForm(request: FormRequest): String =
        execute(
            Request.Builder().url(request.url).post(request.body.toRequestBody(formMediaType)),
            formPageCharset,
        )

    override suspend fun getDocument(url: String, file: File): Unit =
        queue.run {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).header("User-Agent", userAgent()).build()
                http.newCall(request).executeAsync().use { response ->
                    if (!response.isSuccessful) throw SiseHttpException(response.code, url)
                    file.outputStream().use { response.body.byteStream().copyTo(it) }
                }
            }
        }

    private suspend fun execute(
        builder: Request.Builder,
        pageCharset: Charset,
        busyAfterMillis: Long = Long.MAX_VALUE,
    ): String =
        queue.run {
            withContext(Dispatchers.IO) {
                val request = builder.header("User-Agent", userAgent()).build()
                val sentAt = nowMillis()
                http.newCall(request).executeAsync().use { response ->
                    if (!response.isSuccessful) throw SiseHttpException(response.code, request.url.toString())
                    // Until the headers arrive, so a slow download doesn't count.
                    val tookMillis = nowMillis() - sentAt
                    if (tookMillis >= busyAfterMillis) throw PortalBusyException("Answered after $tookMillis ms")
                    val charset = runCatching { response.body.contentType()?.charset() }.getOrNull() ?: pageCharset
                    response.body.bytes().toString(charset)
                }
            }
        }

    companion object {
        /** Under the server's 30 s query timeout, and well over a healthy answer (under 1 s, 18 s at its slowest). */
        const val BUSY_AFTER_MILLIS = 25_000L
        private val formMediaType = FormRequest.CONTENT_TYPE.toMediaType()
        private val formPageCharset: Charset = Charset.forName(FormRequest.CHARSET)
    }
}
