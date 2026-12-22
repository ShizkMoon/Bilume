package app.bilume.core.network

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * WBI 签名测试向量由 Python hashlib 按公开算法独立计算（非官方发布向量），
 * 用于锁定过滤、排序、RFC3986 编码与 MD5 拼接行为。
 */
class WbiSignerTest {
    private val keys = WbiKeys(
        imgKey = "7cd084941338484aae1ad9425b84077c",
        subKey = "4932caff0ff746eab6f01bf08b70ac45",
        fetchedAtEpochMs = 1_700_000_000_000L,
    )

    @Test
    fun `mixin table is a complete permutation of 0 to 63`() {
        val table = ProtocolConfig.WBI_MIXIN_KEY_ENC_TAB
        assertEquals(64, table.size)
        assertEquals((0..63).toList(), table.sorted())
    }

    @Test
    fun `mixin key reorders concatenated img and sub keys`() {
        assertEquals(
            "ea1db124af3c7062474693fa704f4ff8",
            WbiSigner.mixinKey(keys.imgKey, keys.subKey),
        )
    }

    @Test
    fun `sign produces sorted filtered query and md5 w_rid`() {
        val signed = WbiSigner.sign(
            url = "https://api.bilibili.com/x/test",
            params = mapOf("foo" to "114", "bar" to "514", "baz" to "1919810"),
            wtsEpochSeconds = 1_702_204_169L,
            keys = keys,
        )
        assertEquals(
            "https://api.bilibili.com/x/test" +
                "?bar=514&baz=1919810&foo=114&wts=1702204169" +
                "&w_rid=6149fdadf571698ca7e6a567265cd0ee",
            signed,
        )
    }

    @Test
    fun `sign strips forbidden chars and uses RFC3986 percent encoding`() {
        assertEquals("a b~中", WbiSigner.filterChars("a b!'()*~中"))
        assertEquals("a%20b~%E4%B8%AD", WbiSigner.percentEncode("a b~中"))

        val query = WbiSigner.signQuery(
            params = mapOf("keyword" to "a b!'()*~中", "page" to "1"),
            wtsEpochSeconds = 1_700_000_000L,
            keys = keys,
        )
        assertEquals(
            "keyword=a%20b~%E4%B8%AD&page=1&wts=1700000000" +
                "&w_rid=2f2bae3f63c2fa4755036579e69cba95",
            query,
        )
    }

    @Test
    fun `existing w_rid and wts params are ignored and regenerated`() {
        val clean = WbiSigner.signQuery(mapOf("foo" to "114"), 1_702_204_169L, keys)
        val dirty = WbiSigner.signQuery(
            mapOf("foo" to "114", "w_rid" to "deadbeef", "wts" to "1"),
            1_702_204_169L,
            keys,
        )
        assertEquals(clean, dirty)
        assertFalse(dirty.contains("deadbeef"))
    }

    @Test
    fun `signer uses cached keys and returns null without them`() {
        val store = InMemoryWbiKeyStore()
        val signer = WbiSigner(store)
        assertNull(signer.sign("https://api.bilibili.com/x", mapOf("a" to "1"), 10L))

        store.save(keys)
        val signed = signer.sign("https://api.bilibili.com/x", mapOf("a" to "1"), 10L)
        assertNotNull(signed)
        assertTrue(signed.contains("w_rid="))
        assertEquals(WbiSigner.sign("https://api.bilibili.com/x", mapOf("a" to "1"), 10L, keys), signed)

        store.clear()
        assertNull(store.get())
        assertNull(signer.sign("https://api.bilibili.com/x", mapOf("a" to "1"), 10L))
    }

    @Test
    fun `keys freshness uses 24h ttl`() {
        assertFalse(keys.copy(fetchedAtEpochMs = 0L).isFresh(keys.fetchedAtEpochMs))
        assertTrue(keys.isFresh(keys.fetchedAtEpochMs))
        assertTrue(keys.isFresh(keys.fetchedAtEpochMs + ProtocolConfig.WBI_KEY_TTL_MS))
        assertFalse(keys.isFresh(keys.fetchedAtEpochMs + ProtocolConfig.WBI_KEY_TTL_MS + 1))
    }

    @Test
    fun `extractWbiKey takes file name without extension`() {
        assertEquals(
            "7cd084941338484aae1ad9425b84077c",
            extractWbiKey("https://i0.hdslb.com/bfs/wbi/7cd084941338484aae1ad9425b84077c.png"),
        )
        assertEquals("abc", extractWbiKey("https://i0.hdslb.com/bfs/wbi/abc.png?x=1"))
        assertNull(extractWbiKey("https://i0.hdslb.com/bfs/wbi/"))
    }
}
