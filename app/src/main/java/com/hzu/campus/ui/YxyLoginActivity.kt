package com.hzu.campus.ui

import android.annotation.SuppressLint
import android.content.ClipboardManager
import com.hzu.campus.R
import android.os.Bundle
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.hzu.campus.data.CredStore
import com.hzu.campus.net.YxyClient
import kotlin.concurrent.thread

/**
 * 易校园登录页 —— 手机号 + 短信验证码，App 内直接登录（无需抓包）。
 *
 * 协议（2026-11-27 实测打通）：securityToken → 发短信 → 验证码登录 → OAuth 换 shiroJID。
 * 登录后持久化 ymId+token+deviceId，之后 App 每次启动静默续期，用户全程无感。
 * 旧的抓包粘贴 shiroJID 方式仍保留（兜底）。
 */
class YxyLoginActivity : AppCompatActivity() {

    private val yxy = YxyClient()
    private lateinit var phoneInput: EditText
    private lateinit var codeInput: EditText
    private lateinit var smsBtn: TextView
    private lateinit var loginBtn: TextView
    private lateinit var hint: TextView
    private lateinit var legacyInput: EditText
    private lateinit var legacySection: LinearLayout

    private var smsSending = false

    @SuppressLint("SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val scroll = ScrollView(this).apply { setBackgroundColor(getColor(R.color.campus_bg)) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(24) + statusBarHeight(), dp(22), dp(30))
        }

        fun head(text: String, size: Float, colorRes: Int, topPad: Int = 0): TextView =
            TextView(this).apply {
                this.text = text
                textSize = size
                setTextColor(getColor(colorRes))
                setPadding(0, dp(topPad), 0, dp(6))
            }

