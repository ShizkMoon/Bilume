package app.bilume.core.network

import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * bili_ticket HMAC 向量由 Python hmac 独立计算（非官方发布向量）。
 */
class BiliTicketTest {
    @Test
    fun `hexsign matches independent HMAC-SHA256 vector`() {
        assertEquals(
            "4899d09c73cc357c191a77c41562ea9a7b07e858e534040cf2a24bbadbecbbbf",
            BiliTicket.hexSign(1_702_204_169L),
        )
        assertEquals(
            "327a306250398c2b527fea0bab19f76c30baaeb93ab30c69c429445f7b9e5534",
            BiliTicket.hexSign(0L),
        )
        assertEquals(
            BiliTicket.hexSign(1_702_204_169L),
            BiliTicket.hmacSha256Hex(ProtocolConfig.BILI_TICKET_HMAC_SECRET, "ts1702204169"),
        )
    }

    @Test
    fun `params carry key id hexsign ts context and csrf`() {
        val params = BiliTicket.params(1_702_204_169L, csrf = "csrf-token")
        assertEquals("ec02", params["key_id"])
        assertEquals("4899d09c73cc357c191a77c41562ea9a7b07e858e534040cf2a24bbadbecbbbf", params["hexsign"])
        assertEquals("1702204169", params["context[ts]"])
        assertEquals("csrf-token", params["csrf"])
        assertEquals("", BiliTicket.params(1L)["csrf"])
        assertEquals(ProtocolConfig.BILI_TICKET_KEY_ID, params["key_id"])
    }

    @Test
    fun `parsePayload reads ticket ttl and wbi keys from nav`() {
        val root = BiliJson.parseToJsonElement(
            """
            {
              "ticket": "ticket-fixture",
              "created_at": 1702204169,
              "ttl": 259200,
              "nav": {
                "img": "https://i0.hdslb.com/bfs/wbi/7cd084941338484aae1ad9425b84077c.png",
                "sub": "https://i0.hdslb.com/bfs/wbi/4932caff0ff746eab6f01bf08b70ac45.png"
              },
              "unknown_extra": true
            }
            """.trimIndent(),
        ) as JsonObject
        val parsed = assertNotNull(BiliTicket.parsePayload(root))
        assertEquals("ticket-fixture", parsed.ticket)
        assertEquals(1_702_204_169L, parsed.createdAtSec)
        assertEquals(259_200L, parsed.ttlSec)
        assertEquals("7cd084941338484aae1ad9425b84077c", parsed.navImgKey)
        assertEquals("4932caff0ff746eab6f01bf08b70ac45", parsed.navSubKey)

        assertNull(BiliTicket.parsePayload(JsonObject(emptyMap())))
        assertNull(BiliTicket.parsePayload(null))
    }
}
