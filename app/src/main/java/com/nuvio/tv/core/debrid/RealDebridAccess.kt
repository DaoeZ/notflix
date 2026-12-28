package com.nuvio.tv.core.debrid

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nuvio.tv.data.local.DebridSettingsDataStore
import com.nuvio.tv.data.remote.api.RealDebridApi
import com.nuvio.tv.data.remote.dto.RealDebridTokenDto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.Response
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** The connection is no longer valid (its rights were taken away): the user has to connect again. */
internal class RealDebridDisconnectedException : IllegalStateException("Real-Debrid is no longer connected.")

/**
 * What is kept after connecting with a code, in the place of the API key: what is needed to ask for a new
 * access, not the access itself, which only lasts a while and stays in memory. Same format as the phone.
 */
internal data class RealDebridCredential(
    val clientId: String,
    val clientSecret: String,
    val refreshToken: String
) {
    fun stored(): String = "$PREFIX$clientId:$clientSecret:$refreshToken"

    companion object {
        private const val PREFIX = "oauth:"

        /** Null for a plain API key, which is used as it is. */
        fun parse(stored: String): RealDebridCredential? =
            stored.takeIf { it.startsWith(PREFIX) }
                ?.removePrefix(PREFIX)
                ?.split(':', limit = 3)
                ?.takeIf { parts -> parts.size == 3 && parts.none(String::isBlank) }
                ?.let { (clientId, clientSecret, refreshToken) -> RealDebridCredential(clientId, clientSecret, refreshToken) }
    }
}

