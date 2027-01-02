package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.models.DownloadQuality
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.TranscodingProfile
import timber.log.Timber

/**
 * A video as the server converts it.
 *
 * @property version Identifies the original.
 * @property address Where the conversion is described, without the login.
 * @property audioIndex The language that is kept, the server only converts one.
 * @property isLarge The original is larger than Full HD, which takes the server much longer.
 */
internal data class ServerConversion(
    val version: String,
    val address: HttpUrl,
    val audioIndex: Int?,
    val runtimeMicros: Long,
    val isLarge: Boolean,
) {
    /** The same conversion is continued as long as [sessionId] is the same. */
    fun withSession(sessionId: String, audioIndex: Int?): ServerConversion {
        val changes = buildMap {
            put("PlaySessionId", sessionId)
            if (audioIndex != null) put("AudioStreamIndex", "$audioIndex")
        }
        return copy(address = address.withParameters(changes), audioIndex = audioIndex)
    }
}

/** @property first The address of the first piece, the others only differ in their number. */
internal data class PieceAddresses(val first: HttpUrl, val pieceMicros: Long) {
    /** @param startMicros Where the piece has to start if the server isn't there yet. */
    fun get(index: Int, startMicros: Long): HttpUrl {
        val name = first.pathSegments.last()
        return first
            .newBuilder()
            .setPathSegment(first.pathSize - 1, "$index.${name.substringAfter('.')}")
            .build()
            .withParameters(mapOf("runtimeTicks" to "${startMicros * 10}"))
    }
}

internal sealed interface PieceAddressesResult {
    data class Found(val addresses: PieceAddresses) : PieceAddressesResult

    data class Unavailable(val result: TransferResult) : PieceAddressesResult
}

/** Asks a server to convert videos. It needs the login, which is only sent in the header. */
internal class ConversionClient(private val session: DownloadSession, client: OkHttpClient) {
    private val baseUrl = session.baseUrl.toHttpUrl()

    val client: OkHttpClient =
        client
            .newBuilder()
            // A slow server can need a while for a piece
            .readTimeout(3, TimeUnit.MINUTES)
            .addInterceptor { chain ->
                val request = chain.request()
                // The address comes from the server and could lead somewhere else
                chain.proceed(
                    if (request.url.isSameServer(baseUrl)) request.withLogin() else request,
                )
            }
            .build()

    private fun Request.withLogin(): Request {
        val api = session.api.api
        val header =
            AuthorizationHeaderBuilder.buildHeader(
                clientName = api.clientInfo.name,
                clientVersion = api.clientInfo.version,
                deviceId = api.deviceInfo.id,
                deviceName = api.deviceInfo.name,
                accessToken = api.accessToken,
            )
        return newBuilder().header("Authorization", header).build()
    }

    /**
     * Doesn't start the conversion yet, that happens with the first piece.
     *
     * @return Null if the server can't or may not convert the video.
     */
    suspend fun request(
        itemId: UUID,
        sourceId: String,
        quality: DownloadQuality,
        language: String?,
    ): ServerConversion? {
        val response by
            session.api.mediaInfoApi.getPostedPlaybackInfo(
                itemId,
                PlaybackInfoDto(
                    userId = session.api.userId,
                    mediaSourceId = sourceId,
                    maxStreamingBitrate = quality.bitrate,
                    maxAudioChannels = 2,
                    // None, otherwise the server draws the default ones into the picture
                    subtitleStreamIndex = -1,
                    deviceProfile = createProfile(quality),
                    enableDirectPlay = false,
                    enableDirectStream = false,
                    enableTranscoding = true,
                    allowVideoStreamCopy = false,
                    allowAudioStreamCopy = false,
                ),
            )
        val source = response.mediaSources.find { it.id == sourceId } ?: return null
        val path = source.transcodingUrl ?: return null
        val runtimeTicks = source.runTimeTicks?.takeIf { it > 0 } ?: return null
        val address = absoluteUrl(path, session.baseUrl).toHttpUrl()
        return ServerConversion(
            version = "${source.size}-${source.eTag}".filterNot { it.isWhitespace() },
            address =
                address.withParameters(
                    mapOf(
                        // The server would use much more, which is missing for the picture
                        "AudioBitrate" to "$AUDIO_BITRATE",
                        "VideoBitrate" to "${quality.bitrate - AUDIO_BITRATE}",
                    ),
                ),
            audioIndex = source.findAudioIndex(language),
            runtimeMicros = runtimeTicks / 10,
            isLarge =
                source.mediaStreams
                    .orEmpty()
                    .firstOrNull { it.type == MediaStreamType.VIDEO }
                    .let { isLargeVideo(it?.width, it?.height) },
        )
    }

    /** H.264 and AAC in MPEG-TS can be played by every device. */
    private fun createProfile(quality: DownloadQuality) =
        DeviceProfile(
            name = "Smaller download",
            maxStreamingBitrate = quality.bitrate,
            codecProfiles = emptyList(),
            containerProfiles = emptyList(),
            directPlayProfiles = emptyList(),
            subtitleProfiles = emptyList(),
            transcodingProfiles =
                listOf(
                    TranscodingProfile(
                        container = "ts",
                        type = DlnaProfileType.VIDEO,
                        videoCodec = "h264",
                        audioCodec = "aac",
                        protocol = MediaStreamProtocol.HLS,
                        maxAudioChannels = "2",
                        minSegments = 1,
                        segmentLength = PIECE_SECONDS,
                        conditions = emptyList(),
                    ),
                ),
        )

