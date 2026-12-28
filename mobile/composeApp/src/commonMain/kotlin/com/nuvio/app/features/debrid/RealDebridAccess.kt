package com.nuvio.app.features.debrid

import com.nuvio.app.features.streams.epochMs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString

/** The connection is no longer valid (its rights were taken away): the user has to connect again. */
internal class RealDebridDisconnectedException : IllegalStateException("Real-Debrid is no longer connected.")

/**
 * What is kept after connecting with a code, in the place of the API key: what is needed to ask for a new
 * access, not the access itself, which only lasts a while and stays in memory.
 */
internal data class RealDebridCredential(
    val clientId: String,
    val clientSecret: String,
    val refreshToken: String,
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

internal object RealDebridAccess {
    private class Access(val credential: RealDebridCredential, val token: String, val expiresAtMs: Long)

    private val mutex = Mutex()
    private var current: Access? = null

    /** Sends a request with a valid access, renewing it and repeating the request once if it was refused. */
    suspend fun <T> withToken(
        stored: String,
        send: suspend (token: String) -> DebridApiResponse<T>,
    ): DebridApiResponse<T> {
        val credential = RealDebridCredential.parse(stored)
        if (credential == null) {
            val response = send(stored)
            if (response.refusesToken()) disconnect(stored)
            return response
        }
        val token = token(credential, refusedToken = null)
        val response = send(token)
        return if (response.refusesToken()) send(token(credential, refusedToken = token)) else response
    }

    suspend fun connect(deviceCode: String): DebridDeviceAuthorizationTokenResult {
        val answer = RealDebridApiClient.getDeviceCredentials(deviceCode).takeIf { it.isSuccessful }?.body
        val clientId = answer?.clientId?.takeIf { it.isNotBlank() }
        val clientSecret = answer?.clientSecret?.takeIf { it.isNotBlank() }
        if (clientId == null || clientSecret == null) return DebridDeviceAuthorizationTokenResult.Pending

        val response = RealDebridApiClient.getToken(clientId, clientSecret, code = deviceCode)
        val refreshToken = response.body?.refreshToken?.takeIf { it.isNotBlank() }
        val access = refreshToken?.let { response.toAccess(RealDebridCredential(clientId, clientSecret, it)) }
            ?: return if (response.isDefinitiveRefusal()) {
                DebridDeviceAuthorizationTokenResult.Failed(null)
            } else {
                DebridDeviceAuthorizationTokenResult.Pending
            }
        mutex.withLock { current = access }
        return DebridDeviceAuthorizationTokenResult.Authorized(access.credential.stored())
    }

    private suspend fun token(credential: RealDebridCredential, refusedToken: String?): String = mutex.withLock {
        // The client id is the user's own, so it says whether this access belongs to the same connection.
        val known = current?.takeIf { it.credential.clientId == credential.clientId }
        if (known != null && known.token != refusedToken && epochMs() < known.expiresAtMs) {
            return@withLock known.token
        }
        val latest = known?.credential ?: credential
        val response = RealDebridApiClient.getToken(latest.clientId, latest.clientSecret, code = latest.refreshToken)
        val renewed = response.body?.refreshToken?.takeIf { it.isNotBlank() }
            ?.let { latest.copy(refreshToken = it) }
            ?: latest
        val access = response.toAccess(renewed)
        if (access == null) {
            if (response.isDefinitiveRefusal()) {
                current = null
                disconnect(latest.stored())
            }
            error("Real-Debrid did not renew the access (HTTP ${response.status}).")
        }
        current = access
        if (renewed != latest) replaceStored(latest.stored(), renewed.stored())
        access.token
    }

    private fun DebridApiResponse<RealDebridTokenDto>.toAccess(credential: RealDebridCredential): Access? {
        val token = body?.accessToken?.takeIf { isSuccessful && it.isNotBlank() } ?: return null
        val lifeMs = (body?.expiresIn ?: 0L).coerceAtLeast(0L) * 1_000L
        return Access(credential, token, expiresAtMs = epochMs() + lifeMs - EXPIRY_MARGIN_MS)
    }

    private fun disconnect(stored: String): Nothing {
        replaceStored(stored, "")
        throw RealDebridDisconnectedException()
    }

    /** Only if it is still the one saved: meanwhile the user may have connected again or changed profile. */
    private fun replaceStored(old: String, new: String) {
        if (DebridSettingsRepository.snapshot().realDebridApiKey == old) {
            DebridSettingsRepository.setRealDebridApiKey(new)
        }
    }

    private const val EXPIRY_MARGIN_MS = 60_000L
}

private fun DebridApiResponse<*>.realDebridError(): RealDebridErrorDto? =
    runCatching { DebridApiJson.json.decodeFromString<RealDebridErrorDto>(rawBody) }.getOrNull()

/** 8 is "bad token"; other 403 answers (address not allowed, no premium...) are not solved with a new access. */
internal fun DebridApiResponse<*>.refusesToken(): Boolean =
    status == 401 || (status == 403 && realDebridError()?.errorCode == 8)

/** The service itself says the connection is not valid, as opposed to being down, busy or blocking the address. */
internal fun DebridApiResponse<*>.isDefinitiveRefusal(): Boolean {
    if (status != 400 && status != 401 && status != 403) return false
    val error = realDebridError()?.takeIf { !it.error.isNullOrBlank() } ?: return false
    return error.errorCode !in TEMPORARY_ERROR_CODES
}

/** Internal error, slow down, address not allowed, service unavailable, too many requests. */
private val TEMPORARY_ERROR_CODES = setOf(-1, 5, 22, 25, 34)
