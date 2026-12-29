package mx.sisetracker.ui.sentencias

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.net.toUri
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import mx.sisetracker.core.SiseUrls
import mx.sisetracker.data.sentencias.Buscador

/**
 * The official site and the windows it opens (a case from the results), one
 * over the other, so going back finds the results as they were. Any address
 * outside the site goes to the browser.
 */
@SuppressLint("ViewConstructor")
internal class BuscadorWebView(
    context: Context,
    private val onMessage: (String) -> Unit,
    private val onOutsideLink: (String) -> Unit,
    private val onLoading: (Boolean) -> Unit,
    private val onCanGoBack: (Boolean) -> Unit,
) : FrameLayout(context) {
    private val windows = ArrayDeque<WebView>()

    private var start = Buscador.URL

    fun open(url: String) {
        start = url
        show(window().apply { loadUrl(url) })
    }

    /** From the start again if Android ended the page (see [SiteClient.onRenderProcessGone]). */
    fun reload() = windows.lastOrNull()?.reload() ?: open(start)

    fun goBack() {
        val top = windows.lastOrNull() ?: return
        if (top.canGoBack()) top.goBack() else if (windows.size > 1) close(top)
    }

    fun destroy() {
        removeAllViews()
        windows.forEach(WebView::destroy)
        windows.clear()
    }

    private fun show(window: WebView) {
        windows.lastOrNull()?.visibility = INVISIBLE
        windows += window
        addView(window, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        updateBack()
    }

    private fun close(window: WebView) {
        if (!windows.remove(window)) return
        removeView(window)
        window.destroy()
        windows.lastOrNull()?.visibility = VISIBLE
        onLoading(false)
        updateBack()
    }

    private fun updateBack() = onCanGoBack(windows.size > 1 || windows.lastOrNull()?.canGoBack() == true)

    // The site is a JavaScript app that keeps its state in the browser's storage.
    @SuppressLint("SetJavaScriptEnabled")
    private fun window(): WebView = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.setSupportMultipleWindows(true)
        // It opens a case only after its server answers, too late to count as part of the tap.
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        listen()
        webViewClient = SiteClient()
        webChromeClient = Windows()
    }

    /** Adds the listening script to the official site's pages, and to no other. */
    @SuppressLint("RequiresFeature") // Checked by canListen().
    private fun WebView.listen() {
        if (!canListen()) return
        val origin = setOf(Buscador.ORIGIN)
        WebViewCompat.addWebMessageListener(this, Buscador.LISTENER, origin) { _, message, _, isMainFrame, _ ->
            if (isMainFrame) message.data?.let(onMessage)
        }
        WebViewCompat.addDocumentStartJavaScript(this, Buscador.SCRIPT, origin)
    }

    private inner class SiteClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame || request.url.host == Buscador.HOST) return false
            leave(view, request.url)
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            if (Buscador.isAnalytics(request.url.host)) {
                WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
            } else {
                null
            }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = updateBack()

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            // A window the site just opened is shown only once it's one of its pages.
            if (view !in windows && url?.toUri()?.host == Buscador.HOST) show(view)
            if (view === windows.lastOrNull()) onLoading(true)
        }

        /** Android ends a page that runs out of memory, and the app with it unless its views are let go. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view in windows) this@BuscadorWebView.destroy() else view.destroy()
            onLoading(false)
            updateBack()
            return true
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (view === windows.lastOrNull()) onLoading(false)
        }
    }

    private fun leave(view: WebView, url: Uri) {
        // The sheet already offers the sentencia the page is trying to open.
        val offered = canListen() && SiseUrls.secureDocument(url.toString()) != null
        if (!offered && (url.scheme == "https" || url.scheme == "http")) onOutsideLink(url.toString())
        if (view !in windows) view.post { view.destroy() }
    }

    private inner class Windows : WebChromeClient() {
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
            transport.webView = window()
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) {
            if (windows.size > 1) close(window)
        }
    }

    companion object {
        /** An old Android System WebView can't tell the app what was opened: then documents open in the browser. */
        fun canListen(): Boolean =
            WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
                WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
    }
}
