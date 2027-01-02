package dev.jdtech.jellyfin.testing

import java.io.Closeable
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.serialization.json.Json
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer
import org.jellyfin.sdk.model.api.AuthenticationResult
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemDtoQueryResult
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaSegmentDtoQueryResult
import org.jellyfin.sdk.model.api.PlaybackInfoResponse
import org.jellyfin.sdk.model.api.PublicSystemInfo
import org.jellyfin.sdk.model.api.UserItemDataDto

/** Imitates the parts of a Jellyfin server that the app uses. */
class TestServer : Closeable {
    private val server = MockWebServer()
    private val json = Json { encodeDefaults = false }

    val items = ConcurrentHashMap<UUID, BaseItemDto>()

    /** The answer to every request for a list of items. */
    @Volatile var itemList: List<BaseItemDto>? = null
    val segments = ConcurrentHashMap<UUID, List<MediaSegmentDto>>()
    @Volatile var video = ByteArray(0)
    @Volatile var version = "12.0.0"
    val conversion = TestConversion()

    /** Replaces the answer to every request with a path that contains the key. */
    val overrides = ConcurrentHashMap<String, () -> MockResponse>()

    /** The next requests for a video lose their connection halfway. */
    @Volatile var connectionsToDrop = 0

    val requests = CopyOnWriteArrayList<RecordedRequest>()

    val address: String
        get() = server.url("/").toString().trimEnd('/')

    init {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    return respond(request)
                }
            }
        server.start()
    }

    fun requestsTo(path: String) = requests.filter { it.url.encodedPath.contains(path, true) }

    fun failWith(path: String, code: Int) {
        overrides[path] = { MockResponse.Builder().code(code).build() }
    }

    override fun close() = server.close()

    private fun respond(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        overrides.entries
            .firstOrNull { path.contains(it.key, ignoreCase = true) }
            ?.let {
                return it.value()
            }
        conversion.respond(request)?.let {
            return it
        }
        val id = UUID_REGEX.find(path)?.value?.let(::parseUuid)
        val lowercasePath = path.lowercase()
        return when {
            lowercasePath == "/system/info/public" -> json(systemInfo())
            lowercasePath.endsWith("/authenticatebyname") -> logIn(request)
            lowercasePath.endsWith("/stream") -> video(request)
            lowercasePath.endsWith(".srt") -> bytes(SUBTITLE)
            "/images/" in lowercasePath || "/trickplay/" in lowercasePath -> bytes(IMAGE)
            lowercasePath.startsWith("/mediasegments/") -> {
                val found = segments[id].orEmpty()
                json(MediaSegmentDtoQueryResult(found, found.size, 0))
            }
            lowercasePath == "/items" -> itemList?.let { items(*it.toTypedArray()) } ?: notFound()
            lowercasePath == "/users/me" -> json(createUserDto())
            lowercasePath.endsWith("/playbackinfo") -> {
                val body = request.body?.utf8().orEmpty()
                var sources = items[id]?.mediaSources ?: return notFound()
                if ("\"EnableTranscoding\":true" in body) {
                    var url = "/videos/$id/master.m3u8?PlaySessionId=new&ApiKey=$TOKEN"
                    // Like the real server, which draws them into the picture unless told not to
                    if ("\"SubtitleStreamIndex\":-1" !in body) url += BURNED_IN_SUBTITLE
                    sources = sources.map {
                        it.copy(transcodingUrl = url.takeIf { conversion.isAllowed })
                    }
                }
                json(PlaybackInfoResponse(mediaSources = sources, playSessionId = "session"))
            }
            USER_DATA_PATHS.any { it in lowercasePath } ->
                json(
                    UserItemDataDto(
                        playbackPositionTicks = 0,
                        playCount = 0,
                        isFavorite = false,
                        played = false,
                        key = "",
                        itemId = id!!,
                    ),
                )
            request.method != "GET" -> MockResponse.Builder().code(204).build()
            else -> items[id]?.let { json(it) } ?: notFound()
        }
    }

    fun systemInfo() =
        PublicSystemInfo(
            localAddress = address,
            serverName = "Test server",
            version = version,
            productName = "Jellyfin Server",
            operatingSystem = "",
            id = ID,
            startupWizardCompleted = true,
        )

    private fun logIn(request: RecordedRequest): MockResponse {
        val body = request.body?.utf8().orEmpty()
        if ("\"$PASSWORD\"" !in body) return MockResponse.Builder().code(401).build()
        return json(
            AuthenticationResult(
                user = createUserDto(),
                accessToken = TOKEN,
                serverId = ID,
            ),
        )
    }

    inline fun <reified T> json(value: T): MockResponse =
        createJsonResponse(Json.encodeToString(value))

    fun items(vararg items: BaseItemDto) =
        json(BaseItemDtoQueryResult(items.toList(), items.size, 0))

    fun createJsonResponse(body: String): MockResponse =
        MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()

    private fun bytes(content: ByteArray): MockResponse =
        MockResponse.Builder().body(Buffer().write(content)).build()

    private fun notFound(): MockResponse = MockResponse.Builder().code(404).build()

    /** Supports ranges like the real server, which uses the same date for the same file. */
    private fun video(request: RecordedRequest): MockResponse {
        val range = RANGE_REGEX.find(request.headers["Range"].orEmpty())
        val start = range?.groupValues?.get(1)?.toInt() ?: 0
        val end = range?.groupValues?.get(2)?.toIntOrNull()?.plus(1) ?: video.size
        val part = video.copyOfRange(start, minOf(end, video.size))
        val builder =
            MockResponse.Builder()
                .code(if (range != null) 206 else 200)
                .addHeader("Last-Modified", LAST_MODIFIED)
                .addHeader("Accept-Ranges", "bytes")
                .body(Buffer().write(part))
        if (range != null) {
            builder.addHeader(
                "Content-Range",
                "bytes $start-${start + part.size - 1}/${video.size}",
            )
        }
        if (connectionsToDrop > 0) {
            connectionsToDrop--
            builder.onResponseBody(SocketEffect.CloseSocket())
        }
        return builder.build()
    }

    companion object {
        const val ID = "abcdefabcdefabcdefabcdefabcdefab"
        const val TOKEN = "test-token"
        const val PASSWORD = "correct"
        private const val BURNED_IN_SUBTITLE = "&SubtitleStreamIndex=2&SubtitleMethod=Encode"
        private const val LAST_MODIFIED = "Thu, 24 Dec 2026 10:00:00 GMT"
        val SUBTITLE = "1\n00:00:01,000 --> 00:00:02,000\nHello\n".toByteArray()
        val IMAGE = byteArrayOf(1, 2, 3)

        private val USER_DATA_PATHS = listOf("/userdata", "favoriteitems", "playeditems")
        private val UUID_REGEX = Regex("[0-9a-f]{8}-?([0-9a-f]{4}-?){3}[0-9a-f]{12}")
        private val RANGE_REGEX = Regex("bytes=(\\d+)-(\\d*)")

        private fun parseUuid(text: String): UUID {
            val hex = text.replace("-", "")
            return UUID(
                hex.take(16).toULong(16).toLong(),
                hex.drop(16).toULong(16).toLong(),
            )
        }
    }
}
