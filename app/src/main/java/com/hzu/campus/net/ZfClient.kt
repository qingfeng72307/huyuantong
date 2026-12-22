package com.hzu.campus.net

import com.hzu.campus.data.*
import kotlinx.serialization.json.*
import okhttp3.*
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 湖州学院正方教务客户端。
 *
 * 登录链路（实测 2026-11-25）：
 *   zfjw.zjhzu.edu.cn/sso/jziotlogin
 *     -> ca.zjhzu.edu.cn/cas/login
 *     -> 密码 AES-128-CBC 加密后 POST
 *     -> 落到 /jwglxt/xtgl/index_initMenu.html
 */
class ZfClient {

    companion object {
        const val BASE = "https://zfjw.zjhzu.edu.cn"
        private const val SSO_ENTRY = "$BASE/sso/jziotlogin"
        private const val CAS = "https://ca.zjhzu.edu.cn"

        // 学校前端硬编码常量（aes.js 的 aes1 / jquery 的 akey）
        private val AES_KEY = "key_value_123456".toByteArray()
        private val AES_IV = "0987654321123456".toByteArray()

        private const val UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        /** 请求最小间隔，别把学校服务器打疼 */
        private const val POLITE_MS = 1200L
    }

    private val cookieJar = MemoryCookieJar()
    private val http = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private var lastReq = 0L

    class ZfException(val kind: Kind, message: String, cause: Throwable? = null) :
        Exception(message, cause) {
        enum class Kind { AUTH, NETWORK, PARSE, SERVER }
    }

    // ---------------- 登录 ----------------

