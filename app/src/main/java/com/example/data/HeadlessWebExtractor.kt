package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.dns.AdDomainFilter
import com.example.dns.AdGuardDnsResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume

data class WebExtractedArticle(
    val resolvedUrl: String,
    val heroImageUrl: String?,
    val paragraphs: List<String>,
    val strippedCount: Int,
)

/**
 * Offscreen AdGuard-DNS-protected WebView helper that:
 * 1) Rapidly resolves Google News JS/batchexecute redirects ([resolveRedirectUrlOnly]) so fast OkHttp parsing can run.
 * 2) Extracts hydrated DOM paragraphs ([resolveAndExtract]) for JS-rendered SPA publisher pages.
 */
class HeadlessWebExtractor(
    private val context: Context,
    private val dnsResolver: AdGuardDnsResolver,
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun destroyWebViewSafely(target: WebView?) {
        if (target == null) return
        mainHandler.post {
            runCatching {
                target.stopLoading()
                target.onPause()
                target.loadUrl("about:blank")
                target.removeAllViews()
            }
            mainHandler.postDelayed(
                {
                    runCatching { target.destroy() }
                },
                80L,
            )
        }
    }

    /**
     * Loads a Google News redirect URL in a minimal WebView with Google consent cookies pre-seeded
     * and returns immediately as soon as WebView redirects to the real external publisher URL.
     */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun resolveRedirectUrlOnly(googleNewsUrl: String): String {
        val resolved = withTimeoutOrNull(9_000L) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    var webView: WebView? = null
                    var completed = false

                    fun finish(finalUrl: String) {
                        if (completed) return
                        completed = true
                        val target = webView
                        webView = null
                        destroyWebViewSafely(target)
                        if (cont.isActive) cont.resume(finalUrl)
                    }

                    try {
                        seedGoogleConsentCookies()
                        webView = WebView(context.applicationContext).apply {
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                loadsImagesAutomatically = false
                                blockNetworkImage = true
                                userAgentString = CHROME_MOBILE_UA
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): Boolean {
                                    val nextUrl = request?.url?.toString() ?: return false
                                    if (isExternalPublisherUrl(nextUrl)) {
                                        finish(nextUrl)
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    super.onPageStarted(view, url, favicon)
                                    if (url != null && isExternalPublisherUrl(url)) {
                                        finish(url)
                                    }
                                }

                                override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                                    super.onPageFinished(view, loadedUrl)
                                    val currentUrl = loadedUrl ?: return
                                    if (isExternalPublisherUrl(currentUrl)) {
                                        finish(currentUrl)
                                        return
                                    }
                                    // Probe immediately and re-probe after async Google batchexecute scripts settle
                                    listOf(0L, 500L, 1300L).forEach { delayMs ->
                                        mainHandler.postDelayed(
                                            {
                                                if (!completed) {
                                                    view?.evaluateJavascript(GOOGLE_REDIRECT_PROBE_JS) { raw ->
                                                        val cleaned = raw?.trim('"')
                                                        if (!cleaned.isNullOrBlank() && isExternalPublisherUrl(cleaned)) {
                                                            finish(cleaned)
                                                        }
                                                    }
                                                }
                                            },
                                            delayMs,
                                        )
                                    }
                                }

                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): WebResourceResponse? {
                                    if (request == null) return null
                                    val reqUrl = request.url.toString()
                                    val host = request.url.host.orEmpty()
                                    // Block ads/trackers and heavy non-script assets while resolving Google News redirect
                                    if (!request.isForMainFrame) {
                                        if (AdDomainFilter.isAdRequestUrl(reqUrl) ||
                                            AdDomainFilter.isKnownAdHost(host) ||
                                            isHeavyAsset(reqUrl)
                                        ) {
                                            return emptyResponse()
                                        }
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?,
                                ): Boolean {
                                    finish(googleNewsUrl)
                                    return true
                                }
                            }
                            loadUrl(googleNewsUrl)
                        }
                    } catch (_: Exception) {
                        finish(googleNewsUrl)
                    }

                    cont.invokeOnCancellation {
                        val target = webView
                        webView = null
                        destroyWebViewSafely(target)
                    }
                }
            }
        }
        return resolved ?: googleNewsUrl
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun resolveAndExtract(targetUrl: String): WebExtractedArticle? {
        return withTimeoutOrNull(18_000L) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    var webView: WebView? = null
                    var completed = false
                    var blockedCounter = 0

                    fun finish(result: WebExtractedArticle?) {
                        if (completed) return
                        completed = true
                        val target = webView
                        webView = null
                        destroyWebViewSafely(target)
                        if (cont.isActive) cont.resume(result)
                    }

                    try {
                        seedGoogleConsentCookies()
                        webView = WebView(context.applicationContext).apply {
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                loadsImagesAutomatically = false
                                blockNetworkImage = true
                                userAgentString = CHROME_MOBILE_UA
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): WebResourceResponse? {
                                    if (request == null) return null
                                    val reqUrl = request.url.toString()
                                    val host = request.url.host.orEmpty()
                                    if (host.isNotEmpty() && !request.isForMainFrame) {
                                        if (isHeavyAsset(reqUrl)) {
                                            return emptyResponse()
                                        }
                                        val isAdUrl = AdDomainFilter.isAdRequestUrl(reqUrl) ||
                                            AdDomainFilter.isKnownAdHost(host)
                                        val blockedByDns = !isAdUrl && dnsResolver.inspectDomain(host).blocked
                                        if (isAdUrl || blockedByDns) {
                                            blockedCounter++
                                            return emptyResponse()
                                        }
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                                    super.onPageFinished(view, loadedUrl)
                                    val currentUrl = loadedUrl ?: return
                                    if (!isExternalPublisherUrl(currentUrl)) {
                                        listOf(0L, 600L).forEach { delayMs ->
                                            mainHandler.postDelayed(
                                                {
                                                    if (!completed) {
                                                        view?.evaluateJavascript(GOOGLE_REDIRECT_PROBE_JS) { raw ->
                                                            val cleaned = raw?.trim('"')
                                                            if (!cleaned.isNullOrBlank() && isExternalPublisherUrl(cleaned)) {
                                                                view.loadUrl(cleaned)
                                                            }
                                                        }
                                                    }
                                                },
                                                delayMs,
                                            )
                                        }
                                        return
                                    }

                                    if (currentUrl.contains("news.yahoo.co.jp/pickup/")) {
                                        view?.evaluateJavascript(
                                            """
                                            (function() {
                                              var a = document.querySelector('a[href*="/articles/"]');
                                              if (a && a.href) { window.location.href = a.href; return "REDIRECT"; }
                                              return "STAY";
                                            })();
                                            """.trimIndent(),
                                        ) { res ->
                                            if (res?.contains("REDIRECT") == true) return@evaluateJavascript
                                            extractDom(view, currentUrl, allowRetry = true)
                                        }
                                        return
                                    }

                                    mainHandler.postDelayed(
                                        {
                                            if (!completed) {
                                                extractDom(view, currentUrl, allowRetry = true)
                                            }
                                        },
                                        450L,
                                    )
                                }

                                private fun extractDom(
                                    view: WebView?,
                                    finalUrl: String,
                                    allowRetry: Boolean,
                                ) {
                                    if (view == null || completed) return
                                    view.evaluateJavascript(EXTRACTION_JS) { rawJson ->
                                        if (completed) return@evaluateJavascript
                                        val parsed = parseJsOutput(rawJson, finalUrl, blockedCounter)
                                        val totalChars = parsed?.paragraphs?.sumOf { it.length } ?: 0
                                        if (allowRetry && (parsed == null || totalChars < 100)) {
                                            mainHandler.postDelayed(
                                                {
                                                    if (!completed) {
                                                        extractDom(view, finalUrl, allowRetry = false)
                                                    }
                                                },
                                                1_000L,
                                            )
                                        } else {
                                            finish(parsed)
                                        }
                                    }
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?,
                                ): Boolean {
                                    finish(null)
                                    return true
                                }
                            }
                            loadUrl(targetUrl)
                        }
                    } catch (_: Exception) {
                        finish(null)
                    }

                    cont.invokeOnCancellation {
                        val target = webView
                        webView = null
                        destroyWebViewSafely(target)
                    }
                }
            }
        }
    }

    private fun seedGoogleConsentCookies() {
        runCatching {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setCookie(
                "https://.google.com",
                "SOCS=CAESHAgBEhJnd3NfMjAyNDAxMDEtMF9SQzEaAmphIAEaBgiA_LyaBg; Path=/; Domain=.google.com",
            )
            cm.setCookie(
                "https://.google.com",
                "CONSENT=YES+cb.20210328-17-p0.ja+FX+417; Path=/; Domain=.google.com",
            )
        }
    }

    private fun isExternalPublisherUrl(url: String): Boolean {
        if (!url.startsWith("http")) return false
        return !ArticleUrlResolver.isGoogleUtilityHost(url)
    }

    private fun isHeavyAsset(url: String): Boolean {
        val path = url.substringBefore("?").lowercase()
        return path.endsWith(".css") ||
            path.endsWith(".woff") ||
            path.endsWith(".woff2") ||
            path.endsWith(".ttf") ||
            path.endsWith(".png") ||
            path.endsWith(".jpg") ||
            path.endsWith(".jpeg") ||
            path.endsWith(".webp") ||
            path.endsWith(".gif") ||
            path.endsWith(".svg") ||
            path.endsWith(".mp4")
    }

    private fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private fun parseJsOutput(
        rawJson: String?,
        finalUrl: String,
        blockedCounter: Int,
    ): WebExtractedArticle? {
        if (rawJson.isNullOrBlank() || rawJson == "null") return null
        return try {
            val jsonStr = if (rawJson.startsWith("\"")) {
                JSONObject("{\"v\":$rawJson}").getString("v")
            } else {
                rawJson
            }
            val obj = JSONObject(jsonStr)
            val hero = obj.optString("hero").takeIf { it.startsWith("http") }
            val stripped = obj.optInt("stripped", 0) + blockedCounter
            val arr = obj.optJSONArray("paragraphs")
            val rawParagraphs = mutableListOf<String>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val p = arr.optString(i).trim()
                    if (p.length >= 14) rawParagraphs.add(p)
                }
            }
            val formatted = JapaneseParagraphFormatter.format(rawParagraphs).take(80)
            if (formatted.isEmpty()) null
            else WebExtractedArticle(
                resolvedUrl = finalUrl,
                heroImageUrl = hero,
                paragraphs = formatted,
                strippedCount = stripped,
            )
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val CHROME_MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        private val GOOGLE_REDIRECT_PROBE_JS = """
            (function() {
              try {
                var btn = document.querySelector('form[action*="consent"] button, form[action*="consent"] input[type="submit"], button[aria-label*="同意"], button[aria-label*="Accept"]');
                if (btn) { btn.click(); }
                function isUtility(u) {
                  if (!u || u.indexOf('http') !== 0) return true;
                  var low = u.toLowerCase();
                  return low.indexOf('google.') !== -1 || low.indexOf('gstatic.') !== -1 ||
                    low.indexOf('googleapis.') !== -1 || low.indexOf('googleusercontent.') !== -1 ||
                    low.indexOf('youtube.') !== -1 || low.indexOf('youtu.be') !== -1 ||
                    low.indexOf('schema.org') !== -1 || low.indexOf('w3.org') !== -1;
                }
                var meta = document.querySelector('meta[http-equiv="refresh"]');
                if (meta) {
                  var m = (meta.getAttribute('content') || '').match(/url=([^;\s]+)/i);
                  if (m && m[1] && !isUtility(m[1])) return m[1];
                }
                var canon = document.querySelector('link[rel="canonical"]');
                if (canon && !isUtility(canon.href)) return canon.href;
                var links = document.querySelectorAll('a[href^="http"]');
                for (var i = 0; i < links.length; i++) {
                  var h = links[i].href;
                  if (!isUtility(h)) return h;
                }
              } catch (e) {}
              return '';
            })();
        """.trimIndent()

        private val EXTRACTION_JS = """
            (function() {
              try {
                var og = document.querySelector('meta[property="og:image"], meta[name="og:image"], meta[name="twitter:image"]');
                var hero = og ? og.getAttribute('content') : '';

                var jsonLdParagraphs = [];
                document.querySelectorAll('script[type="application/ld+json"]').forEach(function(sc) {
                  try {
                    var data = JSON.parse(sc.textContent || '');
                    var stack = Array.isArray(data) ? data.slice() : [data];
                    while (stack.length > 0) {
                      var obj = stack.shift();
                      if (!obj || typeof obj !== 'object') continue;
                      if (typeof obj.articleBody === 'string' && obj.articleBody.length >= 80) {
                        obj.articleBody.split(/\r?\n+/).forEach(function(line) {
                          var t = line.trim();
                          if (t.length >= 12) jsonLdParagraphs.push(t);
                        });
                      }
                      if (Array.isArray(obj['@graph'])) {
                        obj['@graph'].forEach(function(g) { stack.push(g); });
                      }
                    }
                  } catch (e) {}
                });

                var noiseSelectors = 'script,style,noscript,iframe,ins,aside,nav,footer,form,[class*="ad-"],[class*="_ad"],[class*="adsbox"],[class*="sponsor"],[class*="recommend"],[class*="related"],[id*="ad-"],.outbrain-widget,.taboola-widget';
                var removed = 0;
                var clone = document.body.cloneNode(true);
                clone.querySelectorAll(noiseSelectors).forEach(function(el) { el.remove(); removed++; });
                clone.querySelectorAll('br').forEach(function(br) { br.replaceWith('\n'); });

                var containers = [];
                var preferred = clone.querySelectorAll('.article_body, .article-body, .articleBody, .article-text, .article_text, .article-content, .article__body, .article__content, .entry-content, .post-content, .story-body, .content--detail-body, .detail-body, .p-main-contents, .body-text, [itemprop="articleBody"], article, main');
                preferred.forEach(function(c) { containers.push(c); });
                var hasPreferred = containers.length > 0;
                if (!hasPreferred) containers.push(clone);

                var bestParagraphs = [];
                var bestLen = 0;

                containers.forEach(function(container) {
                  var list = [];
                  var total = 0;
                  var minLen = hasPreferred ? 10 : 16;
                  container.querySelectorAll('p, h2, h3, blockquote').forEach(function(node) {
                    var rawTxt = (node.textContent || '');
                    var lines = rawTxt.split(/\r?\n+/);
                    lines.forEach(function(line) {
                      var txt = line.replace(/[ \t\u00A0]+/g, ' ').trim();
                      if (txt.length >= minLen) {
                        var low = txt.toLowerCase();
                        if (low.indexOf('cookie') === -1 &&
                            low.indexOf('all rights reserved') === -1 &&
                            low.indexOf('プライバシーポリシー') === -1 &&
                            low.indexOf('会員登録') === -1 &&
                            low.indexOf('関連記事') === -1) {
                          var formatted = (node.tagName === 'H2' || node.tagName === 'H3') ? ('■ ' + txt) : txt;
                          if (list.indexOf(formatted) === -1) {
                            list.push(formatted);
                            total += txt.length;
                          }
                        }
                      }
                    });
                  });
                  if (total > bestLen) {
                    bestLen = total;
                    bestParagraphs = list;
                  }
                });

                var ldTotal = jsonLdParagraphs.reduce(function(acc, s) { return acc + s.length; }, 0);
                var finalParagraphs = (ldTotal > bestLen && ldTotal >= 100) ? jsonLdParagraphs : bestParagraphs;

                return JSON.stringify({
                  hero: hero || '',
                  stripped: removed,
                  paragraphs: finalParagraphs
                });
              } catch (e) {
                return JSON.stringify({ hero: '', stripped: 0, paragraphs: [] });
              }
            })();
        """.trimIndent()
    }
}
