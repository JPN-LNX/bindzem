package fr.bindzem.ui

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Charge une page dans un navigateur invisible (WebView, JavaScript actif) et renvoie son HTML une fois affichée.
 * Les sites protégés contre les robots acceptent ce chargement, comme celui d'un vrai navigateur.
 */
@SuppressLint("SetJavaScriptEnabled")
suspend fun renderPage(context: Context, url: String): String? = withContext(Dispatchers.Main) {
    var web: WebView? = null
    try {
        withTimeoutOrNull(25_000) {
            suspendCancellableCoroutine { cont ->
                val w = WebView(context.applicationContext)
                web = w
                w.settings.javaScriptEnabled = true
                w.settings.domStorageEnabled = true
                w.settings.blockNetworkImage = true
                var done = false
                w.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, finishedUrl: String) {
                        if (done) return
                        // Laisse le temps aux scripts de la page (vérification anti-robots, contenu chargé ensuite).
                        kotlinx.coroutines.MainScope().launch {
                            delay(2500)
                            if (done) return@launch
                            view.evaluateJavascript("document.documentElement.outerHTML") { raw ->
                                if (done) return@evaluateJavascript
                                done = true
                                val html = try { org.json.JSONTokener(raw).nextValue() as? String } catch (_: Exception) { null }
                                if (cont.isActive) cont.resume(html)
                            }
                        }
                    }
                }
                w.loadUrl(url)
                cont.invokeOnCancellation { done = true }
            }
        }
    } finally {
        web?.stopLoading()
        web?.destroy()
    }
}
