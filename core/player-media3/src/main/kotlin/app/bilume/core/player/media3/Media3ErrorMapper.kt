@file:Suppress("UnstableApiUsage")

package app.bilume.core.player.media3

import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlaybackException
import app.bilume.core.common.AppError
import app.bilume.core.common.MediaErrorKind

/**
 * Media3 失败分类，供 UI 决定提示、重试或回退（docs/player-engine.md §6）。
 */
enum class Media3FailureCategory {
    Timeout,
    Offline,
    Network,
    Decode,
    Source,
    Drm,
    Expired,
    Account,
    Region,
    Content,
    Unsupported,
    Other,
}

/**
 * 一次错误映射的完整结果：统一错误、媒体分类、失败类别与是否可重试。
 */
data class MappedMediaError(
    val error: AppError,
    val kind: MediaErrorKind,
    val category: Media3FailureCategory,
    val isRetryable: Boolean,
)

/**
 * 把 Media3 的 [PlaybackException] / 错误码映射到 [AppError] 与 [MediaErrorKind]。
 *
 * - 超时与无网分别映射为 [AppError.Timeout] 与 [AppError.NetworkUnavailable]；
 * - 其余 IO 网络错误、解码错误、清单/容器解析错误、DRM 等映射为携带原始错误码的
 *   [AppError.Media]；HLS 清单/分片准备失败由 Media3 报道为清单/容器解析或 IO 错误码，
 *   同样落入对应分类；
 * - 未知错误保留原始错误码并归入 [MediaErrorKind.Unknown]；若异常类型为
 *   [ExoPlaybackException.TYPE_RENDERER]，按解码失败处理。
 */
object Media3ErrorMapper {
    const val TYPE_UNKNOWN: Int = -1

    fun map(exception: PlaybackException): AppError = classify(exception).error

    fun classify(exception: PlaybackException): MappedMediaError {
        val type = (exception as? ExoPlaybackException)?.type ?: TYPE_UNKNOWN
        return classify(exception.errorCode, type)
    }

    fun map(errorCode: Int, type: Int = TYPE_UNKNOWN): AppError = classify(errorCode, type).error

    fun classify(errorCode: Int, type: Int = TYPE_UNKNOWN): MappedMediaError {
        val mapped = when (errorCode) {
            PlaybackException.ERROR_CODE_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> MappedMediaError(
                error = AppError.Timeout,
                kind = MediaErrorKind.Network,
                category = Media3FailureCategory.Timeout,
                isRetryable = true,
            )

            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> MappedMediaError(
                error = AppError.NetworkUnavailable,
                kind = MediaErrorKind.Network,
                category = Media3FailureCategory.Offline,
                isRetryable = true,
            )

            in NETWORK_ERROR_CODES -> media(
                errorCode,
                MediaErrorKind.Network,
                Media3FailureCategory.Network,
                isRetryable = true,
            )

            in DECODE_ERROR_CODES -> media(
                errorCode,
                MediaErrorKind.Decode,
                Media3FailureCategory.Decode,
                isRetryable = true,
            )

            in SOURCE_ERROR_CODES -> media(
                errorCode,
                MediaErrorKind.UnsupportedFormat,
                Media3FailureCategory.Source,
                isRetryable = true,
            )

            in DRM_ERROR_CODES -> media(
                errorCode,
                MediaErrorKind.DrmUnsupported,
                Media3FailureCategory.Drm,
                isRetryable = false,
            )

            PlaybackException.ERROR_CODE_AUTHENTICATION_EXPIRED -> media(
                errorCode,
                MediaErrorKind.Expired,
                Media3FailureCategory.Expired,
                isRetryable = true,
            )

            PlaybackException.ERROR_CODE_PREMIUM_ACCOUNT_REQUIRED -> media(
                errorCode,
                MediaErrorKind.VipRequired,
                Media3FailureCategory.Account,
                isRetryable = false,
            )

            PlaybackException.ERROR_CODE_NOT_AVAILABLE_IN_REGION -> media(
                errorCode,
                MediaErrorKind.Region,
                Media3FailureCategory.Region,
                isRetryable = false,
            )

            PlaybackException.ERROR_CODE_PARENTAL_CONTROL_RESTRICTED -> media(
                errorCode,
                MediaErrorKind.Copyright,
                Media3FailureCategory.Content,
                isRetryable = false,
            )

            PlaybackException.ERROR_CODE_PERMISSION_DENIED -> media(
                errorCode,
                MediaErrorKind.LoginRequired,
                Media3FailureCategory.Account,
                isRetryable = false,
            )

            PlaybackException.ERROR_CODE_NOT_SUPPORTED -> media(
                errorCode,
                MediaErrorKind.UnsupportedFormat,
                Media3FailureCategory.Unsupported,
                isRetryable = true,
            )

            else -> media(
                errorCode,
                MediaErrorKind.Unknown,
                Media3FailureCategory.Other,
                isRetryable = false,
            )
        }
        if (mapped.category == Media3FailureCategory.Other &&
            type == ExoPlaybackException.TYPE_RENDERER
        ) {
            return media(
                errorCode,
                MediaErrorKind.Decode,
                Media3FailureCategory.Decode,
                isRetryable = true,
            )
        }
        return mapped
    }

    /** 清单文件写入或 MediaSource 构建失败时的统一错误。 */
    fun manifestError(): AppError.Media = AppError.Media(
        code = PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        kind = MediaErrorKind.UnsupportedFormat,
    )

    private fun media(
        errorCode: Int,
        kind: MediaErrorKind,
        category: Media3FailureCategory,
        isRetryable: Boolean,
    ): MappedMediaError = MappedMediaError(
        error = AppError.Media(errorCode, kind),
        kind = kind,
        category = category,
        isRetryable = isRetryable,
    )

    private val NETWORK_ERROR_CODES: Set<Int> = setOf(
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
        PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
    )

    private val DECODE_ERROR_CODES: Set<Int> = setOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
    )

    private val SOURCE_ERROR_CODES: Set<Int> = setOf(
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
    )

    private val DRM_ERROR_CODES: Set<Int> = setOf(
        PlaybackException.ERROR_CODE_DRM_UNSPECIFIED,
        PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED,
        PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR,
        PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
        PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION,
        PlaybackException.ERROR_CODE_DRM_SYSTEM_ERROR,
        PlaybackException.ERROR_CODE_DRM_DEVICE_REVOKED,
        PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED,
    )
}
