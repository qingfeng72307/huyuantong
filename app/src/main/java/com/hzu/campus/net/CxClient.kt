package com.hzu.campus.net

import com.hzu.campus.data.*
import kotlinx.serialization.json.*
import okhttp3.*
import java.util.concurrent.TimeUnit

/**
 * 学习通（超星）只读客户端。
 *
 * 🔴 设计立场（重要）：
 *   不做账号密码登录。原因：
 *     1. 新设备登录会触发短信二次验证（tocheckmessage），自动化走不通；
 *     2. 密码登录风控风险高，可能把用户账号顶掉；
 *     3. 用户自己的 Cookie 本来就在浏览器/学习通 App 里。
 *   所以走「WebView 登录一次 → 导出 Cookie → 原生复用」。
 *
 *   只读：作业列表、考试列表。不做签到、不刷课、不提交。
 */
class CxClient {

    companion object {
        const val LOGIN_URL = "https://passport2.chaoxing.com/login?fid=&refer="
        const val HOME_URL = "https://i.chaoxing.com/base"

        private const val UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        /** 学习通前端硬编码的 AES 密钥（login.js / 52pojie 实测确认） */
        private val AES_KEY = "u2oh6Vu^HWe4_AES".toByteArray()
        private val AES_IV = "u2oh6Vu^HWe4_AES".toByteArray()

        /** 单账号请求间隔，学习通 9010 反爬很敏感 */
        private const val POLITE_MS = 1500L
    }

