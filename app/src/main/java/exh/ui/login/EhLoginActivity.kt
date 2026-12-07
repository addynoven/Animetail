package exh.ui.login

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import eu.kanade.tachiyomi.util.system.toast
import exh.source.ExhPreferences
import mihon.app.di.appGraph

class EhLoginActivity : AppCompatActivity() {

    private val exhPreferences: ExhPreferences by lazy { applicationContext.appGraph.exhPreferences }
    private var triedExHentai = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    super.onPageFinished(view, url)
                    val cookieManager = CookieManager.getInstance()
                    val ehCookies = parseCookies(cookieManager.getCookie("https://e-hentai.org"))
                    val exCookies = parseCookies(cookieManager.getCookie("https://exhentai.org"))

                    val memberId = exCookies["ipb_member_id"] ?: ehCookies["ipb_member_id"]
                    val passHash = exCookies["ipb_pass_hash"] ?: ehCookies["ipb_pass_hash"]
                    val igneous = exCookies["igneous"] ?: ehCookies["igneous"]

                    if (!memberId.isNullOrBlank() && !passHash.isNullOrBlank()) {
                        if (!triedExHentai && igneous.isNullOrBlank() && !url.contains("exhentai.org")) {
                            triedExHentai = true
                            view.loadUrl("https://exhentai.org/")
                            return
                        }
                        exhPreferences.ipbMemberId().set(memberId)
                        exhPreferences.ipbPassHash().set(passHash)
                        if (!igneous.isNullOrBlank() && igneous != "mystery") {
                            exhPreferences.igneous().set(igneous)
                        }
                        exhPreferences.enableExhentai().set(true)
                        toast("ExHentai login saved")
                        finish()
                    }
                }
            }
        }
        setContentView(webView)
        webView.loadUrl("https://forums.e-hentai.org/index.php?act=Login&CODE=00")
    }

    private fun parseCookies(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split(";")
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) {
                    null
                } else {
                    part.substring(0, idx).trim() to part.substring(idx + 1).trim()
                }
            }
            .toMap()
    }
}
