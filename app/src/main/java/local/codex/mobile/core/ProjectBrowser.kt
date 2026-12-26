package local.codex.mobile.core

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.util.Base64
import android.webkit.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

/** Only attached while the chat's preview is visible. No native JS bindings. */
@SuppressLint("SetJavaScriptEnabled")
internal class ProjectBrowser(context: Context, val chat: String, address: String) {
    private val port = localProjectPort(address)
    private val lock = Mutex()
    private var closed = false
    private var loading = true
    private var failure: String? = null
    private fun allowed(uri: Uri) = runCatching { localProjectPort(uri.toString()) == port }.getOrDefault(false)
    val view = WebView(context).apply {
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.setSupportMultipleWindows(true)
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = !allowed(r.url)
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? =
                if (allowed(r.url)) null else WebResourceResponse("text/plain", "utf-8", 403,
                    "Blocked", emptyMap(), ByteArrayInputStream(byteArrayOf()))
            override fun onPageStarted(v: WebView, url: String, icon: Bitmap?) { loading = true; failure = null }
            override fun onPageFinished(v: WebView, url: String) { loading = false }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, error: WebResourceError) {
                if (r.isForMainFrame) { failure = error.description.toString(); loading = false }
            }
            override fun onReceivedHttpError(v: WebView, r: WebResourceRequest, e: WebResourceResponse) {
                if (r.isForMainFrame) failure = "HTTP ${e.statusCode}"
            }
        }
        loadUrl(address)
    }

    private suspend fun script(js: String): String = suspendCancellableCoroutine { result ->
        view.evaluateJavascript(js) { value -> if (result.isActive) result.resume(value ?: "null") }
    }
    private fun checkOpen() = check(!closed) { "Prévia encerrada." }

    suspend fun perform(args: JSONObject): JSONObject = lock.withLock {
        withTimeoutOrNull(15000) {
            checkOpen()
            val action = args.getString("action")
            when (action) {
                "open" -> {
                    val address = args.getString("url")
                    require(localProjectPort(address) == port) { "Abra a nova porta na prévia." }
                    loading = true
                    view.loadUrl(address)
                }
                "reload" -> { loading = true; view.reload() }
                "inspect", "click", "fill", "screenshot" -> Unit
                else -> error("Ação desconhecida.")
            }
            suspend fun ready() {
                delay(180)
                while (!closed && (loading || view.width == 0 || view.height == 0)) delay(80)
                checkOpen()
                failure?.let { error(it) }
                check(allowed(Uri.parse(view.url.orEmpty()))) { "Origem bloqueada." }
            }
            ready()
            if (action == "click" || action == "fill") {
                val selector = JSONObject.quote(args.getString("selector"))
                val operation = if (action == "click") "el.click()" else {
                    val text = JSONObject.quote(args.getString("text"))
                    """if (!el.matches('input:not([type=password]):not([type=file]),textarea')) return false;
                        el.focus(); el.value=$text; for(const name of ['input','change']) el.dispatchEvent(new Event(name,{bubbles:true}))"""
                }
                check(script("(()=>{const el=document.querySelector($selector);if(!el||el.disabled)return false;$operation;return true})()") == "true") {
                    "Seletor inválido ou elemento indisponível."
                }
                ready()
            }
            if (action == "screenshot") {
                val scale = minOf(1f, 1280f / maxOf(view.width, view.height))
                val bitmap = Bitmap.createBitmap((view.width * scale).toInt().coerceAtLeast(1),
                    (view.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap).apply { scale(scale, scale) })
                val image = withContext(Dispatchers.Default) {
                    val stream = ByteArrayOutputStream()
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 78, stream))
                    Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
                }
                checkOpen()
                obj("exit" to 0, "image" to "data:image/jpeg;base64,$image", "stdout" to "${bitmap.width} × ${bitmap.height}")
            } else {
                val result = script("""(()=>JSON.stringify({title:document.title.slice(0,150),text:document.body.innerText.slice(0,2500),
                    controls:Array.from(document.querySelectorAll('a,button,input,textarea,select,[role=button]')).filter(e=>e.getClientRects().length)
                    .slice(0,30).map(e=>[e.tagName,e.id,e.name,e.getAttribute('aria-label'),e.innerText?.slice(0,60)])}).slice(0,6000))()""")
                checkOpen()
                obj("exit" to 0, "stdout" to (JSONTokener(result).nextValue() as? String ?: error("DOM indisponível.")))
            }
        } ?: error("Tempo de espera da prévia excedido.")
    }

    fun close() {
        closed = true
        view.stopLoading()
        view.destroy()
    }
}
