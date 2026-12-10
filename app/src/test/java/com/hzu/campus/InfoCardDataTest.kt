package com.hzu.campus

import com.hzu.campus.data.InfoCardData
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class InfoCardDataTest {
    @Test fun alertsCompareOnlyTheMonetaryBalanceOfTheRequestedService() {
        val reading = buildJsonObject { put("total", "10"); put("wallet", "9.99"); put("surplus", "0") }
        assertEquals(false, InfoCardData.lowBalance("utilities", reading))
        assertEquals(true, InfoCardData.lowBalance("wallet", reading))
        assertNull(InfoCardData.lowBalance("water", reading))
        assertEquals(true, InfoCardData.lowBalance("utilities", buildJsonObject { put("total", 0) }))
    }

    @Test fun missingOrInvalidAmountsCannotTriggerOrRearmAnAlert() {
        for (value in listOf("", "--", "NaN", "null")) {
            assertNull(InfoCardData.lowBalance("wallet", buildJsonObject { put("wallet", value) }))
        }
        assertNull(InfoCardData.lowBalance("utilities", buildJsonObject { put("surplus", 1) }))
    }
    @Test fun walletUsesWalletBalanceRatherThanSpendingOrCampusCard() {
        val card = InfoCardData.balance("wallet", """{"wallet":"12.30","campusCard":"99","thisMonth":{"sum":"100"}}""")!!
        assertEquals("¥12.30", card.value)
    }
    @Test fun missingAndMalformedValuesAreNotZeroBalances() {
        listOf(null, "broken", "{}", """{"wallet":null}""", """{"wallet":"--"}""").forEach {
            assertNull(InfoCardData.balance("wallet", it))
        }
        assertEquals("¥0", InfoCardData.balance("wallet", """{"wallet":0}""")!!.value)
    }
    @Test fun waterAndPowerUseTheirOwnUnitsAndPreserveNegativeValues() {
        val card = InfoCardData.balance("utilities", """{"roomName":"A101","items":[
            {"name":"电","mdtype":"10404","surplus":"10.5"},
            {"name":"水","mdtype":"11202","surplus":"-2"}]}""")!!
        assertEquals("电 10.5 度", card.value)
        assertEquals("A101\n水 -2 吨", card.detail)
    }
    @Test fun unusableMeterDoesNotHideAValidMeter() {
        val card = InfoCardData.balance("utilities", """{"items":[null,{"surplus":"--"},
            {"name":"水","mdtype":"11202","surplus":"3"}]}""")!!
        assertEquals("水 3 吨", card.value)
    }
    @Test fun missingRoomDoesNotShowOldOrInventedBalance() {
        assertNull(InfoCardData.balance("utilities", """{"needRoom":true,"items":[]}"""))
        assertNull(InfoCardData.balance("utilities", """{"items":[],"total":"0"}"""))
    }
    @Test fun changedAccountOrRoomCannotReadPreviousSnapshot() {
        val raw = """{"owner":"account-A-room-1","data":{"wallet":"12"},"at":1234}"""
        assertNotNull(InfoCardData.snapshot(raw, "account-A-room-1"))
        assertNull(InfoCardData.snapshot(raw, "account-A-room-2"))
        assertNull(InfoCardData.snapshot(raw, "account-B-room-1"))
        assertNull(InfoCardData.snapshot(raw, null))
        assertNull(InfoCardData.snapshot("corrupt", "account-A-room-1"))
    }

    @Test fun cardOptionsRoundTripAndLegacyMigration() {
        val options = com.hzu.campus.data.InfoCardOptions(listOf("wallet", "utilities"), true, true, "dark", true)
        assertEquals(options, com.hzu.campus.data.InfoCardOptions.decode(options.encode()))
        assertEquals(listOf("wallet"), com.hzu.campus.data.InfoCardOptions.decode(null, "wallet").contents)
        assertFalse(com.hzu.campus.data.InfoCardOptions.decode(null, "wallet").background)
    }
    @Test fun invalidCardSettingsHaveSafeDefaults() {
        val options = com.hzu.campus.data.InfoCardOptions.decode("""{"contents":["wallet","wallet","unknown"],"theme":"unknown"}""")
        assertEquals(listOf("wallet"), options.contents)
        assertEquals("light", options.theme)
        assertFalse(options.background)
        assertEquals(listOf("course"), com.hzu.campus.data.InfoCardOptions.decode("corrupt").contents)
        assertEquals(listOf("course"), com.hzu.campus.data.InfoCardOptions.decode("""{"contents":[]}""").contents)
    }
    @Test fun staleBoundaryAndClockRollbackAreVisible() {
        val sixHours = 21600000L
        assertFalse(com.hzu.campus.data.InfoCardOptions.stale(100, sixHours + 99))
        assertTrue(com.hzu.campus.data.InfoCardOptions.stale(100, sixHours + 100))
        assertTrue(com.hzu.campus.data.InfoCardOptions.stale(100, 99))
        assertTrue(com.hzu.campus.data.InfoCardOptions.stale(0, 0))
    }

    @Test fun backgroundWorkRequiresOptInAndOnlyRequestsSelectedServices() {
        assertTrue(com.hzu.campus.data.InfoCardOptions(listOf("wallet")).services().isEmpty())
        assertTrue(com.hzu.campus.data.InfoCardOptions(background = true).services().isEmpty())
        assertEquals(listOf("wallet", "utilities"), com.hzu.campus.data.InfoCardOptions(
            listOf("course", "wallet", "wallet", "utilities"), background = true).services())
    }
    @Test fun privacyRemovesSensitiveValuesAndDetailsFromRemoteContent() {
        val card = InfoCardData.Card("下节课", "课程名称", "08:00 A101")
        val hidden = InfoCardData.visible(card, true)
        assertFalse(hidden.toString().contains("课程名称"))
        assertFalse(hidden.toString().contains("A101"))
        assertEquals(card, InfoCardData.visible(card, false))
        assertFalse(InfoCardData.visible(InfoCardData.Card("钱包", "99.00", "寝室A101"), true).toString().contains("99.00"))
    }
}
