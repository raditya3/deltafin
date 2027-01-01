package dev.jdtech.jellyfin.testing

import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArraySet
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import okio.Buffer

/** How [TestServer] makes videos smaller, in pieces of 6 seconds. */
class TestConversion {
    /** False when the server or the account can't do it. */
    @Volatile var isAllowed = true

    /** What is really in the file, the last piece is shorter. */
    @Volatile var seconds = 20.0

    /** Something else than the piece that belongs there, by its number. */
    val replacedPieces = mutableMapOf<Int, () -> MockResponse>()

    /** The conversions that were not ended by the app. */
    val sessions = CopyOnWriteArraySet<String>()

    fun piece(index: Int): ByteArray? {
        val start = index * PIECE_SECONDS
        if (start >= seconds) return null
        return createPiece(start, minOf(PIECE_SECONDS, seconds - start))
    }

    internal fun respond(request: RecordedRequest): MockResponse? {
        val path = request.url.encodedPath.lowercase()
        val session =
            request.url.queryParameterNames
                .find { it.equals("PlaySessionId", ignoreCase = true) }
                ?.let(request.url::queryParameter)
        if (path == "/videos/activeencodings") {
            sessions.remove(session)
            return MockResponse.Builder().code(204).build()
        }
        if (!path.endsWith(".m3u8") && !path.endsWith(".ts")) return null
        if (TestServer.TOKEN !in request.headers["Authorization"].orEmpty()) return error(401)

        val query = "${request.url.encodedQuery}&ApiKey=${TestServer.TOKEN}"
        return when {
            path.endsWith("/master.m3u8") ->
                text("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000\nmain.m3u8?$query\n")
            path.endsWith("/main.m3u8") ->
                text(
                    "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.000000, nodesc\n" +
                        "hls1/main/0.ts?$query&runtimeTicks=0&actualSegmentLengthTicks=60000000\n",
                )
            else -> {
                session?.let { sessions += it }
                val index = path.substringAfterLast('/').removeSuffix(".ts").toInt()
                replacedPieces[index]?.let {
                    return it()
                }
                val content = piece(index) ?: return error(404)
                bytes(content)
            }
        }
    }

    private fun error(code: Int) = MockResponse.Builder().code(code).build()

    private fun text(content: String) = MockResponse.Builder().body(content).build()

    companion object {
        const val PIECE_SECONDS = 6.0
        private const val PACKET_SIZE = 188
        private const val FRAMES_PER_SECOND = 25
        /** The server doesn't start at 0. */
        private const val FIRST_TIME = 900_000L

        fun bytes(content: ByteArray): MockResponse =
            MockResponse.Builder().body(Buffer().write(content)).build()

        /** MPEG-TS with the times of the pictures, but without any pictures. */
        fun createPiece(startSeconds: Double, durationSeconds: Double): ByteArray {
            val output = ByteArrayOutputStream()
            repeat((durationSeconds * FRAMES_PER_SECOND).toInt()) { frame ->
                val seconds = startSeconds + frame.toDouble() / FRAMES_PER_SECOND
                output.write(createPacket(FIRST_TIME + (seconds * 90_000).toLong(), frame))
                // Packets that don't start a picture have no time
                output.write(
                    ByteArray(PACKET_SIZE) { if (it == 0) 0x47 else frame.toByte() and 0x3F },
                )
            }
            return output.toByteArray()
        }

        private infix fun Byte.and(mask: Int): Byte = (toInt() and mask).toByte()

        private fun createPacket(time: Long, frame: Int): ByteArray {
            val header =
                listOf(0x47, 0x41, 0x00, 0x10 or (frame and 0xF)) +
                    listOf(0, 0, 1, 0xE0, 0, 0, 0x80, 0x80, 5) +
                    listOf(
                        0x21 or (time shr 29 and 0xE).toInt(),
                        (time shr 22).toInt(),
                        (time shr 14).toInt() or 1,
                        (time shr 7).toInt(),
                        (time shl 1).toInt() or 1,
                    )
            return ByteArray(PACKET_SIZE) { header.getOrElse(it) { frame }.toByte() }
        }
    }
}
