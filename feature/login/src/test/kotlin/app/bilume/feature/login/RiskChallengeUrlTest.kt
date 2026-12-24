package app.bilume.feature.login

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RiskChallengeUrlTest {
    @Test
    fun `parses risk verify query parameters with default source`() {
        val params = parseRiskChallengeUrl(
            "https://passport.bilibili.com/h5-app/passport/risk/verify?tmp_token=tmp%2B1&request_id=req-1&source=risk",
        )

        assertEquals("tmp+1", params?.tmpToken)
        assertEquals("req-1", params?.requestId)
        assertEquals("risk", params?.source)
    }

    @Test
    fun `falls back to risk source and rejects missing tokens`() {
        val defaultSource = parseRiskChallengeUrl(
            "https://passport.bilibili.com/h5-app/passport/risk/verify?tmp_token=tmp&request_id=req",
        )
        assertEquals("risk", defaultSource?.source)

        assertNull(parseRiskChallengeUrl(null))
        assertNull(parseRiskChallengeUrl("https://passport.bilibili.com/risk?request_id=req"))
        assertNull(parseRiskChallengeUrl("https://passport.bilibili.com/risk?tmp_token=tmp"))
        assertNull(parseRiskChallengeUrl("not a url"))
    }
}
