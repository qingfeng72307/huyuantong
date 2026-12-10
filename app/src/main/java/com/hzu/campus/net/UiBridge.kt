package com.hzu.campus.net

import android.content.Context
import android.content.Intent
import kotlinx.serialization.json.Json
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.hzu.campus.data.CampusSites
import com.hzu.campus.data.LifeService
import com.hzu.campus.ui.WebActivity
import kotlinx.serialization.json.*
import kotlinx.coroutines.*

/**
 * 界面导航与本地能力桥（不含账号数据）。
 * 单独拆出来，避免 Bridge.kt 继续膨胀。
 */
class UiBridge(private val ctx: Context, private val web: WebView) {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private fun reply(cb: String, json: String) {
        web.post { web.evaluateJavascript("window.__api && window.__api('$cb', $json)", null) }
    }

    private fun ok(cb: String, payload: String) =
        reply(cb, """{"ok":true,"data":$payload}""")

    private fun fail(cb: String, msg: String) {
        reply(cb, """{"ok":false,"error":${JsonPrimitive(msg)}}""")
    }

    @JavascriptInterface
    fun api(path: String, body: String, cb: String) {
        scope.launch {
            try {
                when (path) {
                    "/notificationSettings" -> {
                        if (android.os.Build.VERSION.SDK_INT >= 33 &&
                            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
                            ctx is android.app.Activity &&
                            !com.hzu.campus.data.CredStore.raw.getBoolean("notification_permission_asked", false)) {
                            com.hzu.campus.data.CredStore.raw.edit().putBoolean("notification_permission_asked", true).apply()
                            ctx.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 2001)
                        } else {
                            val intent = if (android.os.Build.VERSION.SDK_INT >= 26) {
                                val appAllowed = androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()
                                Intent(if (appAllowed) android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
                                    else android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                                    .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, if (Json.parseToJsonElement(body.ifBlank { "{}" }).jsonObject["channel"]?.jsonPrimitive?.contentOrNull == "balance")
                                        com.hzu.campus.ui.BalanceAlerts.CHANNEL else com.hzu.campus.ui.ClassReminder.CHANNEL_ID)
                            } else Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:" + ctx.packageName))
                            ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                        ok(cb, "{}")
                    }
                    "/exactAlarmSettings" -> {
                        if (android.os.Build.VERSION.SDK_INT >= 31) {
                            ctx.startActivity(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                android.net.Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                        ok(cb, "{}")
                    }
                    "/sites" -> ok(cb, sitesJson())
                    "/netStatus" -> {
                        val r = java.util.concurrent.CompletableFuture<CampusNetwork.Result>()
                        kotlin.concurrent.thread { r.complete(CampusNetwork.probe(ctx)) }
                        val res = r.get(6, java.util.concurrent.TimeUnit.SECONDS)
                        ok(cb, buildJsonObject {
                            put("state", res.state.name)
                            put("detail", res.detail)
                            put("hint", res.hint)
                        }.toString())
                    }
                    "/openSite" -> {
                        val o = Json.parseToJsonElement(body).jsonObject
                        val url = o["url"]?.jsonPrimitive?.contentOrNull ?: ""
                        val title = o["title"]?.jsonPrimitive?.contentOrNull ?: "校内网站"
                        if (url.isBlank()) { fail(cb, "缺少网址"); return@launch }
                        openWeb(url, title)
                        ok(cb, """{"opened":true}""")
                    }
                    "/cxLogin" -> {
                        ctx.startActivity(Intent(ctx, com.hzu.campus.ui.CxLoginActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        ok(cb, """{"opened":true}""")
                    }
                    "/yxyLogin" -> {
                        ctx.startActivity(Intent(ctx, com.hzu.campus.ui.YxyLoginActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        ok(cb, """{"opened":true}""")
                    }
                    "/zfWebLogin" -> {
                        // 用 startActivityForResult 等价物：ZfWebLoginActivity 保存成功
                        // 会 setResult(RESULT_OK)，MainActivity.onActivationResult 收到后
                        // 调 Bridge 的 webloginDone 激活绑定。
                        com.hzu.campus.ui.WebLoginLauncher.launch(ctx)
                        ok(cb, """{"opened":true}""")
                    }
                    "/cacheInfo" -> ok(cb, """{"bytes":${com.hzu.campus.ui.WebCacheJanitor.usage(ctx)}}""")
                    "/clearCache" -> {
                        val freed = com.hzu.campus.ui.WebCacheJanitor.deepClean(ctx)
                        ok(cb, """{"freed":$freed}""")
                    }
                    "/miuiCheck" -> {
                        val brand = android.os.Build.BRAND ?: ""
                        val manu = android.os.Build.MANUFACTURER ?: ""
                        val miui = brand.contains("xiaomi", true) || brand.contains("redmi", true) ||
                                brand.contains("mi", true) && manu.contains("xiaomi", true)
                        ok(cb, """{"miui":$miui,"brand":"$brand"}""")
                    }
                    "/openWechat" -> {
                        // 微信小程序无法从外部深链：拉起微信主界面（会话列表），
                        // 提示用户在微信顶部搜索小程序名。search 参数用于提示文案。
                        val okWx = LifeService.launchApp(ctx, LifeService.PKG_WECHAT)
                        if (okWx) ok(cb, """{"opened":"wechat"}""")
                        else fail(cb, "没有安装微信")
                    }
                    "/openWechatTicket" -> {
                        val o = Json.parseToJsonElement(body).jsonObject
                        val ticket = o["ticket"]?.jsonPrimitive?.contentOrNull ?: ""
                        if (ticket.isBlank()) { fail(cb, "缺少小程序口令"); return@launch }
                        // 把口令放进剪贴板：微信打开后会自动检测剪贴板里的小程序口令并弹出
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE)
                                as? android.content.ClipboardManager
                        if (cm == null) { fail(cb, "无法访问剪贴板"); return@launch }
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("wxapp", ticket))
                        val okWx = LifeService.launchApp(ctx, LifeService.PKG_WECHAT)
                        if (okWx) {
                            android.widget.Toast.makeText(
                                ctx, "已复制口令，打开微信后会弹出「跃动湖院」",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                            ok(cb, """{"opened":"wechat"}""")
                        } else {
                            fail(cb, "没有安装微信")
                        }
                    }
                    "/pinWidget" -> {
                        val i = Intent(ctx, com.hzu.campus.ui.PinWidgetActivity::class.java)
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(i)
                        ok(cb, """{"opened":true}""")
                    }
                    "/cxSendSms" -> {
                        val phone = Json.parseToJsonElement(body).jsonObject["phone"]?.jsonPrimitive?.contentOrNull ?: ""
                        if (phone.isBlank()) throw IllegalArgumentException("手机号不能为空")
                        val i = Intent(ctx, com.hzu.campus.ui.CxSmsActivity::class.java)
                        i.putExtra("phone", phone)
                        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        ok(cb, """{"opened":true}""")
                    }
                    "/openAtrust" -> {                        // 优先拉起 aTrust 客户端（它自己记着密码，开隧道一键）；
                        // 没装则退回网页版入口
                        val okApp = LifeService.launchApp(ctx, LifeService.PKG_ATRUST)
                        if (okApp) {
                            ok(cb, """{"opened":"app"}""")
                        } else {
                            ctx.startActivity(
                                Intent(ctx, com.hzu.campus.ui.WebActivity::class.java)
                                    .putExtra(com.hzu.campus.ui.WebActivity.EXTRA_URL, CampusSites.ATRUST_PORTAL)
                                    .putExtra(com.hzu.campus.ui.WebActivity.EXTRA_TITLE, "aTrust 网页版")
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                            ok(cb, """{"opened":"web"}""")
                        }
                    }
                    "/openAlipayMini" -> {
                        val o = Json.parseToJsonElement(body).jsonObject
                        val appId = o["appId"]?.jsonPrimitive?.contentOrNull ?: ""
                        val page = o["page"]?.jsonPrimitive?.contentOrNull ?: ""
                        val query = o["query"]?.jsonPrimitive?.contentOrNull ?: ""
                        val fallback = o["fallback"]?.jsonPrimitive?.contentOrNull ?: ""
                        if (appId.isBlank()) { fail(cb, "缺少 appId"); return@launch }
                        // alipays://platformapi/startapp?appId=xxx&page=xxx&query=xxx
                        val sb = StringBuilder("alipays://platformapi/startapp?appId=").append(appId)
                        if (page.isNotBlank()) {
                            sb.append("&page=").append(java.net.URLEncoder.encode(page, "UTF-8"))
                        }
                        if (query.isNotBlank()) {
                            sb.append("&query=").append(java.net.URLEncoder.encode(query, "UTF-8"))
                        }
                        val launched = LifeService.openRaw(ctx, sb.toString())
                        if (launched) {
                            ok(cb, """{"opened":"alipay"}""")
                        } else if (fallback.isNotBlank()) {
                            if (LifeService.openRaw(ctx, fallback)) ok(cb, """{"opened":"browser"}""")
                            else fail(cb, "未找到可打开该服务的应用")
                        } else {
                            fail(cb, "没有安装支付宝")
                        }
                    }
                    "/apps" -> ok(cb, appsJson())
                    "/openApp" -> {
                        val o = Json.parseToJsonElement(body).jsonObject
                        val pkg = o["pkg"]?.jsonPrimitive?.contentOrNull ?: ""
                        val okLaunch = LifeService.launchApp(ctx, pkg)
                        if (okLaunch) ok(cb, """{"opened":true}""")
                        else fail(cb, "没有安装这个应用")
                    }
                    else -> fail(cb, "未知接口 $path")
                }
            } catch (e: Exception) {
                fail(cb, e.message ?: "失败")
            }
        }
    }

    private fun openWeb(url: String, title: String) {
        ctx.startActivity(
            Intent(ctx, WebActivity::class.java)
                .putExtra(WebActivity.EXTRA_URL, url)
                .putExtra(WebActivity.EXTRA_TITLE, title)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun sitesJson(): String = buildJsonObject {
        put("atrust", CampusSites.ATRUST_PORTAL)
        put("items", JsonArray(CampusSites.verified.map { s ->
            buildJsonObject {
                put("name", s.name)
                put("url", s.url)
                put("desc", s.desc)
                put("emoji", s.emoji)
                put("needLogin", s.needLogin)
            }
        }))
    }.toString()

    private fun appsJson(): String {
        val apps = listOf(
            Triple("支付宝", LifeService.PKG_ALIPAY, "🅰️"),
            Triple("微信", LifeService.PKG_WECHAT, "💬"),
            Triple("U净", LifeService.PKG_UJING, "💧"),
            Triple("趣智校园", LifeService.PKG_QUZHI, "🚿"),
            Triple("易校园", LifeService.PKG_YIXIAOYUAN, "⚡"),
            Triple("学习通", LifeService.PKG_CHAOXING, "📖"),
            Triple("aTrust", LifeService.PKG_ATRUST, "🔐")
        )
        return buildJsonObject {
            put("items", JsonArray(apps.map { (name, pkg, emoji) ->
                buildJsonObject {
                    put("name", name)
                    put("pkg", pkg)
                    put("emoji", emoji)
                    put("installed", LifeService.isInstalled(ctx, pkg))
                }
            }))
        }.toString()
    }
}
