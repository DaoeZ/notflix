package com.nuvio.tv.core.qr

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

object QrCodeGenerator {

    fun generate(content: String, size: Int = 512, margin: Int = 4): Bitmap {
        val writer = QRCodeWriter()
        val bitMatrix = writer.encode(
            content,
            BarcodeFormat.QR_CODE,
            size,
            size,
            mapOf(EncodeHintType.MARGIN to margin.coerceAtLeast(0))
        )

        val pixels = IntArray(size * size) { if (bitMatrix[it % size, it / size]) Color.BLACK else Color.WHITE }
        val code = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        val cornerRadius = size * 0.06f
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(output).drawRoundRect(
            RectF(0f, 0f, size.toFloat(), size.toFloat()), cornerRadius, cornerRadius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(code, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        )

        return output
    }
}
