package app.bilume.feature.login

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * 用 ZXing core 把登录二维码地址编码为不透明位图（AUTH-01）。
 *
 * 输出始终保持白底黑码和 4 模块静区，深色模式下也能被客户端扫描；尺寸由模块数推算，
 * 上限 [TARGET_SIZE_PX]，避免为长地址生成超大 Bitmap。
 */
object QrEncoder {
    const val QUIET_ZONE_MODULES: Int = 4
    const val TARGET_SIZE_PX: Int = 640
    const val MAX_OUTPUT_SIZE_PX: Int = TARGET_SIZE_PX
    const val MAX_MODULE_SCALE: Int = 12
    const val MAX_CONTENT_BYTES: Int = 2048

    private const val WHITE: Int = 0xFFFFFFFF.toInt()
    private const val BLACK: Int = 0xFF000000.toInt()

    fun encode(content: String): QrImage {
        require(content.isNotBlank()) { "QR content must not be blank" }
        require(content.toByteArray(Charsets.UTF_8).size <= MAX_CONTENT_BYTES) { "QR content is too long" }

        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to QUIET_ZONE_MODULES,
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
        val scale = (TARGET_SIZE_PX / matrix.width).coerceIn(1, MAX_MODULE_SCALE)
        val size = matrix.width * scale
        val pixels = IntArray(size * size) { index ->
            val x = (index % size) / scale
            val y = (index / size) / scale
            if (matrix[x, y]) BLACK else WHITE
        }
        return QrImage(width = size, height = size, pixels = pixels)
    }
}
