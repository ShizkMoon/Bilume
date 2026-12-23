package app.bilume.core.ui

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.MediaErrorKind
import app.bilume.core.designsystem.BilumeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiMessageTest {
    @Test
    fun `network unavailable asks to check network and retry`() {
        val message = AppError.NetworkUnavailable.toUiMessage()
        assertEquals("网络不可用", message.title)
        assertEquals("检查网络连接后重试", message.description)
        assertTrue(message.canRetry)
        assertEquals(UiNextAction.CheckNetwork, message.nextAction)
    }

    @Test
    fun `network errors map to the shared offline state`() {
        assertEquals(
            BilumeState.Offline(
                title = "网络不可用",
                description = "检查网络连接后重试",
                canRetry = true,
            ),
            AppError.NetworkUnavailable.toBilumeState(),
        )
    }

    @Test
    fun `non network errors map to the shared error state`() {
        assertEquals(
            BilumeState.Error(
                title = "请求超时",
                description = "检查网络后重试",
                canRetry = true,
            ),
            AppError.Timeout.toBilumeState(),
        )
    }

    @Test
    fun `api unauthorized offers login and not retry`() {
        val message = AppError.Api(
            code = -101,
            message = "账号未登录",
            kind = ApiErrorKind.Unauthorized,
        ).toUiMessage()
        assertEquals("登录已失效", message.title)
        assertFalse(message.canRetry)
        assertEquals(UiNextAction.Login, message.nextAction)
    }

    @Test
    fun `login required offers login and not retry`() {
        val message = AppError.LoginRequired.toUiMessage()
        assertEquals("需要登录", message.title)
        assertFalse(message.canRetry)
        assertEquals(UiNextAction.Login, message.nextAction)
    }

    @Test
    fun `http status maps to actionable copy`() {
        assertEquals(UiNextAction.Login, AppError.Http(401).toUiMessage().nextAction)
        assertFalse(AppError.Http(403).toUiMessage().canRetry)
        assertEquals("内容不存在", AppError.Http(404).toUiMessage().title)
        assertTrue(AppError.Http(429).toUiMessage().canRetry)
        assertTrue(AppError.Http(503).toUiMessage().canRetry)
        assertTrue(AppError.Http(418).toUiMessage().canRetry)
    }

    @Test
    fun `unknown errors do not leak exception details`() {
        val cause = IllegalStateException("secret token=abc at com.example.Stack")
        val message = AppError.Unknown(cause).toUiMessage()
        assertEquals("请求失败", message.title)
        assertEquals("请稍后重试", message.description)
        assertTrue(message.canRetry)
        assertEquals(UiNextAction.Retry, message.nextAction)
        val combined = message.title + message.description
        assertFalse(combined.contains("secret"))
        assertFalse(combined.contains("IllegalStateException"))
        assertFalse(combined.contains("com.example"))
    }

    @Test
    fun `parse error does not leak path or cause`() {
        val message = AppError.Parse(
            path = "data.list[0].owner.mid",
            cause = "kotlinx.serialization.MissingFieldException: mid",
        ).toUiMessage()
        assertEquals("内容解析失败", message.title)
        val combined = message.title + message.description
        assertFalse(combined.contains("owner"))
        assertFalse(combined.contains("MissingFieldException"))
    }

    @Test
    fun `api unknown does not leak server message`() {
        val message = AppError.Api(
            code = -400,
            message = "<script>alert(1)</script>",
            kind = ApiErrorKind.Unknown,
        ).toUiMessage()
        assertEquals("请求失败", message.title)
        assertFalse((message.title + message.description).contains("script"))
    }

    @Test
    fun `media errors map playback branches`() {
        val vip = AppError.Media(code = 87007, kind = MediaErrorKind.VipRequired).toUiMessage()
        assertEquals("需要大会员", vip.title)
        assertFalse(vip.canRetry)

        val expired = AppError.Media(code = 87014, kind = MediaErrorKind.Expired).toUiMessage()
        assertEquals("播放地址已过期", expired.title)
        assertTrue(expired.canRetry)
        assertEquals(UiNextAction.Retry, expired.nextAction)

        val login = AppError.Media(code = 87009, kind = MediaErrorKind.LoginRequired).toUiMessage()
        assertEquals(UiNextAction.Login, login.nextAction)
        assertFalse(login.canRetry)

        val network = AppError.Media(code = 0, kind = MediaErrorKind.Network).toUiMessage()
        assertEquals(UiNextAction.CheckNetwork, network.nextAction)
        assertTrue(network.canRetry)
    }

    @Test
    fun `risk control asks verification and can retry`() {
        val message = AppError.Api(
            code = -352,
            message = "风控校验失败",
            kind = ApiErrorKind.RiskControl,
        ).toUiMessage()
        assertEquals("操作过于频繁", message.title)
        assertTrue(message.canRetry)
        assertEquals(UiNextAction.Retry, message.nextAction)
    }

    @Test
    fun `every known error maps to non blank copy`() {
        val errors: List<AppError> = listOf(
            AppError.NetworkUnavailable,
            AppError.Timeout,
            AppError.Http(500),
            AppError.Parse("path", "cause"),
            AppError.Media(0, MediaErrorKind.Decode),
            AppError.Media(0, MediaErrorKind.Copyright),
            AppError.Media(0, MediaErrorKind.Region),
            AppError.Media(0, MediaErrorKind.PaidRequired),
            AppError.Media(0, MediaErrorKind.PreviewOnly),
            AppError.Media(0, MediaErrorKind.DrmUnsupported),
            AppError.Media(0, MediaErrorKind.UnsupportedFormat),
            AppError.Media(0, MediaErrorKind.Unknown),
            AppError.LoginRequired,
            AppError.Unknown(null),
        ) + ApiErrorKind.entries.map { AppError.Api(-1, "", it) }
        errors.forEach { error ->
            val message = error.toUiMessage()
            assertTrue(error.toString(), message.title.isNotBlank())
            assertTrue(error.toString(), message.description.isNotBlank())
            assertFalse(error.toString(), message.title.contains("Exception"))
        }
    }
}
