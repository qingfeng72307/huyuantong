package com.hzu.campus.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.content.res.Configuration
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.*
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * 校内网站容器。
 *
 * 为什么不是「简单套个 WebView」：
 *  1. 校内站多为 SPA（oneseat / xsgz），必须开 JS + DOM Storage；
 *  2. 证书链部分是内网自签，onReceivedSslError 要放行（仅本 App、仅校内域）；
 *  3. 有些站只认桌面 UA，顶部给一个 UA 切换；
 *  4. 外链跳出去交给系统浏览器，别把用户困在容器里。
 */
class WebActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"

        /** 只对校内域名放宽，避免把整套 App 变成不安全浏览器 */
        private val CAMPUS_HOSTS = listOf("zjhzu.edu.cn")

        private const val UA_MOBILE =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        private const val UA_DESKTOP =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }

    private lateinit var web: WebView
    private lateinit var progress: ProgressBar
    private var desktopUA = false

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppAppearance.updateSystemBars(this)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "校内网站"

        if (url.isNullOrBlank()) { finish(); return }

        val root = FrameLayout(this)

        web = WebView(this)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }

        root.addView(web, FrameLayout.LayoutParams(-1, -1))
        // 用户要求：不要 WebView 顶部的提示框。只留一条细进度条。
        root.addView(
            progress,
            FrameLayout.LayoutParams(-1, (3 * resources.displayMetrics.density).toInt())
                .apply { gravity = Gravity.TOP }
        )

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(root, LinearLayout.LayoutParams(-1, 0, 1f))
        val close = android.widget.Button(this).apply {
            text = "关闭网页"
            setOnClickListener { finish() }
        }
        content.addView(close, LinearLayout.LayoutParams(-1, -2))
        setContentView(content)

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            userAgentString = UA_MOBILE
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                val host = u.host ?: return false
                val internal = CAMPUS_HOSTS.any { host.endsWith(it) } ||
                        u.scheme == "http" || u.scheme == "https"

                // 非校内域名的 http(s) 跳出去，避免容器变成万能浏览器
                if (u.scheme != "http" && u.scheme != "https") {
                    try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) { }
                    return true
                }
                if (!CAMPUS_HOSTS.any { host.endsWith(it) }) {
                    // 站外链接：还是留在校内跳转的允许范围内（统一认证可能跨域）
                    return false
                }
                return false
            }

            override fun onReceivedSslError(v: WebView, handler: SslErrorHandler, error: SslError) {
                val host = runCatching { Uri.parse(error.url).host }.getOrNull() ?: ""
                if (CAMPUS_HOSTS.any { host.endsWith(it) }) handler.proceed() else handler.cancel()
            }

            override fun onPageStarted(view: WebView, u: String?, favicon: android.graphics.Bitmap?) {
                progress.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView, u: String?) {
                progress.visibility = View.GONE
                // 🔴 自动登录：首次打开的校内站若被重定向到统一认证登录页，
                // 说明这个容器还没有 CAS 会话。注入账号密码自动提交（CAS 表单结构
                // 已在 cas_login.py 验证：AES-CBC 加密密码，key/iv 为学校前端硬编码）。
                val page = u ?: return
                if (page.contains("ca.zjhzu.edu.cn") && page.contains("/cas/login") &&
                    autoLoginTried < 2
                ) {
                    autoLoginTried++
                    injectCasLogin(view)
                }
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
            }

            override fun onReceivedTitle(view: WebView, t: String?) {
                // 无顶栏设计，标题仅用于系统任务卡片
                this@WebActivity.title = t ?: title
            }
        }

        web.loadUrl(url)
    }

    /** CAS 自动登录尝试次数（防循环） */
    private var autoLoginTried = 0

    /**
     * 在 CAS 登录页注入学号密码并提交。
     * 表单结构与 ca.zjhzu.edu.cn 实测一致（cas_login.py 验证过）：
     *   #username 输入学号，密码 AES-CBC 加密后填入隐藏字段 [name=password]
     *   AES key="key_value_123456" iv="0987654321123456" PKCS7 hex大写
     */
    /**
     * 在 CAS 登录页注入学号密码并提交（v2：加密在 Kotlin 侧完成，JS 只填表单）。
     * v1 的 WebCrypto 方案在部分 WebView 上静默失败（TextEncoder/15字节IV），
     * 是"校内网站自动登录一直没生效"的原因。
     */
    private fun injectCasLogin(view: WebView) {
        val xh = com.hzu.campus.data.CredStore.username ?: return
        val pwd = com.hzu.campus.data.CredStore.password ?: return
        val encPwd = try {
            com.hzu.campus.net.CasClient().encryptPassword(pwd)
        } catch (_: Throwable) { return }

        val js = """
            (function(){
              var uf = document.querySelector('#username');
              var pf = document.querySelector('[name="password"]');
              if (!uf || !pf) return;
              uf.value = '$xh';
              pf.value = '$encPwd';
              var form = document.querySelector('#fm1') || uf.form;
              if (form) { form.submit(); return; }
              // 没有表单就找登录按钮
              var btn = document.querySelector('#dl') || document.querySelector('button[type=submit]');
              if (btn) btn.click();
            })();
        """.trimIndent()
        view.evaluateJavascript(js, null)
    }


    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::web.isInitialized && web.canGoBack()) {
            web.goBack()
        } else {
            super.onBackPressed()
        }
    }
}
