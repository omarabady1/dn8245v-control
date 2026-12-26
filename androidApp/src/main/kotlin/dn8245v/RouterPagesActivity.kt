package dn8245v.app

import android.annotation.SuppressLint
import android.net.http.SslCertificate
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import dn8245v.router.fingerprint
import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/** The router's own pages, signed in with the app's session. */
class RouterPagesActivity : ComponentActivity() {
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val origin = intent.getStringExtra(ORIGIN) ?: return finish()
        val pin = intent.getStringExtra(PIN)
        val web = WebView(this)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            // The pages are laid out for a computer, so start zoomed out and let the person pinch.
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
        }
        web.webChromeClient = WebChromeClient() // shows the pages' own confirmation questions
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = !request.url.toString().startsWith("$origin/")

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                if (pin != null && error.url.startsWith("$origin/") && x509(error.certificate)?.fingerprint() == pin) handler.proceed() else handler.cancel()
            }
        }
        setContentView(FrameLayout(this).apply { fitsSystemWindows = true; addView(web) })
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (web.canGoBack()) web.goBack() else finish() }
        })
        CookieManager.getInstance().setCookie(origin, "Cookie=${intent.getStringExtra(COOKIE)}; path=/") { web.loadUrl("$origin/index.asp") }
    }

    private fun x509(c: SslCertificate): X509Certificate? {
        if (Build.VERSION.SDK_INT >= 29) return c.x509Certificate
        val bytes = SslCertificate.saveState(c).getByteArray("x509-certificate") ?: return null
        return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(bytes)) as X509Certificate
    }

    companion object {
        const val ORIGIN = "origin"
        const val COOKIE = "cookie"
        const val PIN = "pin"
    }
}
