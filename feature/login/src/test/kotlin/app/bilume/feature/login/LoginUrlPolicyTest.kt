package app.bilume.feature.login

import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class LoginUrlPolicyTest {

    @Test
    fun `accepts https urls on bilibili login hosts`() {
        assertTrue(
            LoginUrlPolicy.canOpenInBrowser(
                "https://passport.bilibili.com/h5-app/passport/login/scan?qrcode_key=abc",
            ),
        )
        assertTrue(LoginUrlPolicy.canOpenInBrowser("https://account.bilibili.com/account/home"))
        assertTrue(LoginUrlPolicy.canOpenInBrowser("https://passport.bilibili.com:443/login"))
        assertTrue(LoginUrlPolicy.canOpenInBrowser("HTTPS://PASSPORT.BILIBILI.COM/login"))
    }

    @Test
    fun `rejects non https non whitelisted and deceptive urls`() {
        val rejected = listOf(
            "",
            "   ",
            "http://passport.bilibili.com/login",
            "https://evil.example.com/login",
            "https://passport.bilibili.com.evil.example.com/login",
            "https://evilpassport.bilibili.com/login",
            "https://passport.bilibili.com@evil.example.com/login",
            "https://user@passport.bilibili.com/login",
            "https://passport.bilibili.com:8443/login",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "data:text/html,login",
            "//passport.bilibili.com/login",
            "https://passport.bilibili.com/login x",
            "https://passport.bilibili.com/lo gin",
        )

        for (url in rejected) {
            assertFalse(LoginUrlPolicy.canOpenInBrowser(url), "expected rejection: $url")
        }
    }
}