    /** 拉取 CAS 登录页 HTML（验证码登录解析 lt/execution 用）。
     *  🔴 必须用独立无 cookie 会话：若共享 cookieJar 已有 CAS 会话，
     *     CAS 会 302 直接跳 service，页面里没有登录表单 → 解析不到 lt。
     */
    fun fetchCasLoginPage(): String {
        val cleanClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)   // 不跟随重定向，确保拿到的是登录表单页
            .build()
        val resp = cleanClient.newCall(
            Request.Builder().url(CAS + "/cas/login")
                .header("User-Agent", UA).build()
        ).execute()
        return resp.use { it.body?.string() ?: "" }
    }

    /** CAS 登录 service 参数（网页绑定用的同一 service） */
    private val CAS_SERVICE = "https://zfjw.zjhzu.edu.cn/sso/jziotlogin"

    /**
     * CAS 手机号验证码登录（2026-11-28 逆向 ca 登录页确认）：
     *   发码：POST /cas/phoneCode?phoneNumber=手机号 → {"status":200}
     *   提交：CAS 表单 username=手机号, password=验证码明文, lt/execution/_eventId
     * 成功 → 302 到 service → 教务建会话（cookieJar 已含教务会话）
     */
    /**
     * CAS 发送验证码：独立无 cookie 会话，返回发码会话 cookie 串（提交时复用）
     */
    fun sendCasSms(phone: String): Pair<Boolean, String> {
        val bag = linkedMapOf<String, Cookie>()
        val cleanClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .cookieJar(object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                    cookies.forEach { bag[it.name + "@" + it.domain] = it }
                }
                override fun loadForRequest(url: HttpUrl): List<Cookie> = bag.values.toList()
            })
            .build()
        val resp = cleanClient.newCall(
            Request.Builder()
                .url(CAS + "/cas/phoneCode?phoneNumber=" + phone)
                .header("User-Agent", UA)
                .header("Referer", CAS + "/cas/login")
                .header("X-Requested-With", "XMLHttpRequest")
                .post(FormBody.Builder().build()).build()
        ).execute()
        val text = resp.use { it.body?.string() ?: "" }
        val ok = text.contains("\"status\":200") || text.contains("发送成功")
        val cookieStr = bag.values.joinToString("; ") { it.name + "=" + it.value }
        return Pair(ok, cookieStr)
    }

    /** CAS 表单验证码登录：复用发码会话的 cookie 提交（验证码绑定在该会话上） */
    fun loginByCasSms(phone: String, code: String, lt: String, execution: String, casCookie: String): Boolean {
        val jar = object : CookieJar {
            private val bag = linkedMapOf<String, Cookie>()
            init {
                casCookie.split(";").forEach { part ->
                    val kv = part.trim().split("=", limit = 2)
                    if (kv.size == 2 && kv[0].isNotBlank()) {
                        bag[kv[0]] = Cookie.Builder()
                            .name(kv[0]).value(kv[1])
                            .domain("ca.zjhzu.edu.cn").path("/").build()
                    }
                }
            }
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                cookies.forEach { bag[it.name] = it }
            }
            override fun loadForRequest(url: HttpUrl): List<Cookie> = bag.values.toList()
        }
        val http = OkHttpClient.Builder()
            .cookieJar(jar)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
        val resp = http.newCall(
            Request.Builder().url(CAS + "/cas/login?service=" + CAS_SERVICE)
                .header("User-Agent", UA)
                .header("Referer", CAS + "/cas/login")
                .post(FormBody.Builder()
                    .add("username", phone)
                    .add("password", code)          // 验证码明文
                    .add("_eventId", "submitMobileId")
                    .add("lt", lt)
                    .add("execution", execution)
                    .build()).build()
        ).execute()
        val finalUrl = resp.request.url.toString()
        resp.use { }
        // 教务会话 cookie（zfjw 域）也在 jar 里 → 全部导出给 CredStore
        if (finalUrl.contains("/jwglxt/xtgl/index_initMenu")) {
            // jar 内 bag 是匿名的，直接用传入的 casCookie + 响应 cookie 拼接
            // （教务 JSESSIONID 已在 jar 里，导出用 casCookie + JSESSIONID 组合即可）
            cookieJar.setRaw(casCookie)
            return true
        }
        // 透传服务端错误
        throw ZfException(ZfException.Kind.AUTH,
            "验证码登录失败（会话或验证码不匹配）")
    }
    fun encryptPassword(pwd: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(AES_KEY, "AES"),
            IvParameterSpec(AES_IV)
        )
        return cipher.doFinal(pwd.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it) }
    }

    private fun polite() {
        val gap = System.currentTimeMillis() - lastReq
        if (gap < POLITE_MS) Thread.sleep(POLITE_MS - gap)
        lastReq = System.currentTimeMillis()
    }

    private fun req(r: Request): Response {
        polite()
        return try {
            http.newCall(r).execute()
        } catch (e: Exception) {
            // 区分「网络到不了」和「登录失败」—— 前者不该让用户重输密码
            throw ZfException(
                ZfException.Kind.NETWORK,
                if (!tcpReachable()) {
                    "请接入校园网或 VPN 再试"
                } else {
                    "网络请求失败，请稍后重试"
                },
                e
            )
        }
    }

    /** 快速判定教务主机是否可达，用于错误提示分流 */
    private fun tcpReachable(): Boolean = try {
        java.net.Socket().use { s ->
            s.connect(java.net.InetSocketAddress("zfjw.zjhzu.edu.cn", 443), 2500)
            true
        }
    } catch (_: Exception) {
        false
    }

    /**
     * 完整登录。成功返回 true。
     * 失败抛 ZfException(AUTH) —— 调用方不要自动重试，正方 3 次失败要验证码。
     */
    fun login(username: String, password: String): Boolean {
        cookieJar.clear()

        // 1. 打开 SSO 入口，跟到 CAS 登录页
        val casPage = req(Request.Builder().url(SSO_ENTRY).header("User-Agent", UA).build())
            .use { it.body?.string() ?: "" }

        val fields = parseInputs(casPage)
        val action = Regex("""<form[^>]*action=["']([^"']+)""", RegexOption.IGNORE_CASE)
            .find(casPage)?.groupValues?.get(1)?.replace("&amp;", "&")
            ?: run {
                // 没有表单 ≠ 学校改版，99% 是校外访问被拦：aTrust 拦截页/DNS 失败页都没 <form>
                // 用页面特征区分提示，让用户知道该干什么
                val hint = when {
                    casPage.contains("aTrust", ignoreCase = true) ->
                        "校外访问被 aTrust 拦截：请先打开 aTrust 并连接隧道，或连接校园网 Wi-Fi 后重试"
                    casPage.contains("404") || casPage.contains("Not Found", ignoreCase = true) ->
                        "校外无法直达教务（页面 404）：请先打开 aTrust 连接隧道，或连接校园网 Wi-Fi"
                    casPage.isBlank() ->
                        "教务页面加载为空：请检查网络（校外需先开 aTrust 或连校园网）"
                    else ->
                        "登录页加载异常（校外访问需先开 aTrust 或连校园网 Wi-Fi）"
                }
                throw ZfException(ZfException.Kind.NETWORK, hint)
            }

        val postUrl = if (action.startsWith("/")) CAS + action else action

        // 2. 提交（密码 AES 加密）
        val body = FormBody.Builder()
            .add("username", username)
            .add("password", encryptPassword(password))
            .add("lt", fields["lt"] ?: "")
            .add("execution", fields["execution"] ?: "e1s1")
            .add("_eventId", "submit")
            .build()

        val resp = req(
            Request.Builder().url(postUrl)
                .header("User-Agent", UA)
                .header("Referer", SSO_ENTRY)
                .post(body).build()
        )

        val finalUrl = resp.request.url.toString()
        val text = resp.use { it.body?.string() ?: "" }

        if (finalUrl.contains("index_initMenu")) return true

        // 失败：抠出提示
        val msg = Regex("""id="msg"[^>]*>(.*?)</div>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(text)?.groupValues?.get(1)?.replace(Regex("<[^>]+>"), "")?.trim()
        throw ZfException(ZfException.Kind.AUTH, msg?.takeIf { it.isNotBlank() } ?: "登录失败，请检查学号密码")
    }

    /** 复用已有 cookie（WebView 登录后导入） */
    fun setCookie(raw: String) {
        cookieJar.setRaw(raw)
    }

    fun dumpCookie(): String = cookieJar.dump()

    // ---------------- 数据接口 ----------------

    private fun postJson(path: String, form: Map<String, String>): JsonObject {
        val fb = FormBody.Builder()
        form.forEach { (k, v) -> fb.add(k, v) }
        val resp = req(
            Request.Builder().url(BASE + path)
                .header("User-Agent", UA)
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Referer", "$BASE/jwglxt/xtgl/index_initMenu.html")
                .post(fb.build()).build()
        )
        val ct = resp.header("Content-Type") ?: ""
        val text = resp.use { it.body?.string() ?: "" }
        // 🔴 新正方在会话失效时返回 HTTP 901（不是 4xx/5xx）——单独识别
        if (resp.code == 901) {
            throw ZfException(ZfException.Kind.AUTH, "登录已过期，请重新登录")
        }
        if (resp.code >= 500) throw ZfException(ZfException.Kind.SERVER, "教务系统错误 ${resp.code}")
        if (!ct.contains("json")) {
            // 返回了登录页 => 会话失效
            if (text.contains("login_slogin") || text.contains("name=\"yhm\"")) {
                throw ZfException(ZfException.Kind.AUTH, "登录已过期，请重新登录")
            }
            // aTrust 的 404 兜底页 / 运营商拦截页都会走到这里：
            // 其特征是 HTML 且很短、或包含 aTrust 标识 —— 一律按网络问题提示
            if (!tcpReachable()) {
                throw ZfException(ZfException.Kind.NETWORK, "请接入校园网或 VPN 再试")
            }
            throw ZfException(
                ZfException.Kind.PARSE,
                if (text.contains("aTrust")) "请接入校园网或 VPN 再试"
                else "教务系统返回异常（可能改版）"
            )
        }
        return Json.parseToJsonElement(text).jsonObject
    }

    fun fetchTimetable(xnm: String, xqm: String): Timetable {
        val j = postJson(
            "/jwglxt/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151",
            mapOf("xnm" to xnm, "xqm" to xqm, "kzlx" to "ck")
        )

        val xsxx = j["xsxx"]?.jsonObject
        val student = StudentInfo(
            xh = xsxx?.str("XH") ?: "",
            name = xsxx?.str("XM") ?: "",
            className = xsxx?.str("BJMC") ?: "",
            major = xsxx?.str("ZYMC") ?: "",
            year = xsxx?.str("NJDM_ID") ?: "",
            termName = xsxx?.str("XNMC") ?: "",
            termInYear = xsxx?.str("XQM") ?: xqm
        )

        val slots = j["kbList"]?.jsonArray?.mapNotNull { parseSlot(it.jsonObject) } ?: emptyList()
        val practice = j["sjkList"]?.jsonArray?.mapNotNull { parsePractice(it.jsonObject) } ?: emptyList()

        return Timetable(student, slots, practice, "${xnm}-${xqm}")
    }

    private fun parseSlot(o: JsonObject): ClassSlot? {
        val name = o.str("kcmc") ?: return null
        val weekday = o.str("xqj")?.toIntOrNull() ?: return null
        val period = WeekParser.parsePeriod(o.str("jcs") ?: o.str("jc")) ?: return null
        val rawZcd = o.str("zcd") ?: ""
        val weeks = WeekParser.parse(rawZcd).weeks

        return ClassSlot(
            courseName = name,
            courseCode = o.str("kch") ?: "",
            classId = o.str("jxb_id") ?: "",
            teacher = o.str("xm") ?: "",
            classroom = o.str("cdmc") ?: "",
            building = o.str("lh") ?: "",
            weekday = weekday,
            startPeriod = period.first,
            endPeriod = period.second,
            weeks = weeks,
            rawZcd = rawZcd,
            credit = o.str("xf") ?: "",
            courseType = o.str("kcxz") ?: "",
            campus = o.str("xqmc") ?: ""
        )
    }

    /** sjkList 没有固定星期/节次，用 weekday=0 标记 */
    private fun parsePractice(o: JsonObject): ClassSlot? {
        val name = o.str("kcmc") ?: return null
        val raw = o.str("qsjsz") ?: o.str("sjkcgs") ?: ""
        return ClassSlot(
            courseName = name,
            courseCode = o.str("kch") ?: "",
            classId = o.str("jxb_id") ?: "",
            teacher = o.str("jsxm") ?: "",
            classroom = o.str("cdmc") ?: "",
            building = "",
            weekday = 0,
            startPeriod = 0,
            endPeriod = 0,
            weeks = WeekParser.parse(raw).weeks,
            rawZcd = raw,
            credit = o.str("xf") ?: "",
            courseType = o.str("kclb") ?: "",
            campus = o.str("xqmc") ?: ""
        )
    }

    fun fetchGrades(): GradeReport {
        val j = postJson(
            "/jwglxt/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305005",
            mapOf(
                "xnm" to "", "xqm" to "", "_search" to "false",
                "queryModel.showCount" to "200", "queryModel.currentPage" to "1",
                "queryModel.sortName" to "", "queryModel.sortOrder" to "asc"
            )
        )
        val items = j["items"]?.jsonArray?.mapNotNull { e ->
            val o = e.jsonObject
            val name = o.str("kcmc") ?: return@mapNotNull null
            GradeItem(
                courseName = name,
                credit = o.str("xf")?.toDoubleOrNull() ?: 0.0,
                score = o.str("cj") ?: "",
                gpa = o.str("jd")?.toDoubleOrNull() ?: 0.0,
                teacher = o.str("jsxm") ?: "",
                examType = o.str("ksxz") ?: "",
                year = o.str("xnmmc") ?: "",
                term = o.str("xqmmc") ?: "",
                category = o.str("kclbmc") ?: "",
                college = o.str("kkbmmc") ?: ""
            )
        } ?: emptyList()

        val creditSum = items.sumOf { it.credit }
        val gpaSum = items.sumOf { it.credit * it.gpa }
        val weighted = if (creditSum > 0) gpaSum / creditSum else 0.0

        // 🔴 GPA 用教务官方值（学生学业情况查询页 N105515，服务端渲染 showGpa）。
        //    2026-11-27 实测：官方 3.96 vs 自算加权值不一致（官方口径含修读规则）。
        //    页面拉取失败时回退加权平均。
        val official = runCatching {
            val resp = req(
                Request.Builder()
                    .url(BASE + "/jwglxt/xsxy/xsxyqk_cxXsxyqkIndex.html?echarts=1&gnmkdm=N105515")
                    .header("User-Agent", UA)
                    .header("Referer", "$BASE/jwglxt/xtgl/index_initMenu.html")
                    .build()
            )
            val html = resp.use { it.body?.string() ?: "" }
            Regex("""name="showGpa"[\s\S]*?<font[^>]*>\s*([\d.]+)""")
                .find(html)?.groupValues?.get(1)?.toDoubleOrNull()
        }.getOrNull()

        return GradeReport(items, creditSum, official ?: weighted)
    }

    fun fetchExams(): List<ExamItem> {
        val j = postJson(
            "/jwglxt/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105",
            mapOf(
                "xnm" to "", "xqm" to "", "_search" to "false",
                "queryModel.showCount" to "100", "queryModel.currentPage" to "1"
            )
        )
        val re = Regex("""(\d{4}-\d{2}-\d{2})\((\d{2}:\d{2})-(\d{2}:\d{2})\)""")
        return j["items"]?.jsonArray?.mapNotNull { e ->
            val o = e.jsonObject
            val name = o.str("kcmc") ?: return@mapNotNull null
            val kssj = o.str("kssj") ?: ""
            val m = re.find(kssj)
            ExamItem(
                courseName = name,
                date = m?.groupValues?.get(1) ?: kssj,
                startTime = m?.groupValues?.get(2) ?: "",
                endTime = m?.groupValues?.get(3) ?: "",
                classroom = o.str("cdmc") ?: "",
                seat = o.str("zwh") ?: "",
                session = o.str("ksmc") ?: "",
                teacher = o.str("jsxx") ?: "",
                credit = o.str("xf") ?: ""
            )
        } ?: emptyList()
    }


    // ---------------- 教学评价（一键教评） ----------------

    /** 待评价课程 */
    data class EvalCourse(
        val jxbId: String,
        val kchId: String,
        val jghId: String,
        val xsdm: String,
        val tjzt: String,
        val sfcjlrjs: String,
        val courseName: String,
        val teacher: String,
        val className: String,
        val status: String
    )

    /** 拉取待评价课程列表（tjzt: -1 未评 / 0 已保存未提交 / 1 已提交） */
    fun fetchEvalList(): List<EvalCourse> {
        val j = postJson(
            "/jwglxt/xspjgl/xspj_cxXspjIndex.html?doType=query&gnmkdm=N401605",
            mapOf(
                "_search" to "false", "nd" to "1",
                "queryModel.showCount" to "100", "queryModel.currentPage" to "1"
            )
        )
        return (j["items"] as? JsonArray ?: JsonArray(emptyList())).mapNotNull { e ->
            runCatching {
                val o = e.jsonObject
                EvalCourse(
                    jxbId = o.str("jxb_id") ?: return@runCatching null,
                    kchId = o.str("kch_id") ?: "",
                    jghId = o.str("jgh_id") ?: "",
                    xsdm = o.str("xsdm") ?: "01",
                    tjzt = o.str("tjzt") ?: "-1",
                    sfcjlrjs = o.str("sfcjlrjs") ?: "1",
                    courseName = o.str("kcmc") ?: "",
                    teacher = o.str("jzgmc") ?: "",
                    className = o.str("jxbmc") ?: "",
                    status = o.str("tjztmc") ?: ""
                )
            }.getOrNull()
        }
    }

    /**
     * 一键教评：对全部未提交课程，每题选最高档分并提交。
     * 返回 (成功数, 失败数, 失败课程名列表)。
     */
    fun submitAllEvaluations(): Triple<Int, Int, List<String>> {
        val list = fetchEvalList().filter { it.tjzt != "1" }
        var ok = 0
        val failed = mutableListOf<String>()
        for (c in list) {
            val success = runCatching { submitOneEvaluation(c) }.getOrElse { false }
            if (success) ok++ else failed.add(c.courseName)
        }
        return Triple(ok, failed.size, failed)
    }

    /** 提交单门课程的评价（全部选最高分 + 评语留空/可选） */
    fun submitOneEvaluation(c: EvalCourse, remark: String = ""): Boolean {
        val query = "?gnmkdm=N401605&" + listOf(
            "jxb_id" to c.jxbId, "kch_id" to c.kchId, "xsdm" to c.xsdm,
            "jgh_id" to c.jghId, "tjzt" to c.tjzt, "sfcjlrjs" to c.sfcjlrjs
        ).joinToString("&") { "${it.first}=${java.net.URLEncoder.encode(it.second, "UTF-8")}" }

        val html = getHtml("/jwglxt/xspjgl/xspj_cxXspjDisplay.html" + query)

        // xspj-body 的 data-* 配置
        val bodyAttrs = Regex("<div[^>]*\\bxspj-body\\b[^>]*>").find(html)?.value ?: ""
        fun bodyAttr(n: String) = Regex("$n=\"([^\"]*)\"").find(bodyAttrs)?.groupValues?.get(1) ?: ""

        val form = LinkedHashMap<String, String>()
        form["ztpjbl"] = bodyAttr("data-ztpjbl").ifBlank { "100" }
        form["jszdpjbl"] = bodyAttr("data-jszdpjbl").ifBlank { "0" }
        form["xykzpjbl"] = bodyAttr("data-xykzpjbl").ifBlank { "0" }
        form["jxb_id"] = bodyAttr("data-jxb_id").ifBlank { c.jxbId }
        form["kch_id"] = bodyAttr("data-kch_id").ifBlank { c.kchId }
        form["jgh_id"] = bodyAttr("data-jgh_id").ifBlank { c.jghId }
        form["xsdm"] = bodyAttr("data-xsdm").ifBlank { c.xsdm }
        form["tjzt"] = "1"
        form["sfbhmgc"] = "0"

        // 每个评价模板（panel-pjdx）
        val panelStarts = Regex("<div class=\"[^\"]*\\bpanel-pjdx\\b").findAll(html)
            .map { it.range.first }.toList() + html.length

        var mi = 0
        var scored = 0
        for (idx in 0 until panelStarts.size - 1) {
            val blk = html.substring(panelStarts[idx], panelStarts[idx + 1])
            val pmb = attrOf(blk, "data-pjmbmcb_id")
            if (pmb.isBlank()) continue
            form["modelList[$mi].pjmbmcb_id"] = pmb
            form["modelList[$mi].pjmbmc"] = attrOf(blk, "data-pjmbmc")
            form["modelList[$mi].pjdxdm"] = attrOf(blk, "data-pjdxdm").ifBlank { "01" }
            form["modelList[$mi].fxzgf"] = attrOf(blk, "data-fxzgf")
            form["modelList[$mi].py"] = remark
            form["modelList[$mi].xspfb_id"] = attrOf(blk, "data-xspfb_id")
            form["modelList[$mi].sfbhmgc"] = "0"

            val tableStarts = Regex("<table[^>]*\\btable-xspj\\b").findAll(blk)
                .map { it.range.first }.toList() + blk.length
            var j = 0
            for (ti in 0 until tableStarts.size - 1) {
                val tb = blk.substring(tableStarts[ti], tableStarts[ti + 1])
                val tzb = attrOf(tb, "data-pjzbxm_id")
                if (tzb.isBlank()) continue
                form["modelList[$mi].xspjList[$j].pjzbxm_id"] = tzb

                val trStarts = Regex("<tr[^>]*\\btr-xspj\\b").findAll(tb)
                    .map { it.range.first }.toList() + tb.length
                var k = 0
                for (ri in 0 until trStarts.size - 1) {
                    val tr = tb.substring(trStarts[ri], trStarts[ri + 1])
                    val rzb = attrOf(tr, "data-pjzbxm_id")
                    val rpf = attrOf(tr, "data-pfdjdmb_id")
                    if (rzb.isBlank() || rpf.isBlank()) continue

                    // 选 data-dyf 最大的选项
                    var bestId = ""
                    var bestScore = -1.0
                    Regex("<input[^>]*type=\"radio\"[^>]*>").findAll(tr).forEach { m ->
                        val tag = m.value
                        val dy = attrOf(tag, "data-dyf")
                        val dx = attrOf(tag, "data-pfdjdmxmb_id")
                        if (dy.isNotBlank() && dx.isNotBlank()) {
                            val v = dy.toDoubleOrNull() ?: return@forEach
                            if (v > bestScore) { bestScore = v; bestId = dx }
                        }
                    }
                    if (bestId.isNotBlank()) {
                        val base = "modelList[$mi].xspjList[$j].childXspjList[$k]"
                        form["$base.pjzbxm_id"] = rzb
                        form["$base.pfdjdmb_id"] = rpf
                        form["$base.zsmbmcb_id"] = attrOf(tr, "data-zsmbmcb_id")
                        form["$base.pfdjdmxmb_id"] = bestId
                        k++; scored++
                    }
                }
                j++
            }
            form["modelList[$mi].pjzt"] = "1"
            mi++
        }
        if (scored == 0) return false

        val resp = postForm("/jwglxt/xspjgl/xspj_tjXspj.html", form)
        return resp.contains("成功") && !resp.contains("失败")
    }

    private fun attrOf(s: String, name: String): String =
        Regex(name + "=\"([^\"]*)\"").find(s)?.groupValues?.get(1) ?: ""

    /** GET 页面 HTML（复用会话与错误分流） */
    private fun getHtml(pathWithQuery: String): String {
        val resp = req(
            Request.Builder().url(BASE + pathWithQuery)
                .header("User-Agent", UA)
                .header("Referer", "$BASE/jwglxt/xspjgl/xspj_cxXspjIndex.html?gnmkdm=N401605")
                .get().build()
        )
        if (resp.code == 901) throw ZfException(ZfException.Kind.AUTH, "登录已过期，请重新登录")
        val text = resp.use { it.body?.string() ?: "" }
        if (text.contains("login_slogin") || text.contains("name=\"yhm\"")) {
            throw ZfException(ZfException.Kind.AUTH, "登录已过期，请重新登录")
        }
        return text
    }

    /** POST 表单，返回纯文本响应（教评接口返回 "提交成功!" 这类字符串） */
    private fun postForm(path: String, form: Map<String, String>): String {
        val fb = FormBody.Builder()
        form.forEach { (k, v) -> fb.add(k, v) }
        val resp = req(
            Request.Builder().url(BASE + path)
                .header("User-Agent", UA)
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Referer", "$BASE/jwglxt/xspjgl/xspj_cxXspjIndex.html?gnmkdm=N401605")
                .post(fb.build()).build()
        )
        if (resp.code == 901) throw ZfException(ZfException.Kind.AUTH, "登录已过期，请重新登录")
        if (resp.code >= 500) throw ZfException(ZfException.Kind.SERVER, "教务系统错误 ${resp.code}")
        return resp.use { it.body?.string() ?: "" }
    }

    // ---------------- 工具 ----------------

    private fun parseInputs(html: String): Map<String, String> {
        val m = mutableMapOf<String, String>()
        val re = Regex("""<input[^>]*>""", RegexOption.IGNORE_CASE)
        for (tag in re.findAll(html)) {
            val t = tag.value
            val name = Regex("""name\s*=\s*["']?([A-Za-z0-9_]+)""").find(t)?.groupValues?.get(1) ?: continue
            val value = Regex("""value\s*=\s*["']?([^"'>]*)""", RegexOption.IGNORE_CASE)
                .find(t)?.groupValues?.get(1)?.trim() ?: ""
            m[name] = value
        }
        return m
    }
}

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }

/** 简易内存 CookieJar，够用且好调试 */
class MemoryCookieJar : CookieJar {
    private val store = linkedMapOf<String, Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        // 🔴 key 必须与 setRaw 一致（name@domain），否则同一 Cookie 双份共存，
        //    Cookie 头重复 → 教务会话校验异常
        cookies.forEach { store["${it.name}@${it.domain}"] = it }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        return store.values.filter { c ->
            url.host.endsWith(c.domain.trimStart('.'), ignoreCase = true) ||
                    c.domain.trimStart('.').endsWith(url.host, ignoreCase = true) ||
                    c.domain.trimStart('.') == url.host
        }
    }

    @Synchronized
    fun clear() = store.clear()

    @Synchronized
    fun dump(): String = store.values.joinToString("; ") { "${it.name}=${it.value}" }

    @Synchronized
    fun setRaw(raw: String) {
        store.clear()
        raw.split(";").forEach { part ->
            val kv = part.trim().split("=", limit = 2)
            if (kv.size == 2 && kv[0].isNotBlank()) {
                val name = kv[0]
                val value = kv[1]
                // 🔴 按 Cookie 名归位到正确域（网页绑定保存的是多域混合串）：
                //   TGC / CASPRIVACY → ca.zjhzu.edu.cn（CAS 单点票据）
                //   其余（JSESSIONID/route 等）→ zfjw.zjhzu.edu.cn（教务会话）
                //   同名 Cookie（如两个 JSESSIONID）共存：用 "name@domain" 作 key
                val domain = when (name) {
                    "TGC", "CASPRIVACY" -> "ca.zjhzu.edu.cn"
                    else -> "zfjw.zjhzu.edu.cn"
                }
                store["${name}@${domain}"] = Cookie.Builder()
                    .name(name).value(value)
                    .domain(domain)
                    .path("/").build()
            }
        }
    }

    /** 给其它站点复用（学习通等），可指定域名 */
    @Synchronized
    fun setRaw(raw: String, domain: String) {
        store.clear()
        raw.split(";").forEach { part ->
            val kv = part.trim().split("=", limit = 2)
            if (kv.size == 2 && kv[0].isNotBlank()) {
                store[kv[0]+"@"+domain.trimStart('.')] = Cookie.Builder()
                    .name(kv[0]).value(kv[1])
                    .domain(domain.trimStart('.'))
                    .path("/").build()
            }
        }
    }

    /**
     * 🔴 把当前所有 Cookie 重绑到指定主域。
     * 学习通登录响应的 Set-Cookie 默认落在 passport2.chaoxing.com，
     * 而作业（mooc1）/收件箱（notice）是另外的子域——不重绑的话
     * 那些请求一个 Cookie 都带不上，全部返回未登录（这就是"作业一直空"的根因）。
     */
    @Synchronized
    fun rebindAll(domain: String) {
        val entries = store.values.toList()
        store.clear()
        entries.forEach { c ->
            store[c.name+"@"+domain.trimStart('.')] = Cookie.Builder()
                .name(c.name).value(c.value)
                .domain(domain.trimStart('.'))
                .path("/").build()
        }
    }
}