        fun field(tag: String, hint: String, inputType: Int): EditText = EditText(this).apply {
            this.hint = hint
            this.tag = tag
            textSize = 15f
            setInputType(inputType)
            setSingleLine()
            setBackgroundColor(getColor(R.color.campus_card))
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        root.addView(head("易校园水电 · 登录", 22f, R.color.campus_text))
        root.addView(head(
            "用易校园 App 的手机号登录，和官方 App 同一个账号。绑定后可查寝室水电，官方端可能需要重新登录。仅缴费可直接使用易校园。",
            13f, R.color.campus_sub, 8
        ))

        // ---- 手机号 ----
        root.addView(head("手机号", 16f, R.color.campus_text, 20))
        phoneInput = field("phoneIn", "易校园注册手机号", android.text.InputType.TYPE_CLASS_PHONE)
        root.addView(phoneInput, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        // ---- 短信验证码 ----
        root.addView(head("短信验证码", 16f, R.color.campus_text, 16))
        val codeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        codeInput = field("codeIn", "6 位验证码", android.text.InputType.TYPE_CLASS_NUMBER)
        codeInput.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        codeRow.addView(codeInput)

        smsBtn = TextView(this).apply {
            text = "获取验证码"
            textSize = 13f
            setTextColor(getColor(R.color.campus_on_accent))
            gravity = Gravity.CENTER
            setBackgroundColor(getColor(R.color.campus_accent))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            val lp = LinearLayout.LayoutParams(-2, -2)
            lp.leftMargin = dp(10)
            layoutParams = lp
            setOnClickListener { sendSms() }
        }
        codeRow.addView(smsBtn)
        root.addView(codeRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        // ---- 登录按钮 ----
        loginBtn = TextView(this).apply {
            text = "登录"
            textSize = 15f
            setTextColor(getColor(R.color.campus_on_accent))
            gravity = Gravity.CENTER
            setPadding(0, dp(13), 0, dp(13))
            setBackgroundColor(getColor(R.color.campus_accent))
            setOnClickListener { loginByCode() }
        }
        root.addView(loginBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })

        hint = TextView(this).apply {
            textSize = 12f
            setTextColor(getColor(R.color.campus_sub))
            setPadding(0, dp(10), 0, 0)
        }
        root.addView(hint)

        // ---- 兜底：抓包粘贴（折叠在底部，默认收起） ----
        val legacyToggle = TextView(this).apply {
            text = "登录不了？改用抓包凭证粘贴 ▸"
            textSize = 12f
            setTextColor(getColor(R.color.campus_accent))
            setPadding(0, dp(18), 0, dp(4))
            setOnClickListener {
                legacySection.visibility =
                    if (legacySection.visibility == LinearLayout.VISIBLE) LinearLayout.GONE
                    else LinearLayout.VISIBLE
            }
        }
        root.addView(legacyToggle)

        legacySection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = LinearLayout.GONE
        }
        legacySection.addView(head("粘贴 shiroJID（HttpCanary 抓包获取）", 14f, R.color.campus_sub, 8))
        legacyInput = EditText(this).apply {
            hint = "shiroJID=xxxxxxxx-xxxx-...（整段 Cookie 也行）"
            textSize = 13f
            setSingleLine()
            setBackgroundColor(getColor(R.color.campus_card))
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        legacySection.addView(legacyInput, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val saveBtn = TextView(this).apply {
            text = "验证并保存凭证"
            textSize = 14f
            setTextColor(getColor(R.color.campus_on_accent))
            gravity = Gravity.CENTER
            setPadding(0, dp(11), 0, dp(11))
            setBackgroundColor(getColor(R.color.campus_sub))
            setOnClickListener { verifyAndSaveLegacy() }
        }
        legacySection.addView(saveBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        root.addView(legacySection)

        root.addView(head(
            "隐私说明：登录凭据只保存在本机（加密存储），本 App 没有服务器，开发者看不到。",
            12f, R.color.campus_sub, 24
        ))

        scroll.addView(root)
        setContentView(scroll)

        // 已有协议登录态：显示手机号
        CredStore.yxyPhone?.takeIf { it.isNotBlank() }?.let {
            phoneInput.setText(it)
        }
    }

    /** 获取短信验证码（后台线程调协议，UI 显示倒计时） */
    private fun sendSms() {
        val phone = phoneInput.text?.toString()?.trim().orEmpty()
        if (phone.length != 11) {
            showHint("请输入 11 位手机号", R.color.campus_warn)
            return
        }
        if (smsSending) return
        smsSending = true
        smsBtn.text = "发送中…"
        thread {
            val result = runCatching {
                // Bridge 里同样的流程：securityToken → 发短信（中间态存 CredStore）
                val deviceId = CredStore.yxyDeviceId ?: java.util.UUID.randomUUID().toString().uppercase()
                val (st, _) = yxy.getSecurityToken(deviceId)
                yxy.sendLoginSms(deviceId, st, phone)
                Triple(deviceId, st, phone)
            }

            runOnUiThread {
                smsSending = false
                result.fold(onSuccess = { (deviceId, st, ph) ->
                    CredStore.raw.edit()
                        .putString("yxy_sms_st", st)
                        .putString("yxy_sms_device", deviceId)
                        .putString("yxy_sms_phone", ph)
                        .putLong("yxy_sms_at", System.currentTimeMillis())
                        .apply()
                    showHint("验证码已发送，请查收短信", R.color.campus_success)
                    startCountdown(60)
                }, onFailure = { e ->
                    smsBtn.text = "获取验证码"
                    showHint(e.message ?: "发送失败", R.color.campus_danger)
                })
            }
        }
    }

    /** 验证码登录：loginByCode → exchangeShiroJid → 持久化 */
    private fun loginByCode() {
        val code = codeInput.text?.toString()?.trim().orEmpty()
        if (code.isBlank()) {
            showHint("先填验证码", R.color.campus_warn)
            return
        }
        loginBtn.isClickable = false
        loginBtn.text = "登录中…"
        thread {
            val result = runCatching {
                val deviceId = CredStore.raw.getString("yxy_sms_device", null)
                    ?: throw IllegalStateException("请先获取验证码")
                val phone = CredStore.raw.getString("yxy_sms_phone", null) ?: ""
                val session = yxy.loginByCode(deviceId, phone, code)
                val shiroJid = yxy.exchangeShiroJid(session)
                Triple(session, shiroJid, phone)
            }

            runOnUiThread {
                loginBtn.isClickable = true
                loginBtn.text = "登录"
                result.fold(onSuccess = { (session, shiroJid, phone) ->
                    CredStore.yxyYmId = session.ymId
                    CredStore.yxyToken = session.token
                    CredStore.yxyDeviceId = session.deviceId
                    CredStore.yxyPhone = phone
                    CredStore.yxyCookie = shiroJid
                    CredStore.yxyCookieAt = System.currentTimeMillis()
                    CredStore.raw.edit()
                        .remove("yxy_sms_st").remove("yxy_sms_device").remove("yxy_sms_phone").apply()
                    Toast.makeText(this, "登录成功", Toast.LENGTH_LONG).show()
                    setResult(RESULT_OK)
                    finish()
                }, onFailure = { e ->
                    showHint(e.message ?: "登录失败", R.color.campus_danger)
                })
            }
        }
    }

    /** 兜底：抓包粘贴 shiroJID 验证保存 */
    private fun verifyAndSaveLegacy() {
        val raw = legacyInput.text?.toString()?.trim().orEmpty()
        if (raw.isBlank()) {
            // 尝试剪贴板
            val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = cm?.primaryClip
            if (clip != null && clip.itemCount > 0) {
                val text = clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
                val jid = Regex("shiroJID=([0-9a-fA-F-]{8,})").find(text)?.groupValues?.getOrNull(1)
                    ?: Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
                        .find(text.trim())?.value
                if (jid != null) {
                    legacyInput.setText(jid)
                    return
                }
            }
            showHint("粘贴凭证或点登录方式", R.color.campus_warn)
            return
        }
        thread {
            val outcome = runCatching {
                yxy.setShiroJid(raw)
                yxy.fetchRooms()
            }
            runOnUiThread {
                outcome.fold(onSuccess = { rooms ->
                    CredStore.yxyCookie = Regex("shiroJID=([0-9a-fA-F-]{8,})").find(raw)?.groupValues?.getOrNull(1)
                        ?: raw.trim()
                    CredStore.yxyCookieAt = System.currentTimeMillis()
                    val msg = if (rooms.isEmpty()) "凭证已保存" else "绑定成功：${rooms.first().label}"
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    setResult(RESULT_OK)
                    finish()
                }, onFailure = { e ->
                    showHint(e.message ?: "验证失败", R.color.campus_danger)
                })
            }
        }
    }

    private fun startCountdown(sec: Int) {
        var left = sec
        smsBtn.isClickable = false
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val tick = object : Runnable {
            override fun run() {
                if (left <= 0) {
                    smsBtn.text = "获取验证码"
                    smsBtn.isClickable = true
                    return
                }
                smsBtn.text = "${left}s"
                left--
                handler.postDelayed(this, 1000)
            }
        }
        handler.post(tick)
    }

    private fun showHint(text: String, colorRes: Int) {
        hint.text = text
        hint.setTextColor(getColor(colorRes))
    }

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }
}
