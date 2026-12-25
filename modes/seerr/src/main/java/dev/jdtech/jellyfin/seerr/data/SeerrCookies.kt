package dev.jdtech.jellyfin.seerr.data

import java.util.concurrent.ConcurrentHashMap
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/** Seerr identifies the user by a cookie, which is only sent to the server it belongs to. */
internal class SeerrCookies(address: HttpUrl, session: String?) : CookieJar {
    private val cookies = ConcurrentHashMap<String, Cookie>()

    val session: String?
        get() = cookies[SESSION]?.value

    /** Only exists if the protection against forged requests is enabled in Seerr. */
    val csrfToken: String?
        get() = cookies[CSRF_TOKEN]?.value

    init {
        if (session != null) {
            cookies[SESSION] =
                Cookie.Builder()
                    .name(SESSION)
                    .value(session)
                    .hostOnlyDomain(address.host)
                    .httpOnly()
                    .apply { if (address.isHttps) secure() }
                    .build()
        }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        cookies.forEach { this.cookies[it.name] = it }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        cookies.values.filter { it.matches(url) }

    private companion object {
        const val SESSION = "connect.sid"
        const val CSRF_TOKEN = "XSRF-TOKEN"
    }
}
