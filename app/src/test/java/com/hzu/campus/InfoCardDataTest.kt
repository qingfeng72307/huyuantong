package com.hzu.campus

import com.hzu.campus.data.InfoCardData
import org.junit.Assert.*
import org.junit.Test

class InfoCardDataTest {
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
}
