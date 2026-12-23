package com.example.travelcalc

import android.os.Bundle
import android.view.WindowManager
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.CaptureActivity

class SecureScanner : CaptureActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onCreate(savedInstanceState)
    }
}

internal object Pairing {
    private const val PREFIX = "TravelCalc:1:$DATA_REPO:"
    fun valid(token: String) = Regex("github_pat_[A-Za-z0-9_]{20,180}").matches(token)
    fun parse(text: String) = text.takeIf { it.startsWith(PREFIX) }
        ?.removePrefix(PREFIX)?.takeIf(::valid)
    fun matrix(token: String) = QRCodeWriter().encode(PREFIX + token, BarcodeFormat.QR_CODE, 768, 768)
}
