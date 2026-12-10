package com.hzu.campus.ui

import android.annotation.SuppressLint
import com.hzu.campus.R
import android.os.Bundle
import android.view.Gravity
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.hzu.campus.data.CredStore

/**
 * 学习通登录容器。
 *
 * 用户在系统自己的登录页完成登录（密码 / 手机号 / 扫码都行），
 * 我们只在跳回 i.chaoxing.com 之后把 Cookie 抄下来，之后原生复用。
 *
 * 这样做的好处：
 *   ✅ 不接触密码
 *   ✅ 不用处理二次验证/滑块
 *   ✅ 用户随时可以在学习通 App 里改密码，这里不受影响
 */
class CxLoginActivity : AppCompatActivity() {

    companion object {
        const val GOAL_HOST = "chaoxing.com"
    }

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
            databaseEnabled = true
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
            text = "登录后自动返回"
            textSize = 12f
            setTextColor(getColor(R.color.campus_sub))
        }
        val close = TextView(this).apply {
            text = "关闭"
            textSize = 13f
            setTextColor(getColor(R.color.campus_danger))
            setPadding(dp(14), dp(6), dp(4), dp(6))
            setOnClickListener { finish() }
        }
        bar.addView(tip, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(close)
        root.addView(bar, FrameLayout.LayoutParams(-1, -2).apply { gravity = Gravity.TOP })

        setContentView(root)

        var saved = false
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                val u = url ?: return
                if (saved) return
                // 登录成功的标志：落到 i.chaoxing.com 且能拿到 _uid
                if (!u.contains("passport2.chaoxing.com")) {
                    val cookies = CookieManager.getInstance().getCookie(u) ?: ""
                    if (cookies.contains("_uid=") || cookies.contains("UID=")) {
                        saved = true
                        // 保存 Cookie 后跳到收件箱页"热身"：让 notice 域也建立会话，
                        // 否则原生侧用这些 Cookie 调收件箱接口会因缺 notice 域 Cookie 而空
                        CredStore.cxCookie = cookies
                        CredStore.cxCookieAt = System.currentTimeMillis()
                        CookieManager.getInstance().flush()
                        tip.text = "登录成功，正在同步收件箱会话…"
                        view.postDelayed({
                            web.loadUrl("https://notice.chaoxing.com/mobile/#/box")
                            // 收件箱页加载完成后再关（onPageFinished 二次触发）
                            savedByWarmup = true
                        }, 600)
                    }
                } else if (savedByWarmup && u.contains("notice.chaoxing.com")) {
                    // 收件箱会话已建立，把 notice 域的 cookie 合并进去
                    val noticeCookie = CookieManager.getInstance().getCookie("https://notice.chaoxing.com/") ?: ""
                    val all = listOfNotNull(
                        CredStore.cxCookie,
                        noticeCookie.takeIf { it.isNotBlank() }
                    ).joinToString("; ")
                    CredStore.cxCookie = all
                    CookieManager.getInstance().flush()
                    Toast.makeText(this@CxLoginActivity, "绑定成功", Toast.LENGTH_SHORT).show()
                    setResult(RESULT_OK)
                    finish()
                }
            }
        }

        web.loadUrl("https://passport2.chaoxing.com/login?fid=&refer=")
    }

    private var savedByWarmup = false

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::web.isInitialized && web.canGoBack()) web.goBack() else super.onBackPressed()
    }
}
