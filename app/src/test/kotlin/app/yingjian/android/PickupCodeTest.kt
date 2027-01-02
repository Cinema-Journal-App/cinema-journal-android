package app.yingjian.android

import org.junit.Assert.*
import org.junit.Test

class PickupCodeTest {
    @Test fun readablePickupTextFiltersUrlsAndNoise() {
        assertEquals("1234 5678", readablePickupText(" 1234 5678 "))
        assertEquals("AB12-9087", readablePickupText("AB12-9087"))
        assertNull(readablePickupText(null))
        assertNull(readablePickupText("123"))
        assertNull(readablePickupText("https://m.maoyan.com/ticket/123456"))
        assertNull(readablePickupText("http://example.com"))
        assertNull(readablePickupText("{\"ticket\":\"1234567890123456789012345\"}"))
    }

    @Test fun rankPickupCodesPrefersPrimaryTwoDCodes() {
        val primaryQr = PickupBox(100, 120, 420, 440, twoD = true, displayText = "88662211")
        val secondQr = PickupBox(100, 500, 420, 820, twoD = true, displayText = "88662212")
        val tinyPromoQr = PickupBox(700, 1400, 770, 1470, twoD = true, displayText = null)
        val barcode = PickupBox(100, 900, 520, 1020, twoD = false, displayText = "99990000")

        val ranked = rankPickupCodes(listOf(barcode, tinyPromoQr, secondQr, primaryQr), 1080, 1920)
        assertEquals(listOf(primaryQr, secondQr), ranked)

        // 仅有一维条码时保留条码作为兜底。
        val onlyBarcode = rankPickupCodes(listOf(barcode), 1080, 1920)
        assertEquals(listOf(barcode), onlyBarcode)
    }
}
