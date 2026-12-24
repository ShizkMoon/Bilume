package app.bilume.core.network

import kotlin.test.Test
import kotlin.test.assertEquals

class AppSignTest {
    @Test
    fun `sign sorts parameters encodes values and appends appsec before md5`() {
        val signed = AppSign.sign(
            params = mapOf(
                "local_id" to "0",
                "platform" to "android",
                "mobi_app" to "android_hd",
            ),
            appKey = AppSign.APP_KEY_ANDROID_HD,
            appSec = AppSign.APP_SEC_ANDROID_HD,
            ts = 1_702_204_169L,
        )

        assertEquals("dfca71928277209b", signed["appkey"])
        assertEquals("1702204169", signed["ts"])
        assertEquals("2363e835ed6692c875d988579ef7b24e", signed["sign"])
    }

    @Test
    fun `sign keeps empty values and encodes reserved and non ascii characters`() {
        val signed = AppSign.sign(
            params = linkedMapOf(
                "captcha" to "",
                "password" to "p a+中",
                "username" to "user@example.com",
                "sign" to "ignored",
            ),
            appKey = AppSign.APP_KEY_ANDROID,
            appSec = AppSign.APP_SEC_ANDROID,
            ts = 1_702_204_169L,
        )

        assertEquals("aa8a18ca8d6d25a35c9cc277eebe8385", signed["sign"])
        assertEquals(
            "p%20a%2B%E4%B8%AD",
            AppSign.encode("p a+中"),
        )
        assertEquals(
            "user%40example.com",
            AppSign.encode("user@example.com"),
        )
    }

    @Test
    fun `sign output is stable and does not mutate input`() {
        val params = linkedMapOf("a" to "1", "b" to "2")
        val first = AppSign.sign(params, AppSign.APP_KEY_ANDROID, AppSign.APP_SEC_ANDROID, 10L)
        val second = AppSign.sign(params, AppSign.APP_KEY_ANDROID, AppSign.APP_SEC_ANDROID, 10L)

        assertEquals(first, second)
        assertEquals(mapOf("a" to "1", "b" to "2"), params)
        assertEquals(listOf("a", "b", "appkey", "ts", "sign"), first.keys.toList())
    }
}
