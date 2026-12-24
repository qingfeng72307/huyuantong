package com.hzu.campus.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * 凭据存储：只存本机，Keystore 派生密钥加密。
 * 绝不落日志、绝不上传。
 */
object CredStore {
    private lateinit var prefs: SharedPreferences

    fun init(ctx: Context) {
        val masterKey = MasterKey.Builder(ctx)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        prefs = EncryptedSharedPreferences.create(
            ctx,
            "cred_store",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    var username: String?
        get() = prefs.getString("xh", null)
        set(v) = prefs.edit().putString("xh", v).apply()

    var password: String?
        get() = prefs.getString("pwd", null)
        set(v) = prefs.edit().putString("pwd", v).apply()

    /** 教务会话 Cookie（JSESSIONID + route） */
    var zfCookie: String?
        get() = prefs.getString("zf_cookie", null)
        set(v) = prefs.edit().putString("zf_cookie", v).apply()

    /** 会话建立时间，用于判断是否需要重登 */
    var zfCookieAt: Long
        get() = prefs.getLong("zf_cookie_at", 0L)
        set(v) = prefs.edit().putLong("zf_cookie_at", v).apply()

    /** 学期标识（xnm-xqm），用来判断是否换了学期 */
    var termKey: String?
        get() = prefs.getString("term_key", null)
        set(v) = prefs.edit().putString("term_key", v).apply()

    /**
     * 学期第一周的周一。🔴 每个学期各自保存一次（key = xnm-xqm）：
     * 切到哪学期就用该学期自己保存的日期；没保存过就是「未确认」。
     */
    var termStart: String?
        get() = prefs.getString("term_start_" + effectiveTermKey(), null)
            ?: prefs.getString("term_start", null)   // 兼容旧版本单一存储
        set(v) = prefs.edit().putString("term_start_" + effectiveTermKey(), v).apply()

    var termConfirmed: Boolean
        get() = prefs.getBoolean("term_confirmed_" + effectiveTermKey(), false)
            ?: prefs.getBoolean("term_confirmed", false)
        set(v) = prefs.edit().putBoolean("term_confirmed_" + effectiveTermKey(), v).apply()

    /**
     * 用户手动选择的学期（学年 xnm + 学期 xqm）。
     * 为空 = 跟随系统当前学期（SyncPolicy 自动推算）。
     * 设置后课表 / 成绩 / 考试都按这个学期请求，实现「看下学期 / 看上学期」。
     */
    var selectedXnm: String?
        get() = prefs.getString("selected_xnm", null)
        set(v) = prefs.edit().putString("selected_xnm", v).apply()

    var selectedXqm: String?
        get() = prefs.getString("selected_xqm", null)
        set(v) = prefs.edit().putString("selected_xqm", v).apply()

    /** 当前生效的学期 key（"xnm-xqm"），供各处判断是否换学期 */
    fun effectiveTermKey(): String {
        val t = com.hzu.campus.data.SyncPolicy.term(System.currentTimeMillis())
        return (selectedXnm ?: t.year) + "-" + (selectedXqm ?: t.code)
    }

    /** 当前查看的是否就是系统当前学期（未手动切换到别的学期） */
    fun isViewingCurrentTerm(): Boolean {
        val t = com.hzu.campus.data.SyncPolicy.term(System.currentTimeMillis())
        return selectedXnm.isNullOrBlank() || (selectedXnm == t.year && selectedXqm == t.code)
    }

    /** Separate from official data; kept locally when unbinding, like the existing editor. */
    var customCourses: String?
        get() = prefs.getString("custom_courses_v2", null)
        set(v) = prefs.edit().putString("custom_courses_v2", v).apply()

    /** 学期总周数：全局一份，默认 18 周 */
    var termWeeks: Int
        get() = prefs.getInt("term_weeks", 0).let { if (it in 1..30) it else 18 }
        set(v) = prefs.edit().putInt("term_weeks", v).apply()

    /** 学习通 Cookie（WebView 登录后导出） */
    var cxCookie: String?
        get() = prefs.getString("cx_cookie", null)
        set(v) = synchronized(this) {
            prefs.edit().putString("cx_cookie", v)
                .putString("cx_binding", java.util.UUID.randomUUID().toString())
                .remove("cx_works_cache").remove("cx_works_at").apply()
        }

    val cxBinding: String get() = prefs.getString("cx_binding", "") ?: ""

    fun renewCxCookie(binding: String, value: String) = synchronized(this) {
        check(binding == cxBinding) { "学习通账号已切换" }
        prefs.edit().putString("cx_cookie", value).apply()
    }

    var cxCookieAt: Long
        get() = prefs.getLong("cx_cookie_at", 0L)
        set(v) = prefs.edit().putLong("cx_cookie_at", v).apply()

    /** 学习通账号密码（密码直登方案，航院通同款） */
    var cxUsername: String?
        get() = prefs.getString("cx_user", null)
        set(v) = prefs.edit().putString("cx_user", v).apply()

    var cxPassword: String?
        get() = prefs.getString("cx_pwd", null)
        set(v) = prefs.edit().putString("cx_pwd", v).apply()

    fun isCxBound(): Boolean = !cxCookie.isNullOrBlank() || !cxPassword.isNullOrBlank()

    /** 易校园 Cookie（shiroJID 串） */
    var yxyCookie: String?
        get() = prefs.getString("yxy_cookie", null)
        set(v) = prefs.edit().putString("yxy_cookie", v).apply()

    var yxyCookieAt: Long
        get() = prefs.getLong("yxy_cookie_at", 0L)
        set(v) = prefs.edit().putLong("yxy_cookie_at", v).apply()

    fun isYxyBound(): Boolean = !yxyCookie.isNullOrBlank()

    // ---------------- 易校园 App 登录会话（协议登录，可静默续期） ----------------

    /** ymId（用户唯一 ID，登录返回 data.id） */
    var yxyYmId: String?
        get() = prefs.getString("yxy_ymid", null)
        set(v) = prefs.edit().putString("yxy_ymid", v).apply()

    /** 登录 token（静默续期用，过期可换新） */
    var yxyToken: String?
        get() = prefs.getString("yxy_token", null)
        set(v) = prefs.edit().putString("yxy_token", v).apply()

    /** 登录设备 ID（ymId+deviceId 绑定是鉴权关键，必须持久化保持一致） */
    var yxyDeviceId: String?
        get() = prefs.getString("yxy_device_id", null)
        set(v) = prefs.edit().putString("yxy_device_id", v).apply()

    /** 登录手机号 */
    var yxyPhone: String?
        get() = prefs.getString("yxy_phone", null)
        set(v) = prefs.edit().putString("yxy_phone", v).apply()

    /** 协议登录态可用（ymId+deviceId 齐全）—— 优先于 shiroJID 判定 */
    fun isYxyLoginBound(): Boolean =
        !yxyYmId.isNullOrBlank() && !yxyDeviceId.isNullOrBlank()

    /**
     * 手动选择的寝室（JSON：{areaId,buildingCode,floorCode,roomCode,label}）。
     * 与「账号绑定房间」二选一：设置了手动寝室就优先用它。
     * 注意：这只是查询目标，不含凭据，但同存于加密 prefs 保持一致。
     */
    var yxyRoom: String?
        get() = prefs.getString("yxy_room", null)
        set(v) = prefs.edit().putString("yxy_room", v).apply()

    /** 趣智会话（loginCode 等，JSON 字符串） */
    var qzSession: String?
        get() = prefs.getString("qz_session", null)
        set(v) = prefs.edit().putString("qz_session", v).apply()

    var qzPhone: String?
        get() = prefs.getString("qz_phone", null)
        set(v) = prefs.edit().putString("qz_phone", v).apply()

    fun isQzBound(): Boolean = !qzSession.isNullOrBlank()

    // ---------------- U净（美的饮水/洗衣平台） ----------------

    /** U净 JWT（长期有效，多端共存不挤号） */
    var ujingToken: String?
        get() = prefs.getString("ujing_token", null)
        set(v) = prefs.edit().putString("ujing_token", v).apply()

    var ujingPhone: String?
        get() = prefs.getString("ujing_phone", null)
        set(v) = prefs.edit().putString("ujing_phone", v).apply()

    fun isUjingBound(): Boolean = !ujingToken.isNullOrBlank()

    /** 最近一次同步的课表 JSON（供桌面小组件离线读取） */
    var timetableCache: String?
        get() = prefs.getString("tt_cache", null)
        set(v) = prefs.edit().putString("tt_cache", v).apply()

    var timetableCacheAt: Long
        get() = prefs.getLong("tt_cache_at", 0L)
        set(v) = prefs.edit().putLong("tt_cache_at", v).apply()

    /** 按学期 key 缓存课表（切换学期后能立刻读回，不必每次联网） */
    fun termCache(key: String): String? = prefs.getString("tt_cache_$key", null)
    fun saveTermCache(key: String, json: String) {
        prefs.edit().putString("tt_cache_$key", json).apply()
    }

    /** 成绩缓存 */
    var gradesCache: String?
        get() = prefs.getString("grades_cache", null)
        set(v) = prefs.edit().putString("grades_cache", v).apply()

    var gradesCacheAt: Long
        get() = prefs.getLong("grades_cache_at", 0L)
        set(v) = prefs.edit().putLong("grades_cache_at", v).apply()

    /** 考试缓存 */
    var examsCache: String?
        get() = prefs.getString("exams_cache", null)
        set(v) = prefs.edit().putString("exams_cache", v).apply()

    var examsCacheAt: Long
        get() = prefs.getLong("exams_cache_at", 0L)
        set(v) = prefs.edit().putLong("exams_cache_at", v).apply()

    /** 最近一次"每日自动同步"的日期标记，yyyy-MM-dd。同一天不重复同步 */
    var lastAutoSyncDay: String?
        get() = prefs.getString("auto_sync_day", null)
        set(v) = prefs.edit().putString("auto_sync_day", v).apply()

    /** 通用偏好（非敏感设置） */
    val raw: android.content.SharedPreferences get() = prefs

    /**
     * 🔴 两种绑定形态都算已绑定：
     *   1. 账密绑定：username + password（后续 withRelogin 可自动续期）
     *   2. 网页绑定：username + zfCookie（纯 cookie 会话，过期需重新网页登录）
     */
    fun isBound(): Boolean =
        !username.isNullOrBlank() &&
        (!password.isNullOrBlank() || !zfCookie.isNullOrBlank())

    /** 消息同步间隔（分钟）：0=每次打开软件同步，30/60/360=按间隔自动同步 */
    var syncIntervalMin: Int
        get() = prefs.getInt("sync_interval_min", 0)
        set(v) = prefs.edit().putInt("sync_interval_min", v).apply()

    private var _syncLastAt: Long = 0
    val syncLastAt: Long get() = _syncLastAt
    fun markSynced() { _syncLastAt = System.currentTimeMillis() }

    var reminderEnabled: Boolean
        get() = prefs.getBoolean("reminder_enabled", true)
        set(v) = prefs.edit().putBoolean("reminder_enabled", v).apply()

    /** 上课提醒提前分钟数：5/10/15/20/30，默认 10 */
    var reminderLeadMin: Int
        get() = prefs.getInt("reminder_lead_min", 10)
        set(v) = prefs.edit().putInt("reminder_lead_min", v).apply()

    /**
     * 解绑教务：只抹除教务相关数据（账密/CAS会话/课表成绩考试缓存/学期设置）。
     * 🔴 不动其它账号：学习通(cx*)、趣智(qz*)、易校园(yxy*)、U净(ujing*)各自独立。
     */
    fun clearZfOnly() {
        val keys = prefs.all.keys.toList()
        val keepPrefixes = listOf("cx_", "qz_", "yxy_", "ujing_")
        val edit = prefs.edit()
        for (k in keys) {
            if (k == "custom_courses_v2" || keepPrefixes.any { k.startsWith(it) }) continue
            edit.remove(k)
        }
        edit.apply()
    }
}
