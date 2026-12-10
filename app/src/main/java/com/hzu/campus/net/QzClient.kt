package com.hzu.campus.net

import kotlinx.serialization.json.*
import okhttp3.*
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 趣智校园（凯路创新）客户端 —— 只读能力。
 *
 * 能力边界（来自公开逆向文档 linyu/API-qzxy.md，2026-11 实测可达）：
 *   ✅ 密码登录（MD5 后 10 位大写）
 *   ✅ 钱包余额 /account/wallet
 *   ✅ 一卡通余额 /settlement/campus/userInfo（需已签约免密）
 *   ✅ 月账单 /order/query/account/bill/list（近 3 个月）
 *   ❌ 开阀/关阀/结算 —— 不做。控制设备属于资金操作，且有"用户看到已关但水还在流"的坑。
 *
 * 坑（文档明确警告）：
 *   1. telephone 和 telPhone 必须都传，值相同
 *   2. 挤号：同账号别处登录会话失效 → 关键词检测
 *   3. HTTP 200 里藏 errorCode，不能只看 HTTP 状态
 */
class QzClient {

    companion object {
        private const val BASE = "https://v3-api.china-qzxy.cn"
        private const val UA = "okhttp/4.12.0"
        private const val VERSION = "6.5.28"
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    class QzException(val kind: Kind, message: String, cause: Throwable? = null) :
        Exception(message, cause) {
        enum class Kind { AUTH, NETWORK, PARSE }
    }

    // ---------------- 会话 ----------------

    data class Session(
        val loginCode: String,
        val userId: String,
        val accountId: String,
        val projectId: String,
        val telephone: String,
        val name: String
    )

    private var session: Session? = null

    fun setSession(s: Session?) { session = s }
    fun getSession(): Session? = session

    fun restoreSession(json: String): Boolean {
        return try {
            val o = Json.parseToJsonElement(json).jsonObject
            val code = o.str("loginCode") ?: return false
            val uid = o.str("userId") ?: return false
            session = Session(
                loginCode = code,
                userId = uid,
                accountId = o.str("accountId") ?: "",
                projectId = o.str("projectId") ?: "",
                telephone = o.str("telephone") ?: "",
                name = o.str("name") ?: ""
            )
            true
        } catch (_: Exception) { false }
    }

    fun dumpSession(): String? = session?.let {
        buildJsonObject {
            put("loginCode", it.loginCode)
            put("userId", it.userId)
            put("accountId", it.accountId)
            put("projectId", it.projectId)
            put("telephone", it.telephone)
            put("name", it.name)
        }.toString()
    }

    // ---------------- 登录 ----------------

    /** MD5 后取后 10 位大写 —— 趣智官方 App 的加密方式 */
    fun encryptPassword(password: String): String {
        val md5 = MessageDigest.getInstance("MD5")
            .digest(password.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return if (md5.length >= 10) md5.substring(md5.length - 10).uppercase()
        else md5.uppercase()
    }

    /** 密码登录 */
    fun login(telephone: String, password: String): Session {
        pathIsLogin.set(true)
        val form = FormBody.Builder()
            .add("telephone", telephone)
            .add("password", encryptPassword(password))
            .add("phoneSystem", "android")
            .add("type", "0")
            .add("version", VERSION)
            .build()

        val resp = post("/user/login", form)
        val o = parseJson(resp)
        return sessionFrom(o, telephone)
    }

    /**
     * 短信验证码登录第一步：发验证码。
     * secret 是本地可算的签名：MD5(手机号前3位 + 手机号后4位 + "klcx")
     */
    fun sendSmsCode(telephone: String): Boolean {
        if (telephone.length != 11) throw QzException(QzException.Kind.AUTH, "手机号格式不对")
        val secret = md5Hex(telephone.substring(0, 3) + telephone.substring(7) + "klcx")
        val url = HttpUrl.Builder()
            .scheme("https").host("v3-api.china-qzxy.cn")
            .encodedPath("/user/verification/code/get")
            .addQueryParameter("telephone", telephone)
            .addQueryParameter("typeId", "3")
            .addQueryParameter("platform", "1")
            .addQueryParameter("secret", secret)
            .build()
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        val resp = try { http.newCall(req).execute() } catch (e: Exception) {
            throw QzException(QzException.Kind.NETWORK, "网络不通", e)
        }
        val body = checkBody(resp.use { it.body?.string() ?: "" }, resp.code)
        val o = parseJson(body)
        return o["success"]?.jsonPrimitive?.booleanOrNull ?: false
    }

    /** 短信验证码登录第二步：提交验证码，返回与密码登录一致 */
    fun loginWithSms(telephone: String, smsCode: String): Session {
        pathIsLogin.set(true)
        val form = FormBody.Builder()
            .add("telephone", telephone)
            .add("smsCode", smsCode)
            .add("type", "5")
            .add("phoneSystem", "android")
            .add("version", VERSION)
            .build()

        val resp = post("/user/registerAndLogin", form)
        val o = parseJson(resp)
        return sessionFrom(o, telephone)
    }

    /** 从登录响应里抠会话（两种登录共用） */
    private fun sessionFrom(o: JsonObject, telephone: String): Session {
        val data = o["data"]?.jsonObject
            ?: throw QzException(QzException.Kind.AUTH, errMsg(o) ?: "登录失败")

        val s = Session(
            loginCode = data.str("loginCode")
                ?: throw QzException(QzException.Kind.AUTH, "服务端没有返回登录凭证"),
            userId = data.str("userId") ?: "",
            accountId = data["userAccount"]?.jsonObject?.str("accountId") ?: "",
            projectId = data["userAccount"]?.jsonObject?.str("projectId") ?: "",
            telephone = telephone,
            name = data["userAccount"]?.jsonObject?.str("name") ?: ""
        )
        session = s
        return s
    }

    /** 32 位小写 MD5 */
    private fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    // ---------------- 查询 ----------------

    /** 钱包余额 */
    fun wallet(): Wallet {
        val resp = get("/account/wallet")
        val o = parseJson(resp)
        val data = o["data"]?.jsonObject ?: throw QzException(QzException.Kind.PARSE, "余额返回异常")
        return Wallet(
            money = data.str("money") ?: "--",
            real = data.str("accountRealMoney") ?: "0",
            given = data.str("accountGivenMoney") ?: "0"
        )
    }

    /** 一卡通真实余额（需已签约免密支付；未签约会缺字段） */
    fun campusCard(): String? = try {
        val resp = get("/settlement/campus/userInfo")
        val o = parseJson(resp)
        o["data"]?.jsonObject?.str("amount")
    } catch (_: Exception) { null }

    /**
     * 指定月份账单（三路合并）：
     *   1. 默认项目 billRequestType=2（钱包充值的用水）
     *   2. 每个关联项目 billRequestType=0（公寓热水表挂在这里）
     *      —— 跨项目查询必须用「该项目对应的 accountId/projectId」，
     *         通过 /user/project/list 拿到后逐项目查。
     * 按 orderId 去重。
     */
    fun bills(month: String): List<Bill> {
        val out = linkedMapOf<String, Bill>()

        fun parseBills(resp: String): List<Bill> {
            val o = parseJson(resp)
            val arr = o["data"]?.jsonArray ?: return emptyList()
            return arr.mapNotNull { e ->
                val bill = (e as? JsonObject)?.get("consumeBillDTO")?.jsonObject
                    ?: return@mapNotNull null
                Bill(
                    orderId = bill.str("orderId") ?: "",
                    date = bill.str("consumeDate") ?: "",
                    money = bill.str("consumeMoney") ?: "0",
                    desc = bill.str("description") ?: ""
                )
            }
        }

        // 🔴 实测（2026-11-27）：热水表记录只出现在
        //    billRequestType=0，默认项目也要查 0 和 2 两种！
        //    type=2 → 钱包消费 11 条；type=0 → 热水表 22 条（含重复 orderId）。
        for (t in listOf("2", "0")) {
            try {
                parseBills(get("/order/query/account/bill/list?month=$month&billRequestType=$t"))
                    .forEach { b ->
                        if (b.orderId.isNotBlank()) out.putIfAbsent(b.orderId, b)
                        else out.putIfAbsent("${b.date}|${b.money}", b)
                    }
            } catch (_: Exception) { }
        }

        // 关联项目（非默认）逐个查 type=0
        val projects = try {
            val resp = get("/user/project/list")
            val o = parseJson(resp)
            o["data"]?.jsonArray ?: JsonArray(emptyList())
        } catch (_: Exception) { JsonArray(emptyList()) }

        projects.forEach { e ->
            val po = (e as? JsonObject) ?: return@forEach
            val pid = po.str("projectId") ?: return@forEach
            val aid = po.str("accountId") ?: return@forEach
            if (pid == session?.projectId && aid == session?.accountId) return@forEach

            val saved = session ?: return@forEach
            session = Session(
                loginCode = saved.loginCode, userId = saved.userId,
                accountId = aid, projectId = pid,
                telephone = saved.telephone, name = saved.name
            )
            try {
                for (t in listOf("2", "0")) {
                    parseBills(get("/order/query/account/bill/list?month=$month&billRequestType=$t"))
                        .forEach { b ->
                            if (b.orderId.isNotBlank()) out.putIfAbsent(b.orderId, b)
                            else out.putIfAbsent("${b.date}|${b.money}", b)
                        }
                }
            } catch (_: Exception) { }
            session = saved
        }

        return out.values.toList()
    }

    /** 本月 + 上月账单，含月合计；并算「上次用水」和「本周用水」（周一起）。 */
    fun recentBills(): BillReport {
        val cal = java.util.Calendar.getInstance()
        fun fmt(c: java.util.Calendar): String =
            "%04d-%02d".format(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1)

        val thisMonth = bills(fmt(cal))
        cal.add(java.util.Calendar.MONTH, -1)
        val lastMonth = bills(fmt(cal))

        fun sum(list: List<Bill>): Double =
            list.sumOf { it.money.toDoubleOrNull() ?: 0.0 }

        val now = java.util.Calendar.getInstance()
        fun fmt2(c: java.util.Calendar): String =
            "%04d-%02d".format(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1)

        // ---- 上次用水：全部账单里时间最新的一条 ----
        val all = thisMonth + lastMonth
        val last = all.maxByOrNull { it.date }

        // ---- 本周（本周一 00:00 起）----
        val weekCal = (now.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.DAY_OF_WEEK, java.util.Calendar.MONDAY)
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val weekStart = weekCal.timeInMillis
        var weekSum = 0.0
        var weekCount = 0
        for (b in all) {
            val t = parseBillTime(b.date) ?: continue
            if (t >= weekStart) { weekSum += b.money.toDoubleOrNull() ?: 0.0; weekCount++ }
        }

        return BillReport(
            thisMonthLabel = fmt2(now),
            thisMonthSum = sum(thisMonth),
            thisMonth = thisMonth.take(30),
            lastMonthLabel = fmt2(cal),
            lastMonthSum = sum(lastMonth),
            lastMonth = lastMonth.take(20),
            lastTime = last?.date ?: "",
            lastMoney = last?.money ?: "",
            weekSum = weekSum,
            weekCount = weekCount
        )
    }

    /** 账单时间 "yyyy-MM-dd HH:mm:ss" → 毫秒；解析不出返回 null。 */
    private fun parseBillTime(s: String): Long? = try {
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA).parse(s)?.time
    } catch (_: Exception) { null }

    // ---------------- HTTP ----------------

    private fun authParams(): List<Pair<String, String>> {
        val s = session ?: throw QzException(QzException.Kind.AUTH, "还没登录趣智")
        return listOf(
            "loginCode" to s.loginCode,
            "userId" to s.userId,
            "accountId" to s.accountId,
            "projectId" to s.projectId,
            "telephone" to s.telephone,
            "telPhone" to s.telephone,     // 🔴 两个都必须传
            "phoneSystem" to "android",
            "version" to VERSION
        )
    }

    private fun get(path: String): String {
        // 🔴 path 可能自带 query（如 /order/query/account/bill/list?month=...&billRequestType=0）。
        //    encodedPath 不接受 '?'——之前直接把整串塞进去，build() 抛异常被上层
        //    catch 吞掉，账单接口就永远返回空（余额接口 path 无 query 所以正常）。
        //    现在正确拆分 path 与已有 query，再叠加认证参数。
        val qIdx = path.indexOf('?')
        val basePath = if (qIdx >= 0) path.substring(0, qIdx) else path
        val urlBuilder = HttpUrl.Builder()
            .scheme("https").host("v3-api.china-qzxy.cn")
            .encodedPath(basePath)
        if (qIdx >= 0) {
            path.substring(qIdx + 1).split('&').forEach { pair ->
                if (pair.isNotBlank()) {
                    val kv = pair.split('=', limit = 2)
                    urlBuilder.addQueryParameter(
                        kv[0],
                        if (kv.size == 2) kv[1] else ""
                    )
                }
            }
        }
        authParams().forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        val req = Request.Builder().url(urlBuilder.build())
            .header("User-Agent", UA).build()
        val resp = try { http.newCall(req).execute() } catch (e: Exception) {
            throw QzException(QzException.Kind.NETWORK, "网络不通", e)
        }
        return checkBody(resp.use { it.body?.string() ?: "" }, resp.code)
    }

    private fun post(path: String, form: RequestBody): String {
        val rb = FormBody.Builder()
        // 🔴 登录接口（/user/login、/user/registerAndLogin）本身没有会话——
        //    session 就是空的。authParams() 在 session==null 时会抛
        //    「还没登录趣智」，把登录请求自己挡死（真机踩过：发验证码成功、
        //    点绑定必报这句）。所以登录路径不加认证参数，其余路径才加。
        //    ⚠️ 标记**不能在这里重置**：checkBody 靠它把登录失败的
        //       服务端原话（「手机号或密码错误」等）透传出去，
        //       提前重置就只剩「请求失败（错误码 12）」这种干巴巴的话。
        val isLogin = pathIsLogin.get() == true
        if (!isLogin) {
            authParams().forEach { (k, v) -> rb.add(k, v) }
        }
        (form as? FormBody)?.let { fb ->
            for (i in 0 until fb.size) {
                rb.add(fb.name(i), fb.value(i))
            }
        }
        val req = Request.Builder().url(BASE + path)
            .header("User-Agent", UA)
            .post(rb.build()).build()

        val resp = try { http.newCall(req).execute() } catch (e: Exception) {
            throw QzException(QzException.Kind.NETWORK, "网络不通", e)
        }
        val body = checkBody(resp.use { it.body?.string() ?: "" }, resp.code)
        // 登录成功也要把标记清掉，否则下一次查询会漏带认证参数
        if (isLogin) pathIsLogin.set(false)
        return body
    }

    /**
     * HTTP 200 里藏 errorCode；用实测校准的错误码体系判断（2026-11-26 实测）：
     *   1  = 参数校验不通过（透传）
     *   8  = 登录失效，请重新登录（→ 引导重新绑定）
     *   12 = 手机号或密码错误（透传）
     */
    private fun checkBody(body: String, code: Int): String {
        if (code == 401 || code == 403) throw QzException(QzException.Kind.AUTH, "登录已失效")
        if (code == 200 && body.contains("\"success\":false")) {
            val o = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            if (o != null) {
                val msg = o.str("errorMessage") ?: ""
                val errCode = (o["errorCode"] as? JsonPrimitive)?.contentOrNull ?: ""

                if (errCode == "8" || msg.contains("登录失效") || msg.contains("请重新登录")) {
                    throw QzException(QzException.Kind.AUTH, "趣智登录已失效，请重新绑定（可能被官方 App 挤下线）")
                }
                if (pathIsLogin.get() == true) {
                    pathIsLogin.set(false)
                    throw QzException(QzException.Kind.AUTH, msg.ifBlank { "登录失败" })
                }
                throw QzException(QzException.Kind.AUTH, msg.ifBlank { "请求失败（错误码 $errCode）" })
            }
        }
        return body
    }

    /** 标记当前请求是否为登录接口（ThreadLocal，避免跨请求污染） */
    private val pathIsLogin = object : ThreadLocal<Boolean>() { override fun initialValue() = false }

    private fun parseJson(text: String): JsonObject = try {
        Json.parseToJsonElement(text).jsonObject
    } catch (e: Exception) {
        throw QzException(QzException.Kind.PARSE, "返回格式异常", e)
    }

    private fun errMsg(o: JsonObject): String? {
        val msg = o.str("errorMessage") ?: return null
        return if (msg == "成功") null else msg
    }

    // ---------------- 模型 ----------------

    data class Wallet(val money: String, val real: String, val given: String)
    data class Bill(val orderId: String, val date: String, val money: String, val desc: String)
    data class BillReport(
        val thisMonthLabel: String, val thisMonthSum: Double, val thisMonth: List<Bill>,
        val lastMonthLabel: String, val lastMonthSum: Double, val lastMonth: List<Bill>,
        val lastTime: String = "", val lastMoney: String = "",
        val weekSum: Double = 0.0, val weekCount: Int = 0
    )
}

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
