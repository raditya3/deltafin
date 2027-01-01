package dev.jdtech.jellyfin.models

/**
 * How large a download may be. Everything except for [ORIGINAL] is converted by the server, which
 * chooses the size of the picture itself.
 *
 * @property bitrate Of picture and sound together, in bits per second. 0 when it isn't limited.
 */
enum class DownloadQuality(val bitrate: Int) {
    ORIGINAL(0),
    HIGH(4_000_000),
    MEDIUM(2_000_000),
    SMALL(1_000_000);

    /** An upper limit, quiet scenes need less. */
    fun maxBytes(runtimeTicks: Long): Long = bitrate / 8L * (runtimeTicks / TICKS_PER_SECOND)

    companion object {
        const val TICKS_PER_SECOND = 10_000_000L

        fun fromName(name: String?): DownloadQuality = entries.find { it.name == name } ?: ORIGINAL
    }
}
