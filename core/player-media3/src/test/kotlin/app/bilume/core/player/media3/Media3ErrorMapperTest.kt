package app.bilume.core.player.media3

import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlaybackException
import app.bilume.core.common.AppError
import app.bilume.core.common.MediaErrorKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Media3ErrorMapperTest {

    @Test
    fun `timeout codes map to timeout error`() {
        val timeout = Media3ErrorMapper.classify(PlaybackException.ERROR_CODE_TIMEOUT)
        val ioTimeout = Media3ErrorMapper.classify(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        )

        assertEquals(AppError.Timeout, timeout.error)
        assertEquals(MediaErrorKind.Network, timeout.kind)
        assertEquals(Media3FailureCategory.Timeout, timeout.category)
        assertTrue(timeout.isRetryable)
        assertEquals(AppError.Timeout, ioTimeout.error)
        assertEquals(Media3FailureCategory.Timeout, ioTimeout.category)
    }

    @Test
    fun `connection failed maps to network unavailable`() {
        val mapped = Media3ErrorMapper.classify(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        )

        assertEquals(AppError.NetworkUnavailable, mapped.error)
        assertEquals(MediaErrorKind.Network, mapped.kind)
        assertEquals(Media3FailureCategory.Offline, mapped.category)
        assertTrue(mapped.isRetryable)
    }

    @Test
    fun `other network codes map to media network error`() {
        val badHttp = Media3ErrorMapper.classify(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)

        assertEquals(
            AppError.Media(
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                MediaErrorKind.Network,
            ),
            badHttp.error,
        )
        assertEquals(Media3FailureCategory.Network, badHttp.category)
        assertTrue(badHttp.isRetryable)
        assertEquals(
            AppError.Media(
                PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
                MediaErrorKind.Network,
            ),
            Media3ErrorMapper.map(PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW),
        )
    }

    @Test
    fun `decoder failures map to decode error`() {
        val code = PlaybackException.ERROR_CODE_DECODING_FAILED
        val mapped = Media3ErrorMapper.classify(code)

        assertEquals(AppError.Media(code, MediaErrorKind.Decode), mapped.error)
        assertEquals(Media3FailureCategory.Decode, mapped.category)
        assertTrue(mapped.isRetryable)
        assertEquals(
            MediaErrorKind.Decode,
            Media3ErrorMapper.classify(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED).kind,
        )
        assertEquals(
            MediaErrorKind.Decode,
            Media3ErrorMapper.classify(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED).kind,
        )
    }

    @Test
    fun `manifest and container failures map to source errors`() {
        val manifest = PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED
        val mapped = Media3ErrorMapper.classify(manifest)

        assertEquals(AppError.Media(manifest, MediaErrorKind.UnsupportedFormat), mapped.error)
        assertEquals(Media3FailureCategory.Source, mapped.category)
        assertTrue(mapped.isRetryable)
        assertEquals(
            Media3FailureCategory.Source,
            Media3ErrorMapper.classify(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND).category,
        )
        assertEquals(
            Media3ErrorMapper.manifestError(),
            AppError.Media(manifest, MediaErrorKind.UnsupportedFormat),
        )
    }

    @Test
    fun `drm codes map to unsupported drm error`() {
        val code = PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED
        val mapped = Media3ErrorMapper.classify(code)

        assertEquals(AppError.Media(code, MediaErrorKind.DrmUnsupported), mapped.error)
        assertEquals(Media3FailureCategory.Drm, mapped.category)
        assertFalse(mapped.isRetryable)
        assertEquals(
            MediaErrorKind.DrmUnsupported,
            Media3ErrorMapper.classify(PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED).kind,
        )
    }

    @Test
    fun `account region and content codes keep specific media kinds`() {
        val expired = Media3ErrorMapper.classify(PlaybackException.ERROR_CODE_AUTHENTICATION_EXPIRED)
        assertEquals(MediaErrorKind.Expired, expired.kind)
        assertEquals(Media3FailureCategory.Expired, expired.category)
        assertTrue(expired.isRetryable)

        val vip = Media3ErrorMapper.classify(PlaybackException.ERROR_CODE_PREMIUM_ACCOUNT_REQUIRED)
        assertEquals(MediaErrorKind.VipRequired, vip.kind)
        assertEquals(Media3FailureCategory.Account, vip.category)
        assertFalse(vip.isRetryable)

        val region = Media3ErrorMapper.classify(PlaybackException.ERROR_CODE_NOT_AVAILABLE_IN_REGION)
        assertEquals(MediaErrorKind.Region, region.kind)
        assertEquals(Media3FailureCategory.Region, region.category)

        val copyright = Media3ErrorMapper.classify(
            PlaybackException.ERROR_CODE_PARENTAL_CONTROL_RESTRICTED,
        )
        assertEquals(MediaErrorKind.Copyright, copyright.kind)
        assertEquals(Media3FailureCategory.Content, copyright.category)

        val login = Media3ErrorMapper.classify(PlaybackException.ERROR_CODE_PERMISSION_DENIED)
        assertEquals(MediaErrorKind.LoginRequired, login.kind)
        assertEquals(Media3FailureCategory.Account, login.category)
    }

    @Test
    fun `not supported maps to unsupported format and is retryable`() {
        val code = PlaybackException.ERROR_CODE_NOT_SUPPORTED
        val mapped = Media3ErrorMapper.classify(code)

        assertEquals(AppError.Media(code, MediaErrorKind.UnsupportedFormat), mapped.error)
        assertEquals(Media3FailureCategory.Unsupported, mapped.category)
        assertTrue(mapped.isRetryable)
    }

    @Test
    fun `unknown error stays unknown unless renderer type`() {
        val unknown = Media3ErrorMapper.classify(PlaybackException.ERROR_CODE_UNSPECIFIED)

        assertEquals(
            AppError.Media(PlaybackException.ERROR_CODE_UNSPECIFIED, MediaErrorKind.Unknown),
            unknown.error,
        )
        assertEquals(Media3FailureCategory.Other, unknown.category)
        assertFalse(unknown.isRetryable)

        val renderer = Media3ErrorMapper.classify(
            PlaybackException.ERROR_CODE_UNSPECIFIED,
            ExoPlaybackException.TYPE_RENDERER,
        )
        assertEquals(
            AppError.Media(PlaybackException.ERROR_CODE_UNSPECIFIED, MediaErrorKind.Decode),
            renderer.error,
        )
        assertEquals(Media3FailureCategory.Decode, renderer.category)
        assertTrue(renderer.isRetryable)

        val unexpected = Media3ErrorMapper.classify(
            PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK,
            ExoPlaybackException.TYPE_UNEXPECTED,
        )
        assertTrue(unexpected.error is AppError.Media)
        assertEquals(MediaErrorKind.Unknown, unexpected.kind)
    }
}
