package dev.jdtech.jellyfin.images

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.size.Scale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class JellyfinImageSizeTest {
    private val image =
        "https://example.org/jellyfin/items/11111111-1111-1111-1111-111111111111/Images/Primary?tag=x"

    @Test
    fun `asks for a poster that covers its place`() {
        assertEquals(
            "$image&fillWidth=480&fillHeight=720&quality=80&format=Webp",
            sizedImageUrl(image, 420, 636, fill = true),
        )
    }

    @Test
    fun `asks for a logo that fits into its place`() {
        assertEquals(
            "$image&maxWidth=1440&maxHeight=480&quality=80&format=Webp",
            sizedImageUrl(image, 1300, 400, fill = false),
        )
    }

    @Test
    fun `uses the same address for similar sizes`() {
        val urls = listOf(360, 400, 480, 530).map { sizedImageUrl(image, it, null, fill = true) }

        assertEquals(
            setOf("$image&fillWidth=480&quality=80&format=Webp"),
            urls.toSet(),
        )
    }

    @Test
    fun `never asks for more than the largest step`() {
        assertEquals(
            "$image&fillWidth=3840&quality=80&format=Webp",
            sizedImageUrl(image, 9000, null, fill = true),
        )
    }

    @Test
    fun `does not change other images`() {
        for (url in
            listOf(
                "/data/user/0/app/files/images/11111111-1111-1111-1111-111111111111/primary",
                "https://image.tmdb.org/t/p/w342/poster.jpg",
                "https://example.org/users/11111111-1111-1111-1111-111111111111/Images/Primary",
            )) {
            assertEquals(url, sizedImageUrl(url, 420, 636, fill = true))
        }
        assertEquals(image, sizedImageUrl(image, null, null, fill = true))
    }

    @Test
    fun `limits downloaded images`() {
        assertEquals(
            "$image&maxWidth=1920&maxHeight=1080&quality=80&format=Webp",
            downloadedImageUrl(image),
        )
    }

    @Test
    fun `loads images in the size of the request`() {
        assertEquals(
            "$image&fillWidth=480&fillHeight=720&quality=80&format=Webp",
            loadedAddress(Uri.parse(image), Scale.FILL),
        )
        assertEquals(
            "$image&maxWidth=480&maxHeight=720&quality=80&format=Webp",
            loadedAddress(image, Scale.FIT),
        )
        val localImage = Uri.parse("/data/user/0/app/files/images/1/primary")
        assertEquals(localImage.toString(), loadedAddress(localImage, Scale.FILL))
    }

    /** The address that Coil would load after the interceptor. */
    private fun loadedAddress(data: Any, scale: Scale): String = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var address = ""
        val end = Interceptor { chain ->
            address = chain.request.data.toString()
            ErrorResult(
                null,
                chain.request,
                IllegalStateException("Nothing is loaded in this test"),
            )
        }
        val loader =
            ImageLoader.Builder(context)
                .components {
                    add(JellyfinImageSizeInterceptor())
                    add(end)
                }
                .build()
        loader.execute(ImageRequest.Builder(context).data(data).size(420, 636).scale(scale).build())
        loader.shutdown()
        address
    }
}
