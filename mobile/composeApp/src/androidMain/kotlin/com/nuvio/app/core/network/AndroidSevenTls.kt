package com.nuvio.app.core.network

import android.os.Build
import android.util.Log
import java.security.Security
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import org.conscrypt.Conscrypt

/**
 * Android 7.0 only offers the P-256 curve, so servers whose certificate uses P-384 answer «Handshake failed».
 * There, and only there, the app connects with its own Conscrypt. Call it before any network client exists.
 */
internal object AndroidSevenTls {
    fun install() {
        if (Build.VERSION.SDK_INT != Build.VERSION_CODES.N) return
        try {
            Security.insertProviderAt(Conscrypt.newProvider(), 1)
            // HttpURLConnection keeps the system's sockets unless its own default changes too.
            val context = SSLContext.getInstance("TLS").apply { init(null, null, null) }
            HttpsURLConnection.setDefaultSSLSocketFactory(context.socketFactory)
        } catch (error: Throwable) {
            Log.w("AndroidSevenTls", "Conscrypt is not available: ${error.message}")
        }
    }
}
