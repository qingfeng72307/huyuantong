package com.hzu.campus.ui

import android.annotation.SuppressLint
import com.hzu.campus.R
import android.os.Bundle
import android.view.Gravity
import android.webkit.CookieManager
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.hzu.campus.data.CredStore

/**
 * 教务网页登录兜底。
 *
 * 用途：原生登录失败、学校加验证码、或改了登录流程时，
 * 让用户在真实登录页里自己登，我们只抓 Cookie。
 * 航院通的「网页登录」就是这一招：原生路径挂了也永远有兜底。
 */
class ZfWebLoginActivity : AppCompatActivity() {

    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val root = FrameLayout(this)
        web = WebView(this)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            userAgentString =
                "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        root.addView(web, FrameLayout.LayoutParams(-1, -1))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(getColor(R.color.campus_card))
            setPadding(dp(14), dp(8) + statusBarHeight(), dp(8), dp(8))
        }
        val tip = TextView(this).apply {
            text = "登录成功后点右上角保存"
            textSize = 12f
            setTextColor(getColor(R.color.campus_sub))
        }
        val save = TextView(this).apply {
            text = "保存"
            textSize = 13f
            setTextColor(getColor(R.color.campus_accent))
            setPadding(dp(14), dp(6), dp(14), dp(6))
            setOnClickListener { capture() }
        }
        val close = TextView(this).apply {
            text = "关闭"
            textSize = 13f
            setTextColor(getColor(R.color.campus_danger))
            setPadding(dp(10), dp(6), dp(4), dp(6))
            setOnClickListener { finish() }
        }
        bar.addView(tip, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(save)
        bar.addView(close)
        root.addView(bar, FrameLayout.LayoutParams(-1, -2).apply { gravity = Gravity.TOP })

        setContentView(root)

        // 🔴 崩溃防护：WebView 的 JS 异常、Cookie 操作异常都兜住，绝不闪退
        try {
            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    try {
                        // 🔴 检测 CAS 登录成功的两种形态：
                        //   a. CAS 页面登录成功后的回跳中间页
                        //   b. 直接落到教务首页（WebView 自己走完了 302）
                        // 触发一次原生会话建立（幂等，重复触发无害）
                        if (url != null && url.contains("cas/login") == false &&
                            url.contains("zfjw.zjhzu.edu.cn") && url.contains("/jwglxt/")) {
                            buildSessionFromCookies()
                        }
                        if (url?.contains("/jwglxt/xtgl/index_initMenu") == true) capture()
                    } catch (_: Exception) { }
                }

                override fun onReceivedError(view: WebView, req: WebResourceRequest?, err: WebResourceError?) {
                    // 网络错误不闪退，页面内已有提示
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
                    // WebView 渲染进程崩溃（CAS 页偶发）：重建而不是闪退 App
                    try {
                        view.destroy()
                    } catch (_: Throwable) { }
                    runOnUiThread {
                        android.widget.Toast.makeText(this@ZfWebLoginActivity,
                            "页面崩溃已恢复，正在重新加载", android.widget.Toast.LENGTH_SHORT).show()
                        recreate()
                    }
                    return true
                }
            }
            // JS confirm/alert 支持（CAS 页可能用到）
            web.webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onJsConfirm(view: WebView, url: String?, m: String?, r: android.webkit.JsResult): Boolean {
                    androidx.appcompat.app.AlertDialog.Builder(this@ZfWebLoginActivity)
                        .setMessage(m ?: "").setPositiveButton("确定") { _, _ -> r.confirm() }
                        .setNegativeButton("取消") { _, _ -> r.cancel() }.show()
                    return true
                }
            }
        } catch (e: Exception) {
            android.widget.Toast.makeText(this, "WebView 初始化异常：${e.message}", Toast.LENGTH_LONG).show()
        }
        web.loadUrl(
            "https://ca.zjhzu.edu.cn/cas/login?service=https%3A%2F%2Fzfjw.zjhzu.edu.cn%2Fsso%2Fjziotlogin")
    }

    /**
     * 2026-11-28 决定性实验结论（PC 复现）：
     *   只要把 WebView 里的 ca.zjhzu.edu.cn cookie（TGC）交给原生，
     *   原生 GET 一次 /sso/jziotlogin（不带 ticket）即 CAS 自动放行并发新 ticket，
     *   教务自动建会话，课表接口直接返回 17 条数据。
     *   不需要拦截 ticket，不需要手工换票据，无 302 时序问题。
     */
    private fun buildSessionFromCookies() {
        if (sessionBuilding) return
        sessionBuilding = true
        runOnUiThread {
            android.widget.Toast.makeText(this,
                "检测到统一认证登录，正在建立教务会话…", android.widget.Toast.LENGTH_SHORT).show()
        }
        Thread {
            try {
                val cm = CookieManager.getInstance()
                cm.flush()
                var casCookie = cm.getCookie("https://ca.zjhzu.edu.cn/") ?: ""
                if (!casCookie.contains("TGC")) {
                    // 🔴 TGC 缺失：WebView cookie 落盘延迟的常见情况。
                    //    主动触发一次 ca 域访问让 CookieManager 完成同步，等 800ms 重读。
                    runOnUiThread {
                        web.post {
                            web.evaluateJavascript("fetch('https://ca.zjhzu.edu.cn/cas/login', {mode:'no-cors'}).catch(function(){});", null)
                        }
                    }
                    Thread.sleep(800)
                    cm.flush()
                    casCookie = cm.getCookie("https://ca.zjhzu.edu.cn/") ?: ""
                }
                if (!casCookie.contains("TGC")) {
                    runOnUiThread {
                        android.widget.Toast.makeText(this,
                            "统一认证会话缺失，请重新登录", android.widget.Toast.LENGTH_LONG).show()
                    }
                    sessionBuilding = false
                    return@Thread
                }

                val jar = object : okhttp3.CookieJar {
                    val bag = linkedMapOf<String, okhttp3.Cookie>()
                    init {
                        casCookie.split(";").forEach { part ->
                            val kv = part.trim().split("=", limit = 2)
                            if (kv.size == 2 && kv[0].isNotBlank()) {
                                bag[kv[0] + "@ca.zjhzu.edu.cn"] = okhttp3.Cookie.Builder()
                                    .name(kv[0]).value(kv[1])
                                    .domain("ca.zjhzu.edu.cn").path("/").build()
                            }
                        }
                    }
                    override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
                        cookies.forEach { bag[it.name + "@" + it.domain] = it }
                    }
                    override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> {
                        // CAS 到 zfjw 的自动 ticket 流程需要带 ca 会话
                        return bag.values.toList()
                    }
                }
                val http = okhttp3.OkHttpClient.Builder()
                    .cookieJar(jar)
                    .connectTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                    .followRedirects(true)
                    .build()

                // 关键一步：GET jziotlogin（无 ticket），CAS 用 TGC 自动放行并建教务会话
                val resp = http.newCall(
                    okhttp3.Request.Builder()
                        .url("https://zfjw.zjhzu.edu.cn/sso/jziotlogin")
                        .header("User-Agent",
                            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
                        .build()
                ).execute()
                val finalUrl = resp.request.url.toString()
                resp.use { }

                val reached = finalUrl.contains("/jwglxt/xtgl/index_initMenu")
                if (!reached) {
                    runOnUiThread {
                        android.widget.Toast.makeText(this,
                            "教务会话建立失败，请重试", android.widget.Toast.LENGTH_LONG).show()
                    }
                    sessionBuilding = false
                    return@Thread
                }

                // 真实验证：kbcx 必须返回 JSON（教务未登录时会返回 200 + HTML 登录页）
                val verifyReq = okhttp3.Request.Builder()
                    .url("https://zfjw.zjhzu.edu.cn/jwglxt/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151")
                    .header("User-Agent",
                        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
                    .post(okhttp3.FormBody.Builder()
                        .add("xnm", "").add("xqm", "")
                        .add("_search", "false")
                        .add("queryModel.showCount", "50")
                        .add("queryModel.currentPage", "1")
                        .build())
                    .header("X-Requested-With", "XMLHttpRequest")
                    .build()
                val vResp = http.newCall(verifyReq).execute()
                val vCode = vResp.code
                val vBody = vResp.use { it.body?.string() ?: "" }
                val looksJson = vBody.trimStart().startsWith("{")
                if (vCode != 200 || !looksJson) {
                    runOnUiThread {
                        android.widget.Toast.makeText(this,
                            "教务校验未通过，请重试", android.widget.Toast.LENGTH_LONG).show()
                    }
                    sessionBuilding = false
                    return@Thread
                }

                // 从课表响应回填学号（网页绑定没有账密输入）
                if (CredStore.username.isNullOrBlank()) {
                    try {
                        val vj = kotlinx.serialization.json.Json.parseToJsonElement(vBody).jsonObject
                        val xh = vj["xsxx"]?.jsonObject?.get("xh")?.jsonPrimitive?.contentOrNull
                        if (!xh.isNullOrBlank()) CredStore.username = xh
                    } catch (_: Exception) { }
                }

                // 保存会话：ca 域 + zfjw 域（按 name@domain 归位，同名共存）
                val zfCookie = jar.bag.values
                    .filter { it.name != "TGC" && it.name != "CASPRIVACY" }
                    .joinToString("; ") { it.name + "=" + it.value }
                val all = listOf(casCookie, zfCookie)
                    .filter { it.isNotBlank() }.joinToString("; ")
                CredStore.zfCookie = all
                CredStore.zfCookieAt = System.currentTimeMillis()
                cm.flush()
                runOnUiThread {
                    android.widget.Toast.makeText(this,
                        "教务会话建立成功", android.widget.Toast.LENGTH_SHORT).show()
                    setResult(RESULT_OK)
                    finish()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    android.widget.Toast.makeText(this,
                        "会话建立失败：${e.message ?: "未知错误"}", android.widget.Toast.LENGTH_LONG).show()
                }
                sessionBuilding = false
            }
        }.start()
    }

    private var sessionBuilding = false

    private fun capture() {
        val cm = CookieManager.getInstance()
        cm.flush()
        // 不再做"登录态检测"：三个域无条件全收，验证交给原生侧。
        // 之前用户明明已进教务首页仍报"没检测到"，是 WebView Cookie
        // 写入时机与 getCookie 可见性不同步导致条件判断误杀。
        val domains = listOf(
            "https://zfjw.zjhzu.edu.cn/",
            "https://ca.zjhzu.edu.cn/",
            "https://at.zjhzu.edu.cn/"
        )
        val bag = linkedMapOf<String, String>()
        domains.forEach { d ->
            cm.getCookie(d)?.split(";")?.forEach { part ->
                val kv = part.trim().split("=", limit = 2)
                if (kv.size == 2 && kv[0].isNotBlank() && !bag.containsKey(kv[0])) {
                    bag[kv[0]] = kv[1]
                }
            }
        }
        val all = bag.entries.joinToString("; ") { it.key + "=" + it.value }

        if (all.isBlank()) {
            android.widget.Toast.makeText(this,
                "没有任何 Cookie。请确认已在网页里登录过一次",
                android.widget.Toast.LENGTH_LONG).show()
            return
        }
        CredStore.zfCookie = all
        CredStore.zfCookieAt = System.currentTimeMillis()
        cm.flush()
        setResult(RESULT_OK)
        finish()
    }

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::web.isInitialized && web.canGoBack()) web.goBack() else super.onBackPressed()
    }
}
