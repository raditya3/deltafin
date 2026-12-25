package dev.jdtech.jellyfin.seerr.data

import dev.jdtech.jellyfin.seerr.data.SeerrClient.Companion.await
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber

/** Completes the address that the user has entered. */
internal class SeerrServerFinder(private val client: OkHttpClient) {
    /** Null if there is no Seerr at any of the possible addresses. */
    suspend fun find(input: String): HttpUrl? = coroutineScope {
        getCandidates(input).map { async { check(it) } }.firstNotNullOfOrNull { it.await() }
    }

    private suspend fun check(address: HttpUrl): HttpUrl? {
        val url = address.newBuilder().addPathSegments(STATUS_PATH).build()
        return try {
            val (finalUrl, content) = client.newCall(Request.Builder().url(url).build()).await()
            SeerrClient.decode<StatusDto>(content)
            finalUrl.toString().substringBefore(STATUS_PATH).toHttpUrlOrNull()
        } catch (e: IOException) {
            Timber.i("No Seerr at %s: %s", address, e.message)
            null
        }
    }

    companion object {
        private const val STATUS_PATH = "${SeerrClient.API_PATH}/status"
        private const val DEFAULT_PORT = 5055

        /** The safest one first. */
        fun getCandidates(input: String): List<HttpUrl> {
            val address = input.trim().trimEnd('/')
            if ("://" in address) return listOfNotNull(address.toHttpUrlOrNull())
            val http = "http://$address".toHttpUrlOrNull()
            val hasPort = address.substringBefore('/').contains(Regex(":\\d+$"))
            return listOfNotNull(
                "https://$address".toHttpUrlOrNull(),
                http,
                http?.newBuilder()?.port(DEFAULT_PORT)?.build().takeUnless { hasPort },
            )
        }
    }
}
