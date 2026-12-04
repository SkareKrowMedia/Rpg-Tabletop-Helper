package com.tablecompanion.net

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * The join QR code, as a PNG. The image is written here (rather than with zxing's
 * `javase` writer, which needs java.awt) so the same code runs on Android.
 */
object Qr {

    fun matrix(content: String, size: Int = 320): BitMatrix {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 1,
            EncodeHintType.CHARACTER_SET to "UTF-8",
        )
        return QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
    }

    fun png(content: String, size: Int = 320): ByteArray = png(matrix(content, size))

    private fun png(matrix: BitMatrix): ByteArray {
        // 8-bit RGB scanlines, each prefixed with PNG filter type 0 (none).
        val width = matrix.width
        val height = matrix.height
        val raw = ByteArray(height * (1 + width * 3))
        var index = 0
        for (y in 0 until height) {
            raw[index++] = 0
            for (x in 0 until width) {
                val value: Byte = if (matrix.get(x, y)) 0x00 else 0xFF.toByte()
                raw[index++] = value
                raw[index++] = value
                raw[index++] = value
            }
        }

        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A))
        val header = ByteArrayOutputStream().apply {
            writeInt(width)
            writeInt(height)
            // bit depth 8, colour type 2 (RGB), then the standard compression/filter/interlace bytes.
            write(byteArrayOf(8, 2, 0, 0, 0))
        }
        out.writeChunk("IHDR", header.toByteArray())
        out.writeChunk("IDAT", deflate(raw))
        out.writeChunk("IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun deflate(bytes: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_SPEED)
        deflater.setInput(bytes)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (!deflater.finished()) {
            out.write(buffer, 0, deflater.deflate(buffer))
        }
        deflater.end()
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeInt(value: Int) {
        write(byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte()))
    }

    private fun ByteArrayOutputStream.writeChunk(type: String, data: ByteArray) {
        writeInt(data.size)
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        write(typeBytes)
        write(data)
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }
        writeInt(crc.value.toInt())
    }
}