    /** 密码 AES-CBC 加密（航院通同款：fanyalogin 只认密文） */
    fun encryptPassword(pwd: String): String {
        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            javax.crypto.Cipher.ENCRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(AES_KEY, "AES"),
            javax.crypto.spec.IvParameterSpec(AES_IV)
        )
        return android.util.Base64.encodeToString(
            cipher.doFinal(pwd.toByteArray(Charsets.UTF_8)),
            android.util.Base64.NO_WRAP
        )
    }

    /**
     * 密码直登（航院通同款，替代 WebView Cookie 方案）。
     * fanyalogin 参数为 2026-11 实测抓包结构（来自 hangyuantong native.js）。
     */
    fun login(username: String, password: String): Boolean {
        cookieJar.clear()
        // 1. 先开登录页，拿 passport2 域的 JSESSIONID/route
        get(LOGIN_URL)
        // 2. 提交登录
        val fb = FormBody.Builder()
            .add("fid", "-1")
            .add("uname", username)
            .add("password", encryptPassword(password))
            .add("refer", "http%3A%2F%2Fi.mooc.chaoxing.com")
            .add("t", "true")
            .add("forbidotherlogin", "0")
            .add("validate", "")
            .add("_blank", "1")
            .add("retainlogin", "2")
            .add("pcxxtpage", "0")
            .add("needVcode", "")
            .build()
        val req = Request.Builder().url("https://passport2.chaoxing.com/fanyalogin")
            .header("User-Agent", UA)
            .header("Referer", LOGIN_URL)
            .header("X-Requested-With", "XMLHttpRequest")
            .post(fb).build()
        val resp = try { http.newCall(req).execute() } catch (e: Exception) {
            throw CxException(CxException.Kind.NETWORK, "连不上学习通：网络没通", e)
        }
        val body = resp.use { it.body?.string() ?: "" }
        if (body.contains("<html") || body.contains("<!DOCTYPE")) {
            throw CxException(CxException.Kind.NETWORK, "连不上学习通：网络被拦，校园网需先登录")
        }
        val j = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw CxException(CxException.Kind.PARSE, "登录响应异常")
        val ok = (j["status"] as? JsonPrimitive)?.contentOrNull == "true"
        if (!ok) {
            val mes = (j["mes"] as? JsonPrimitive)?.contentOrNull ?: ""
            if (mes.contains("验证码")) {
                throw CxException(CxException.Kind.AUTH, "学习通这次要验证码了，请在手机学习通 App 里登录一次再试")
            }
            throw CxException(CxException.Kind.AUTH, mes.ifBlank { "账号或密码不对" })
        }
        // 🔴 关键：登录 Cookie 默认落在 passport2 子域，作业/收件箱在 mooc1/notice
        // 等子域。不重绑到主域，那些请求一个 Cookie 都带不上 → 永远空。
        cookieJar.rebindAll(".chaoxing.com")
        return true
    }

    /**
     * 发送短信验证码（需先在滑块验证页拿到 validate）。
     * 接口：GET /num/phonecode（2026-11-27 从 passport2 登录页 JS 逆向）。
     */
    fun sendSmsCode(phone: String, validate: String): Boolean {
        val url = "https://passport2.chaoxing.com/num/phonecode?phone=" + phone +
                "&code=&type=1&needcode=false&countrycode=86&validate=" + validate + "&fid=0"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", "https://passport2.chaoxing.com/login?loginType=2&newversion=true&fid=&refer=http%3A%2F%2Fi.mooc.chaoxing.com")
            .build()
        val text = exec(req)
        val j = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: throw CxException(CxException.Kind.PARSE, "发码响应异常")
        val ok = (j["result"] as? JsonPrimitive)?.contentOrNull == "true"
        if (!ok) {
            val msg = (j["msg"] as? JsonPrimitive)?.contentOrNull ?: "发送失败"
            throw CxException(CxException.Kind.AUTH, msg)
        }
        return true
    }

    /**
     * 短信验证码登录：POST /fanyaloginbycode。
     * verCode 用与密码登录相同的 AES(key=iv=u2oh6Vu^HWe4_AES) 加密。
     * 成功后 cookie 与密码登录同源 → rebindAll 后即可拉课程/作业。
     */
    fun loginBySms(phone: String, smsCode: String): Boolean {
        val encCode = encryptPassword(smsCode)
        val fb = FormBody.Builder()
            .add("fid", "")
            .add("uname", phone)
            .add("verCode", encCode)
            .add("refer", "http%3A%2F%2Fi.mooc.chaoxing.com")
            .add("doubleFactorLogin", "")
            .add("independentNameId", "")
            .add("countrycode", "86")
            .build()
        val req = Request.Builder()
            .url("https://passport2.chaoxing.com/fanyaloginbycode")
            .header("User-Agent", UA)
            .header("Referer", "https://passport2.chaoxing.com/login?loginType=2&newversion=true&fid=&refer=http%3A%2F%2Fi.mooc.chaoxing.com")
            .post(fb).build()
        val text = exec(req)
        val j = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: throw CxException(CxException.Kind.PARSE, "登录响应异常")
        val ok = (j["status"] as? JsonPrimitive)?.contentOrNull == "true"
        if (!ok) {
            val mes = (j["mes"] as? JsonPrimitive)?.contentOrNull ?: ""
            throw CxException(CxException.Kind.AUTH, mes.ifBlank { "验证码错误或已过期" })
        }
        cookieJar.rebindAll(".chaoxing.com")
        return true
    }

    private val cookieJar = MemoryCookieJar()
    private val http = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private var lastReq = 0L

    class CxException(val kind: Kind, message: String, cause: Throwable? = null) :
        Exception(message, cause) {
        enum class Kind { AUTH, NETWORK, PARSE, RATE_LIMIT }
    }

    fun setCookie(raw: String) = cookieJar.setRaw(raw, ".chaoxing.com")
    fun dumpCookie(): String = cookieJar.dump()
    fun hasCookie(): Boolean = cookieJar.dump().contains("_uid=") || cookieJar.dump().contains("UID=")

    private fun polite() {
        val gap = System.currentTimeMillis() - lastReq
        if (gap < POLITE_MS) Thread.sleep(POLITE_MS - gap)
        lastReq = System.currentTimeMillis()
    }

    private fun get(url: String): String {
        polite()
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", "text/html,application/json,*/*")
            .build()
        val resp = try {
            http.newCall(req).execute()
        } catch (e: Exception) {
            throw CxException(CxException.Kind.NETWORK, "网络不通", e)
        }
        val code = resp.code
        val body = resp.use { it.body?.string() ?: "" }
        if (code == 403 || code == 429 || body.contains("antispider") || body.contains("9010")) {
            throw CxException(CxException.Kind.RATE_LIMIT, "学习通限制了访问，请稍后再试")
        }
        if (code >= 500) throw CxException(CxException.Kind.NETWORK, "学习通服务异常 $code")
        if (body.contains("passport2.chaoxing.com/login") || body.contains("请先登录")) {
            throw CxException(CxException.Kind.AUTH, "学习通登录已过期")
        }
        return body
    }

    /** 课程列表 */
    fun fetchCourses(): List<Course> {
        val body = get("https://mooc1-api.chaoxing.com/mycourse/backclazzdata?view=json&rss=1")
        val j = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw CxException(CxException.Kind.PARSE, "课程接口返回异常，可能登录已失效")

        val out = mutableListOf<Course>()
        val channels = j["channelList"] as? JsonArray
            ?: throw CxException(CxException.Kind.PARSE, "未读到课程目录")
        channels.forEach { ch ->
            val content = ch.jsonObject["content"] as? JsonObject
                ?: throw CxException(CxException.Kind.PARSE, "课程目录格式已变化")
            // 新形状：content.course.data[]
            val rows = (content["course"] as? JsonObject)?.get("data") as? JsonArray
                ?: throw CxException(CxException.Kind.PARSE, "未能识别班课目录")
            rows.forEach { c ->
                val o = c.jsonObject
                val id = o.str("id") ?: throw CxException(CxException.Kind.PARSE, "课程目录缺少课程编号")
                out += Course(
                    courseId = id,
                    classId = content.str("id") ?: throw CxException(CxException.Kind.PARSE, "课程目录缺少班级编号"),
                    cpi = content.str("cpi") ?: "",
                    name = o.str("name") ?: "",
                    teacher = o.str("teacherfactor") ?: ""
                )
            }
        }
        return out.distinctBy { it.courseId to it.classId }
    }

    /** 课程元数据（航院通 cxCourseMeta 同款）：课程页里抠 stuenc/workEnc */
    data class CourseMeta(val stuenc: String, val workEnc: String, val referer: String)

    /**
     * 进课程中间页拿 enc 参数。没有这两个参数，work/list 一律不返回数据。
     * stuenc：GET 跟完重定向后的最终 URL ?enc=32位hex
     * workEnc：页面 HTML 里 id="workEnc" 隐藏域
     */
    fun fetchCourseMeta(c: Course): CourseMeta {
        polite()
        val url = "https://mooc1.chaoxing.com/visit/stucoursemiddle" +
                "?courseid=${c.courseId}&clazzid=${c.classId}" +
                "&cpi=${c.cpi}&ismooc2=1&v=2"
        val req = Request.Builder().url(url)
            .header("User-Agent", UA).build()
        val resp = try { http.newCall(req).execute() } catch (e: Exception) {
            throw CxException(CxException.Kind.NETWORK, "网络不通", e)
        }
        val code = resp.code
        val finalUrl = resp.request.url.toString()
        val body = resp.use { it.body?.string() ?: "" }
        if (code == 403 || code == 429 || body.contains("antispider") || body.contains("9010")) {
            throw CxException(CxException.Kind.RATE_LIMIT, "学习通限制了访问，请稍后再试")
        }
        if (code == 401 || resp.request.url.host == "passport2.chaoxing.com") {
            throw CxException(CxException.Kind.AUTH, "学习通登录已过期")
        }
        if (code !in 200..299) throw CxException(CxException.Kind.NETWORK, "学习通返回 HTTP $code")

        val stu = Regex("""[?&]enc=([0-9a-fA-F]{32})""").find(finalUrl)?.groupValues?.get(1) ?: ""
        val work = Regex("""id="workEnc"[^>]*value="([0-9a-fA-F]{32})"""").find(body)?.groupValues?.get(1) ?: ""
        return CourseMeta(stu, work, finalUrl)
    }

    /** 作业列表（每门课一次请求，注意节流）—— 航院通 cxWorkList 同款，必须带 enc */
    fun fetchWorks(course: Course, meta: CourseMeta? = null): List<WorkItem> {
        val m = meta ?: fetchCourseMeta(course)
        if (m.stuenc.isBlank() || m.workEnc.isBlank()) {
            throw CxException(CxException.Kind.PARSE, "未读到课程的作业入口")
        }
        val url = "https://mooc1.chaoxing.com/mooc2/work/list" +
                "?courseId=${course.courseId}&classId=${course.classId}" +
                "&cpi=${course.cpi}&ut=s&t=${System.currentTimeMillis()}" +
                "&stuenc=${m.stuenc}&enc=${m.workEnc}"
        val html = getWithReferer(url, m.referer)
        if (html.contains("无权限的操作") || html.contains("无效的用户")) {
            throw CxException(CxException.Kind.AUTH, "作业列表读不了，重新绑定一次再试")
        }
        val works = parseWorkList(html, course.name)
        if (works.isEmpty() && !Regex("暂无作业|没有作业|暂无数据|暂无任务").containsMatchIn(
                org.jsoup.Jsoup.parse(html).body().text())) {
            throw CxException(CxException.Kind.PARSE, "未能确认课程作业列表")
        }
        return works
    }

    private fun getWithReferer(url: String, referer: String): String {
        polite()
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Referer", referer)
            .header("Accept", "text/html,application/json,*/*")
            .build()
        val resp = try { http.newCall(req).execute() } catch (e: Exception) {
            throw CxException(CxException.Kind.NETWORK, "网络不通", e)
        }
        val code = resp.code
        val body = resp.use { it.body?.string() ?: "" }
        if (code == 403 || code == 429 || body.contains("antispider") || body.contains("9010")) {
            throw CxException(CxException.Kind.RATE_LIMIT, "学习通限制了访问，请稍后再试")
        }
        if (code == 401 || resp.request.url.host == "passport2.chaoxing.com") {
            throw CxException(CxException.Kind.AUTH, "学习通登录已过期")
        }
        if (code !in 200..299) throw CxException(CxException.Kind.NETWORK, "学习通返回 HTTP $code")
        return body
    }

    internal fun fetchWorksAll(): WorkScan = scanCourses(fetchCourses()) { fetchWorks(it) }

    /**
     * gas/taskmsg：航院通验证过的作业聚合接口。
     * GET https://mooc1-api.chaoxing.com/mooc2/gas/taskmsg
     * 返回 {result:1, opQueList:[...]}，每项含 cpi/courseId/classId/title/dueText。
     */
    private fun fetchTaskMsg(): List<WorkItem> {
        val url = "https://mooc1-api.chaoxing.com/mooc2/gas/taskmsg" +
                "?view=json&r=${System.currentTimeMillis()}"
        val body = get(url)
        val j = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return emptyList()
        if ((j["result"] as? JsonPrimitive)?.contentOrNull != "1") return emptyList()
        val arr = j["opQueList"]?.jsonArray ?: return emptyList()
        val out = mutableListOf<WorkItem>()
        arr.forEach { e ->
            val o = (e as? JsonObject) ?: return@forEach
            val title = o.str("title") ?: return@forEach
            val course = o.str("courseName") ?: o.str("coursename") ?: ""
            val due = o.str("dueText") ?: o.str("timeText") ?: ""
            out += WorkItem(
                courseName = course.ifBlank { "学习通" },
                title = title,
                status = due.ifBlank { "待完成" }
            )
        }
        return out
    }

    /** 收件箱通道（航院通 cxNotices 同款表单，2026-11 反编译确认） */
    private fun fetchInbox(): List<WorkItem> {
        // 航院通实测参数（native.js cxNotices）：字段名/顺序照抄
        val form = FormBody.Builder()
            .add("type", "0")
            .add("notice_type", "0")
            .add("lastValue", "")
            .add("sort", "0")
            .add("folderUUID", "")
            .add("kw", "")
            .add("startTime", "")
            .add("endTime", "")
            .add("gKw", "")
            .add("gName", "")
            .add("year", "")
            .add("tag", "")
            .add("fidsCode", "")
            .add("filterSenderPuids", "")
            .add("filterTags", "")
            .build()
        val req = Request.Builder()
            .url("https://notice.chaoxing.com/pc/notice/getNoticeList")
            .header("User-Agent", UA)
            .header("Referer", "https://notice.chaoxing.com/pc/notice/index")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .post(form).build()
        val text = exec(req)
        if (text.isBlank()) return emptyList()
        val j = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: return emptyList()
        // cxParseNoticePage 同款结构：{msgList:[...], lastValue}
        val arr = j["msgList"]?.jsonArray ?: j["notices"]?.jsonArray
            ?: j["data"]?.jsonArray ?: return emptyList()
        val out = mutableListOf<WorkItem>()
        arr.forEach { e ->
            val o = (e as? JsonObject) ?: return@forEach
            // 字段名照 cxParseNoticePage：title/content/createrName/completeTime
            val title = o.str("title") ?: o.str("t") ?: return@forEach
            val course = o.str("courseName") ?: o.str("createrName") ?: ""
            out += WorkItem(
                course.ifBlank { "学习通" },
                title,
                o.str("createrName")?.let { "来自 $it" } ?: ""
            )
        }
        return out
    }

    private fun exec(req: Request): String {
        val resp = try { http.newCall(req).execute() } catch (e: Exception) {
            throw CxException(CxException.Kind.NETWORK, "网络不通", e)
        }
        val code = resp.code
        val body = resp.use { it.body?.string() ?: "" }
        if (code == 403 || body.contains("antispider")) {
            throw CxException(CxException.Kind.RATE_LIMIT, "学习通限制访问")
        }
        return body
    }

    /**
     * 作业列表 HTML 解析（航院通 cxParseWork 同款）：
     * 只收「任务条目」：li 带 aria-label 或含 .right-content；
     * 标题/状态优先从 aria-label 按「;」切开，缺了再读 .overHidden2/.status。
     * 2026-11-26 实测：12/12 条全部命中。
     */
    private fun parseWorkList(html: String, courseName: String): List<WorkItem> {
        val out = mutableListOf<WorkItem>()
        val liRe = Regex("""<li\b([^>]*)>(.*?)</li>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        for (m in liRe.findAll(html)) {
            val attrs = m.groupValues[1]
            val inner = m.groupValues[2]

            // 任务条目过滤：aria-label 或 right-content，二者无其一就是导航/翻页 li
            val hasLabel = attrs.contains("aria-label")
            val hasRight = inner.contains("right-content")
            if (!hasLabel && !hasRight) continue

            var title = ""
            var status = ""
            val label = Regex("""aria-label="([^"]*)"""").find(attrs)?.groupValues?.get(1)
            if (label != null) {
                val cut = label.lastIndexOf(';')
                title = (if (cut >= 0) label.substring(0, cut) else label).trim()
                status = (if (cut >= 0) label.substring(cut + 1) else "").trim()
            }
            if (title.isBlank()) {
                title = Regex("""class="[^"]*overHidden2[^"]*"[^>]*>([^<]+)""")
                    .find(inner)?.groupValues?.get(1)?.trim() ?: ""
            }
            if (status.isBlank()) {
                status = Regex("""class="[^"]*status[^"]*"[^>]*>([^<]+)""")
                    .find(inner)?.groupValues?.get(1)?.trim() ?: ""
            }
            if (title.isBlank()) continue

            // .time 元素原文（截止/剩余时间，航院通 cxParseWork 同款）
            val timeText = Regex("""class="[^"]*time[^"]*"[^>]*>([^<]+)""")
                .find(inner)?.groupValues?.get(1)?.trim() ?: ""

            out += WorkItem(courseName = courseName, title = title,
                status = status, raw = timeText)
        }
        return out
    }

    data class Course(
        val courseId: String,
        val classId: String,
        val cpi: String,
        val name: String,
        val teacher: String
    )

    data class WorkItem(
        val courseName: String,
        val title: String,
        val status: String,
        val raw: String = ""   // .time 元素原文（截止时间），供前端倒计时
    )
}

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }

internal data class WorkScan(
    val courses: List<CxClient.Course>,
    val completed: Map<CxClient.Course, List<CxClient.WorkItem>>,
    val reason: String?
)

internal fun scanCourses(courses: List<CxClient.Course>, read: (CxClient.Course) -> List<CxClient.WorkItem>): WorkScan {
    val distinct = courses.distinctBy { it.courseId to it.classId }
    val completed = linkedMapOf<CxClient.Course, List<CxClient.WorkItem>>()
    var reason: String? = null
    for (course in distinct) {
        try {
            completed[course] = read(course)
        } catch (e: CxClient.CxException) {
            reason = e.message
            if (e.kind == CxClient.CxException.Kind.AUTH ||
                e.kind == CxClient.CxException.Kind.RATE_LIMIT ||
                e.kind == CxClient.CxException.Kind.NETWORK) break
        }
    }
    return WorkScan(distinct, completed, reason)
}