@Singleton
class RealDebridAccess @Inject constructor(
    private val dataStore: DebridSettingsDataStore,
    private val api: RealDebridApi
) {
    private class Access(val credential: RealDebridCredential, val token: String, val expiresAtMs: Long)

    private val mutex = Mutex()
    private var current: Access? = null

    suspend fun startDeviceAuthorization(): DebridDeviceAuthorization? {
        val response = api.startDeviceAuthorization(OPEN_SOURCE_CLIENT_ID)
        val data = response.body()?.takeIf { response.isSuccessful } ?: return null
        val verificationUrl = data.verificationUrl?.takeIf { it.isNotBlank() } ?: return null
        return DebridDeviceAuthorization(
            providerId = DebridProviders.REAL_DEBRID_ID,
            deviceCode = data.deviceCode?.takeIf { it.isNotBlank() } ?: return null,
            userCode = data.userCode?.takeIf { it.isNotBlank() } ?: return null,
            verificationUrl = verificationUrl,
            friendlyVerificationUrl = verificationUrl,
            intervalSeconds = data.interval?.coerceAtLeast(1) ?: 5,
            expiresAt = data.expiresIn?.takeIf { it > 0 }?.let { (System.currentTimeMillis() + it * 1_000L).toString() }
        )
    }

    suspend fun redeemDeviceAuthorization(deviceCode: String): DebridDeviceAuthorizationTokenResult = try {
        connect(deviceCode)
    } catch (_: IOException) {
        // The network failed for a moment: the code is still good, so it is asked again.
        DebridDeviceAuthorizationTokenResult.Pending
    }

    private suspend fun connect(deviceCode: String): DebridDeviceAuthorizationTokenResult {
        val answer = api.getDeviceCredentials(OPEN_SOURCE_CLIENT_ID, deviceCode).takeIf { it.isSuccessful }?.body()
        val clientId = answer?.clientId?.takeIf { it.isNotBlank() }
        val clientSecret = answer?.clientSecret?.takeIf { it.isNotBlank() }
        if (clientId == null || clientSecret == null) return DebridDeviceAuthorizationTokenResult.Pending

        val response = api.getToken(clientId, clientSecret, code = deviceCode)
        val refreshToken = response.body()?.refreshToken?.takeIf { it.isNotBlank() }
        val access = refreshToken?.let { response.toAccess(RealDebridCredential(clientId, clientSecret, it)) }
            ?: return if (response.isDefinitiveRefusal()) {
                DebridDeviceAuthorizationTokenResult.Failed(null)
            } else {
                DebridDeviceAuthorizationTokenResult.Pending
            }
        mutex.withLock { current = access }
        return DebridDeviceAuthorizationTokenResult.Authorized(access.credential.stored())
    }

    /** Sends a request with a valid access, renewing it and repeating the request once if it was refused. */
    suspend fun <T> withToken(stored: String, send: suspend (authorization: String) -> Response<T>): Response<T> {
        val credential = RealDebridCredential.parse(stored)
        if (credential == null) {
            val response = send("Bearer $stored")
            if (response.refusesToken()) disconnect(stored)
            return response
        }
        val token = token(credential, refusedToken = null)
        val response = send("Bearer $token")
        return if (response.refusesToken()) {
            send("Bearer ${token(credential, refusedToken = token)}")
        } else {
            response
        }
    }

    private suspend fun token(credential: RealDebridCredential, refusedToken: String?): String = mutex.withLock {
        // The client id is the user's own, so it says whether this access belongs to the same connection.
        val known = current?.takeIf { it.credential.clientId == credential.clientId }
        if (known != null && known.token != refusedToken && System.currentTimeMillis() < known.expiresAtMs) {
            return@withLock known.token
        }
        val latest = known?.credential ?: credential
        val response = api.getToken(latest.clientId, latest.clientSecret, code = latest.refreshToken)
        val renewed = response.body()?.refreshToken?.takeIf { it.isNotBlank() }
            ?.let { latest.copy(refreshToken = it) }
            ?: latest
        val access = response.toAccess(renewed)
        if (access == null) {
            if (response.isDefinitiveRefusal()) {
                current = null
                disconnect(latest.stored())
            }
            error("Real-Debrid did not renew the access (HTTP ${response.code()}).")
        }
        current = access
        if (renewed != latest) replaceStored(latest.stored(), renewed.stored())
        access.token
    }

    private fun Response<RealDebridTokenDto>.toAccess(credential: RealDebridCredential): Access? {
        val body = body()?.takeIf { isSuccessful } ?: return null
        val token = body.accessToken?.takeIf { it.isNotBlank() } ?: return null
        val lifeMs = (body.expiresIn ?: 0L).coerceAtLeast(0L) * 1_000L
        return Access(credential, token, expiresAtMs = System.currentTimeMillis() + lifeMs - EXPIRY_MARGIN_MS)
    }

    private suspend fun disconnect(stored: String): Nothing {
        replaceStored(stored, "")
        throw RealDebridDisconnectedException()
    }

    /** Only if it is still the one saved: meanwhile the user may have connected again or changed profile. */
    private suspend fun replaceStored(old: String, new: String) {
        if (dataStore.settings.first().realDebridApiKey.trim() == old) dataStore.setRealDebridApiKey(new)
    }

    private companion object {
        /** The public id Real-Debrid gives in its documentation for open-source apps. */
        const val OPEN_SOURCE_CLIENT_ID = "X245A4XAIBGVM"
        const val EXPIRY_MARGIN_MS = 60_000L
    }
}

/** 8 is "bad token"; other 403 answers (address not allowed, no premium...) are not solved with a new access. */
private fun Response<*>.refusesToken(): Boolean =
    code() == 401 || (code() == 403 && realDebridError()?.errorCode == 8)

/** The service itself says the connection is not valid, as opposed to being down, busy or blocking the address. */
private fun Response<*>.isDefinitiveRefusal(): Boolean {
    if (code() != 400 && code() != 401 && code() != 403) return false
    val error = realDebridError()?.takeIf { it.has("error") } ?: return false
    return error.errorCode !in TEMPORARY_ERROR_CODES
}

private fun Response<*>.realDebridError(): JsonObject? =
    runCatching { JsonParser.parseString(errorBody()?.string().orEmpty()).asJsonObject }.getOrNull()

private val JsonObject.errorCode: Int?
    get() = runCatching { get("error_code")?.asInt }.getOrNull()

/** Internal error, slow down, address not allowed, service unavailable, too many requests. */
private val TEMPORARY_ERROR_CODES = setOf(-1, 5, 22, 25, 34)
