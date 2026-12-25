package dev.jdtech.jellyfin.seerr.data

import java.io.IOException
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** Seerr has refused a request, [message] is its reason in English. */
class SeerrHttpException(val code: Int, message: String?) :
    IOException(message ?: "Seerr has answered with the status $code")

/** Sends requests to one Seerr server, with one login. */
internal class SeerrClient(
    baseClient: OkHttpClient,
    val address: HttpUrl,
    session: String? = null,
) {
    private val cookies = SeerrCookies(address, session)

    // The address is already the final one. A password must not be sent anywhere else.
    private val client =
        baseClient
            .newBuilder()
            .cookieJar(cookies)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

    val session: String?
        get() = cookies.session

    suspend inline fun <reified T> get(path: String, vararg query: Pair<String, String>): T =
        decode(send(createRequest(path, *query).build()))

    suspend inline fun <reified T> post(path: String, body: JsonElement? = null): T =
        decode(postWithoutResult(path, body))

    suspend fun postWithoutResult(path: String, body: JsonElement? = null): String {
        val content = body?.toString().orEmpty().toByteArray()
        val type = if (body != null) JSON_TYPE else null
        return send(createRequest(path).post(content.toRequestBody(type)).build())
    }

    suspend fun delete(path: String) {
        send(createRequest(path).delete().build())
    }

    private fun createRequest(path: String, vararg query: Pair<String, String>): Request.Builder {
        val url = address.newBuilder().addPathSegments("$API_PATH/$path")
        query.forEach { (name, value) -> url.addEncodedQueryParameter(name, encode(value)) }
        val request = Request.Builder().url(url.build())
        cookies.csrfToken?.let { request.header("X-XSRF-TOKEN", it) }
        return request
    }

    private suspend fun send(request: Request): String = client.newCall(request).await().second

    companion object {
        const val API_PATH = "api/v1"
        private val JSON_TYPE = "application/json".toMediaType()

        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            coerceInputValues = true
        }

        /** An unexpected answer is handled like a server that doesn't work. */
        inline fun <reified T> decode(content: String): T =
            try {
                json.decodeFromString<T>(content)
            } catch (e: SerializationException) {
                throw IOException("Seerr has sent an unexpected answer", e)
            }

        /** Seerr refuses all reserved characters, even those that are allowed in a query. */
        private fun encode(value: String) =
            URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace("*", "%2A")

        /** Returns the final address, after redirects, and the content. */
        suspend fun Call.await(): Pair<HttpUrl, String> =
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { cancel() }
                enqueue(
                    object : Callback {
                        override fun onFailure(call: Call, e: IOException) {
                            continuation.resumeWithException(e)
                        }

                        override fun onResponse(call: Call, response: Response) {
                            try {
                                val result = response.use { it.request.url to readContent(it) }
                                continuation.resume(result)
                            } catch (e: IOException) {
                                continuation.resumeWithException(e)
                            }
                        }
                    },
                )
            }

        private fun readContent(response: Response): String {
            val content = response.body.string()
            // 202 means that there was nothing left to request
            if (response.isSuccessful && response.code != 202) return content
            val error = runCatching { json.decodeFromString<ErrorDto>(content) }.getOrNull()
            throw SeerrHttpException(response.code, error?.message ?: error?.error)
        }
    }
}
