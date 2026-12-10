package com.hzu.campus.net

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Deterministic response handling; never expose an upstream HTML/error body in the UI. */
internal object LoginResponseHints {
    fun ujingJson(status: Int, text: String): JsonObject = try {
        Json.parseToJsonElement(text).jsonObject
    } catch (cause: Exception) {
        if (status == 401) throw UjingClient.UjingException(
            UjingClient.UjingException.Kind.AUTH, "登录已过期，请重新登录")
        // Upstream v1.7.0 recognizes 405 and Alibaba challenge pages.
        // A generic HTML page alone can also be a proxy error, so require a challenge marker.
        if (status == 405 || text.contains("data-spm", ignoreCase = true) ||
            text.contains("aliyun", ignoreCase = true) && text.contains("waf", ignoreCase = true)) {
            throw UjingClient.UjingException(UjingClient.UjingException.Kind.NETWORK,
                "U净服务器风控暂时拦截了请求，请等 3-5 分钟再试；不要频繁点「获取验证码」")
        }
        throw UjingClient.UjingException(UjingClient.UjingException.Kind.PARSE,
            "U净服务暂时返回异常内容，请稍后重试", cause)
    }

    fun missingCasForm(page: String): String = when {
        page.contains("aTrust", ignoreCase = true) ->
            "校外访问被 aTrust 拦截：请先打开 aTrust 并连接隧道，或连接校园网 Wi-Fi 后重试"
        page.contains("404") || page.contains("Not Found", ignoreCase = true) ->
            "校外无法直达教务（页面 404）：请先打开 aTrust 连接隧道，或连接校园网 Wi-Fi"
        page.isBlank() -> "教务页面加载为空：请检查网络（校外需先开 aTrust 或连校园网）"
        else -> "登录页加载异常（校外访问需先开 aTrust 或连校园网 Wi-Fi）"
    }
}
