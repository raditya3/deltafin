package dev.jdtech.jellyfin.player.core.domain.models

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * The preview images of a video. The server puts many of them into one large image, a sheet.
 *
 * The sheets are kept as the files they are, and only the last used one is decoded. A movie has
 * hundreds of previews, which would need more memory than a cheap phone gives to an app.
 *
 * @param sheets The image files in their order, null for the ones that couldn't be loaded.
 */
class Trickplay
private constructor(private val info: TrickplayInfo, private val sheets: List<ByteArray?>) {
    private val imagesPerSheet = info.tileWidth * info.tileHeight

    private var decodedIndex = -1
    private var decodedSheet: Bitmap? = null

    /** The number of the image for a position in milliseconds. */
    fun indexAt(position: Long): Int =
        (position / info.interval).coerceIn(0, info.thumbnailCount - 1L).toInt()

    /** Null if there is no such image. Can take a while, so never call it on the main thread. */
    @Synchronized
    fun getImage(index: Int): Bitmap? {
        val sheet = getSheet(index / imagesPerSheet) ?: return null
        val x = index % imagesPerSheet % info.tileWidth * info.width
        val y = index % imagesPerSheet / info.tileWidth * info.height
        if (x + info.width > sheet.width || y + info.height > sheet.height) return null
        // With transparency, which is needed to round the corners
        return Bitmap.createBitmap(sheet, x, y, info.width, info.height)
            .copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun getSheet(index: Int): Bitmap? {
        if (index != decodedIndex) {
            // Two decoded sheets never have to fit into the memory at the same time
            decodedSheet = null
            decodedSheet =
                sheets.getOrNull(index)?.let {
                    // Half the memory, and the previews have no transparency
                    val options =
                        BitmapFactory.Options().apply {
                            inPreferredConfig = Bitmap.Config.RGB_565
                        }
                    BitmapFactory.decodeByteArray(it, 0, it.size, options)
                }
            decodedIndex = index
        }
        return decodedSheet
    }

    companion object {
        /** Null if the server has sent nothing that can be shown. */
        fun create(info: TrickplayInfo, sheets: List<ByteArray?>): Trickplay? {
            val sizes =
                listOf(
                    info.width,
                    info.height,
                    info.tileWidth,
                    info.tileHeight,
                    info.thumbnailCount,
                    info.interval,
                )
            if (sizes.any { it <= 0 } || sheets.all { it == null }) return null
            return Trickplay(info, sheets)
        }
    }
}
