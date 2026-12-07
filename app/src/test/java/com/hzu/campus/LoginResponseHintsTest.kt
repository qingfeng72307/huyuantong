package com.hzu.campus

import com.hzu.campus.net.LoginResponseHints
import com.hzu.campus.net.UjingClient
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class LoginResponseHintsTest {
    private fun failure(status: Int, text: String): UjingClient.UjingException {
        try { LoginResponseHints.ujingJson(status, text); fail("Expected response failure") }
        catch (e: UjingClient.UjingException) { return e }
        error("Unreachable")
    }

    @Test fun validJsonKeepsBusinessErrorsAndSuccessIntact() {
        assertEquals("0", LoginResponseHints.ujingJson(200, """{"code":0}""")["code"]!!.jsonPrimitive.content)
        assertEquals("错误验证码", LoginResponseHints.ujingJson(200, """{"code":1,"message":"错误验证码"}""")["message"]!!.jsonPrimitive.content)
    }
    @Test fun waf405DoesNotExposeUnreadableBody() {
        val e = failure(405, "\u0000乱码 request-id-secret")
        assertEquals(UjingClient.UjingException.Kind.NETWORK, e.kind)
        assertTrue(e.message!!.contains("3-5 分钟")); assertFalse(e.message!!.contains("request-id-secret"))
    }
    @Test fun wafChallengeCanArriveWithHttp200() {
        for (body in listOf("<!doctype html><html data-spm='challenge'>", "<html>Aliyun WAF challenge</html>")) {
            assertTrue(failure(200, body).message!!.contains("风控"))
        }
    }
    @Test fun expiredLoginTakesPriorityOverHtmlChallenge() {
        assertEquals(UjingClient.UjingException.Kind.AUTH, failure(401,"<html data-spm='challenge'>").kind)
    }
    @Test fun unrelatedHtmlAndMalformedJsonDoNotClaimConfirmedWaf() {
        for (body in listOf("<!doctype html><html>502 Bad Gateway</html>", "broken json", "[]", "")) {
            val e = failure(502, body)
            assertEquals(UjingClient.UjingException.Kind.PARSE, e.kind)
            assertFalse(e.message!!.contains("风控")); assertFalse(e.message!!.contains("Bad Gateway"))
        }
    }
    @Test fun atrustBlockExplainsTunnelAndCampusWifi() {
        val message = LoginResponseHints.missingCasForm("<html>ATRUST</html>")
        assertTrue(message.contains("连接隧道")); assertTrue(message.contains("校园网 Wi-Fi"))
    }
    @Test fun notFoundAndEmptyPagesExplainNetworkProblem() {
        assertTrue(LoginResponseHints.missingCasForm("404 Not Found").contains("页面 404"))
        assertTrue(LoginResponseHints.missingCasForm(" \n").contains("加载为空"))
    }
    @Test fun unknownCasPageDoesNotAssertSchoolRedesign() {
        val message = LoginResponseHints.missingCasForm("<html>Unexpected page</html>")
        assertTrue(message.contains("登录页加载异常")); assertFalse(message.contains("学校改版"))
    }
}
