package dev.jdtech.jellyfin.images

import android.net.Uri
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.size.Dimension
import coil3.size.Scale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Loads images from Jellyfin in about the size they are shown, instead of the stored one. */
class JellyfinImageSizeInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val url =
            when (val data = request.data) {
                is Uri,
                is String -> data.toString()
                else -> return chain.proceed()
            }
        val width = (chain.size.width as? Dimension.Pixels)?.px
        val height = (chain.size.height as? Dimension.Pixels)?.px
        val sizedUrl = sizedImageUrl(url, width, height, fill = request.scale == Scale.FILL)
        if (sizedUrl == url) return chain.proceed()
        return chain.withRequest(request.newBuilder().data(sizedUrl).build()).proceed()
    }
}

/**
 * Adds the size to the address of a Jellyfin image. Other addresses, such as images on the device
 * or of TMDB, aren't changed. The server never makes an image larger than the stored one.
 *
 * @param fill If the image covers the whole size and the rest is cut off, or if it fits into it.
 */
internal fun sizedImageUrl(url: String, width: Int?, height: Int?, fill: Boolean): String {
    if (width == null && height == null) return url
    val imageUrl =
        url.toHttpUrlOrNull()?.takeIf { IMAGE_PATH.containsMatchIn(it.encodedPath) } ?: return url
    val prefix = if (fill) "fill" else "max"
    val builder = imageUrl.newBuilder()
    width?.let { builder.addQueryParameter("${prefix}Width", sizeStep(it).toString()) }
    height?.let { builder.addQueryParameter("${prefix}Height", sizeStep(it).toString()) }
    return builder
        .addQueryParameter("quality", QUALITY.toString())
        .addQueryParameter("format", "Webp")
        .build()
        .toString()
}

/**
 * A downloaded image is used for posters as well as for the top of a screen, without a server that
 * could send another size. The limits are enough for both: a poster gets 720 x 1080 pixels.
 */
internal fun downloadedImageUrl(url: String): String = sizedImageUrl(url, 1920, 1080, fill = false)

/**
 * With a few steps, the app and the server can use a stored image again for a similar size. An
 * image may be up to 10% smaller than it is shown, which can't be seen and avoids the next larger
 * step.
 */
private fun sizeStep(size: Int): Int =
    SIZE_STEPS.firstOrNull { it >= size * 0.9 } ?: SIZE_STEPS.last()

private val SIZE_STEPS = listOf(160, 320, 480, 720, 1080, 1440, 1920, 2560, 3840)

/** From 90 on, the server can ignore the size and send the stored image. */
private const val QUALITY = 80

private val IMAGE_PATH = Regex("/items/[0-9a-f-]{32,36}/images/", RegexOption.IGNORE_CASE)