    private fun MediaSourceInfo.findAudioIndex(language: String?): Int? {
        val streams = mediaStreams.orEmpty().filter { it.type == MediaStreamType.AUDIO }
        val default = streams.find { it.index == defaultAudioStreamIndex } ?: streams.firstOrNull()
        if (language == null) return default?.index
        val matches = streams.filter { it.language?.let(::languageCode) == languageCode(language) }
        return (default?.takeIf { it in matches } ?: matches.firstOrNull() ?: default)?.index
    }

    /**
     * The list of all pieces is large, so only its beginning is loaded. Their number follows from
     * the length of the video.
     */
    suspend fun findPieces(conversion: ServerConversion): PieceAddressesResult {
        val overview =
            when (val result = readAddress(conversion.address)) {
                is Found -> result
                is Missing -> return PieceAddressesResult.Unavailable(result.result)
            }
        val first =
            when (val result = readAddress(overview.address)) {
                is Found -> result
                is Missing -> return PieceAddressesResult.Unavailable(result.result)
            }
        val pieceMicros = first.seconds?.let { (it * 1_000_000).toLong() } ?: 0
        if (pieceMicros <= 0) return PieceAddressesResult.Unavailable(UNUSABLE)
        return PieceAddressesResult.Found(PieceAddresses(first.address, pieceMicros))
    }

    private sealed interface AddressResult

    private data class Found(val address: HttpUrl, val seconds: Double?) : AddressResult

    private data class Missing(val result: TransferResult) : AddressResult

    private suspend fun readAddress(playlist: HttpUrl): AddressResult =
        try {
            client.newCall(Request.Builder().url(playlist).build()).executeCancellable { response ->
                when (response.code) {
                    200 -> response.readAddress() ?: Missing(UNUSABLE)
                    in 400..499 -> Missing(TransferResult.Rejected(response.code))
                    else -> Missing(TransferResult.ServerError(response.code))
                }
            }
        } catch (e: IOException) {
            // A cancelled call fails with an IOException as well
            currentCoroutineContext().ensureActive()
            Missing(TransferResult.ConnectionLost(e))
        }

    /** Reads a playlist up to its first address, and closes the connection then. */
    private fun Response.readAddress(): Found? {
        val source = body.source()
        var seconds: Double? = null
        repeat(MAX_LINES) {
            val line = source.readUtf8Line()?.trim() ?: return null
            if (line.startsWith("#EXTINF:")) {
                seconds = line.substringAfter(':').substringBefore(',').toDoubleOrNull()
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                return request.url.resolve(line)?.let { Found(it.withParameters(), seconds) }
            }
        }
        return null
    }

    /** Removes the converted video from the server. It does that later by itself otherwise. */
    suspend fun end(sessionId: String) {
        val url =
            baseUrl
                .newBuilder()
                .addPathSegments("Videos/ActiveEncodings")
                .addQueryParameter("deviceId", session.api.api.deviceInfo.id)
                .addQueryParameter("playSessionId", sessionId)
                .build()
        try {
            client
                .newBuilder()
                .callTimeout(10, TimeUnit.SECONDS)
                .build()
                .newCall(Request.Builder().url(url).delete().build())
                .executeCancellable {}
        } catch (e: IOException) {
            Timber.w(e)
        }
    }

    private companion object {
        const val PIECE_SECONDS = 6
        const val AUDIO_BITRATE = 128_000
        const val MAX_LINES = 50
        val UNUSABLE = TransferResult.ServerError(200)
    }
}

/**
 * Replaces parameters, whose names can be written in upper or lower case, and adds missing ones.
 * Jellyfin puts the login into these addresses, which is always removed.
 */
internal fun HttpUrl.withParameters(changes: Map<String, String> = emptyMap()): HttpUrl {
    val builder = newBuilder()
    for (name in queryParameterNames) {
        val isLogin = LOGIN_PARAMETERS.any { it.equals(name, ignoreCase = true) }
        if (isLogin || changes.keys.any { it.equals(name, ignoreCase = true) }) {
            builder.removeAllQueryParameters(name)
        }
    }
    for ((name, value) in changes) builder.addQueryParameter(name, value)
    return builder.build()
}

private val LOGIN_PARAMETERS = listOf("ApiKey", "api_key")

private fun HttpUrl.isSameServer(other: HttpUrl) =
    scheme == other.scheme && host == other.host && port == other.port

/** Some languages have two codes with three letters, and files contain both of them. */
internal fun languageCode(language: String): String =
    language.lowercase().let { LANGUAGE_CODES[it] ?: it }

private val LANGUAGE_CODES =
    mapOf(
        "alb" to "sqi",
        "arm" to "hye",
        "baq" to "eus",
        "bur" to "mya",
        "chi" to "zho",
        "cze" to "ces",
        "dut" to "nld",
        "fre" to "fra",
        "geo" to "kat",
        "ger" to "deu",
        "gre" to "ell",
        "ice" to "isl",
        "mac" to "mkd",
        "mao" to "mri",
        "may" to "msa",
        "per" to "fas",
        "rum" to "ron",
        "slo" to "slk",
        "tib" to "bod",
        "wel" to "cym",
    )
