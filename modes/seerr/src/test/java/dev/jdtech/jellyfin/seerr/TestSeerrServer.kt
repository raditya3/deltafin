package dev.jdtech.jellyfin.seerr

import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest

/** Imitates the parts of a Seerr server that the app uses. */
class TestSeerrServer : Closeable {
    private val server = MockWebServer()

    val requests = CopyOnWriteArrayList<RecordedRequest>()

    /** Replaces the answer to every request with a path that ends with the key. */
    val overrides = ConcurrentHashMap<String, () -> MockResponse>()

    /** The answers by path, for example "movie/10". */
    val recommendations = ConcurrentHashMap<String, String>()

    @Volatile var session = "s%3Asession1"
    @Volatile var isInitialized = true
    @Volatile var hasQuickConnect = true
    @Volatile var hasCsrfProtection = false
    @Volatile var permissions = 32
    /** Seerr asks Jellyfin if the code was confirmed. */
    @Volatile var isCodeConfirmed: () -> Boolean = { true }

    val host: String
        get() = "${server.hostName}:${server.port}"

    val address: String
        get() = "http://$host/"

    init {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    val path = request.url.encodedPath
                    val override = overrides.entries.firstOrNull { path.endsWith(it.key) }
                    return override?.value?.invoke() ?: respond(request)
                }
            }
        server.start()
    }

    fun requestsTo(path: String, method: String = "GET") = requests.filter {
        it.url.encodedPath == "/api/v1/$path" && it.method == method
    }

    fun json(body: String, code: Int = 200): MockResponse =
        MockResponse.Builder()
            .code(code)
            .addHeader("Content-Type", "application/json")
            .body(body)
            .build()

    override fun close() = server.close()

    private fun respond(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath.removePrefix("/api/v1/")
        val cookies = request.headers["Cookie"].orEmpty()
        if (hasCsrfProtection && request.method != "GET") {
            val isValid =
                "_csrf=secret" in cookies && request.headers["X-XSRF-TOKEN"] == "csrf-token"
            if (!isValid) return json("""{"message":"invalid csrf token"}""", 403)
        }
        val body = request.body?.utf8().orEmpty()
        return when (path) {
            "status" -> json("""{"version":"3.5.2","updateAvailable":false}""")
            "settings/public" -> publicSettings()
            "auth/jellyfin/quickconnect/initiate" ->
                if (hasQuickConnect) json("""{"code":"123456","secret":"secret"}""")
                else json("""{"message":"Failed to initiate Quick Connect."}""", 500)
            "auth/jellyfin/quickconnect/authenticate" ->
                if (isCodeConfirmed()) logIn() else json("""{"message":"Access denied."}""", 403)
            "auth/jellyfin",
            "auth/local" ->
                when {
                    "\"password\":\"correct\"" !in body -> json("""{"message":"Wrong"}""", 401)
                    "\"unknown\"" in body -> json("""{"message":"Access denied."}""", 403)
                    else -> logIn()
                }
            else ->
                if ("connect.sid=$session" in cookies) respondToUser(request, path)
                else json("""{"status":403,"error":"You do not have permission"}""", 403)
        }
    }

    private fun publicSettings(): MockResponse {
        val answer =
            json(
                """
                {"initialized":$isInitialized,"mediaServerType":2,"localLogin":true,
                "mediaServerLogin":true,"partialRequestsEnabled":true,
                "enableSpecialEpisodes":false,"somethingNew":[1]}
                """,
            )
        if (!hasCsrfProtection) return answer
        return answer
            .newBuilder()
            .addHeader("Set-Cookie", "_csrf=secret; Path=/; HttpOnly")
            .addHeader("Set-Cookie", "XSRF-TOKEN=csrf-token; Path=/")
            .build()
    }

    private fun logIn(): MockResponse =
        json("""{"id":7,"permissions":$permissions}""")
            .newBuilder()
            .addHeader("Set-Cookie", "connect.sid=$session; Path=/; HttpOnly; SameSite=Lax")
            .build()

    private fun respondToUser(request: RecordedRequest, path: String): MockResponse =
        when {
            path == "auth/me" -> json("""{"id":7,"permissions":$permissions}""")
            path == "auth/logout" -> json("""{"status":"ok"}""")
            path == "search" ->
                json(
                    """
                    {"page":${request.url.queryParameter("page")},"totalPages":2,"results":[
                    {"id":10,"mediaType":"movie","title":"Sintel","releaseDate":"2010-09-27",
                    "posterPath":"/sintel.jpg","voteAverage":7.4},
                    {"id":10,"mediaType":"tv","name":"Pioneer One","firstAirDate":"",
                    "posterPath":null,"mediaInfo":{"status":3}},
                    {"id":11,"mediaType":"person","name":"Somebody"},
                    {"id":12,"mediaType":"person","name":"Halina Reijn",
                    "profilePath":"/halina.jpg","knownFor":[]}]}
                    """,
                )
            path == "discover/genreslider/movie" ->
                json(
                    """
                    [{"id":28,"name":"Action","backdrops":["/a.jpg","/b.jpg"]},
                    {"id":12,"name":"Adventure","backdrops":["/a.jpg","/b.jpg"]},
                    {"id":99,"name":"Documentary","backdrops":[]}]
                    """,
                )
            path.endsWith("/recommendations") ->
                json(recommendations[path.removeSuffix("/recommendations")] ?: EMPTY_PAGE)
            path.startsWith("discover/") ->
                json(
                    """
                    {"page":1,"totalPages":1,"results":[
                    {"id":10,"mediaType":"movie","title":"Sintel"}]}
                    """,
                )
            path == "movie/10" ->
                json(
                    """
                    {"id":10,"title":"Sintel","releaseDate":"2010-09-27","runtime":15,
                    "overview":"A dragon","genres":[{"id":1,"name":"Fantasy"}],
                    "credits":{"cast":[
                    {"id":12,"name":"Halina Reijn","character":"Sintel","profilePath":"/h.jpg"},
                    {"id":13,"name":"Thom Hoffman","character":"Shaman"},
                    {"id":12,"name":"Halina Reijn","character":"Narrator"}],"crew":[]}}
                    """,
                )
            path == "person/12/combined_credits" -> json(FILMOGRAPHY)
            path == "tv/20" -> json(SHOW)
            path == "request" && request.method == "POST" -> json("""{"id":1}""", 201)
            path == "request" ->
                json(
                    """
                    {"pageInfo":{"pages":1},"results":[
                    {"id":3,"status":1,"type":"tv","media":{"tmdbId":20,"status":4}},
                    {"id":2,"status":2,"type":"tv","media":{"tmdbId":20,"status":4}},
                    {"id":5,"status":3,"type":"movie","media":{"tmdbId":10,"status":1}},
                    {"id":4,"status":1,"type":"movie","media":{"tmdbId":404,"status":2}}]}
                    """,
                )
            request.method == "DELETE" -> MockResponse.Builder().code(204).build()
            else -> json("""{"message":"Unable to retrieve it."}""", 500)
        }

    private companion object {
        const val EMPTY_PAGE = """{"page":1,"totalPages":1,"results":[]}"""

        /** Movies 1 and 2 are available, 3 is requested, and 4 to 7 aren't shown. */
        const val FILMOGRAPHY =
            """
            {"id":12,"crew":[{"id":99,"mediaType":"movie","title":"Directed","job":"Director"}],
            "cast":[
            {"id":1,"mediaType":"movie","title":"Small","releaseDate":"2001-01-01","voteCount":5,
            "character":"A","mediaInfo":{"status":5,
            "jellyfinMediaId":"00000000000000000000000000000001"}},
            {"id":2,"mediaType":"movie","title":"Large","releaseDate":"2002-01-01","voteCount":900,
            "character":"B","mediaInfo":{"status":5,
            "jellyfinMediaId":"00000000000000000000000000000002"}},
            {"id":3,"mediaType":"movie","title":"Missing","releaseDate":"2003-01-01",
            "voteCount":50,"character":"C","mediaInfo":{"status":2}},
            {"id":3,"mediaType":"movie","title":"Missing","releaseDate":"2003-01-01",
            "voteCount":50,"character":"D"},
            {"id":4,"mediaType":"movie","title":"Future","releaseDate":"2999-01-01","character":"E"},
            {"id":5,"mediaType":"movie","title":"No date","releaseDate":"","character":"F"},
            {"id":6,"mediaType":"movie","title":"Documentary","releaseDate":"2004-01-01",
            "character":"Self - Actor"},
            {"id":7,"mediaType":"tv","name":"Talk show","firstAirDate":"2004-01-01",
            "character":"Self"},
            {"id":1,"mediaType":"tv","name":"Show","firstAirDate":"2005-01-01",
            "character":"Selfridge"}]}
            """

        /** Season 1 is available, 2 is requested, 3 was declined and 4 is unknown. */
        const val SHOW =
            """
            {"id":20,"name":"Pioneer One","firstAirDate":"2010-06-16","overview":"A capsule",
            "seasons":[
            {"seasonNumber":0,"name":"Specials","episodeCount":2},
            {"seasonNumber":1,"name":"Season 1","episodeCount":6},
            {"seasonNumber":2,"name":"Season 2","episodeCount":6},
            {"seasonNumber":3,"name":"Season 3","episodeCount":6},
            {"seasonNumber":4,"name":"Season 4","episodeCount":6},
            {"seasonNumber":5,"name":"Season 5","episodeCount":0}],
            "mediaInfo":{"tmdbId":20,"status":4,
            "jellyfinMediaId":"0123456789abcdef0123456789abcdef",
            "seasons":[{"seasonNumber":1,"status":5},{"seasonNumber":4,"status":1}],
            "requests":[
            {"id":3,"status":1,"requestedBy":{"id":7},"seasons":[{"seasonNumber":2,"status":1}]},
            {"id":4,"status":3,"requestedBy":{"id":7},"seasons":[{"seasonNumber":3,"status":3}]},
            {"id":6,"status":1,"requestedBy":{"id":8},"seasons":[{"seasonNumber":2,"status":1}]},
            {"id":8,"status":1,"is4k":true,"requestedBy":{"id":7},
            "seasons":[{"seasonNumber":4,"status":1}]}]}}
            """
    }
}
