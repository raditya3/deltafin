package dev.jdtech.jellyfin.player.local.domain

import android.graphics.Bitmap
import android.graphics.Color
import dev.jdtech.jellyfin.player.core.domain.models.Trickplay
import dev.jdtech.jellyfin.player.core.domain.models.TrickplayInfo
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** The preview images while seeking, which are cut out of larger images. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TrickplayTest {
    // 2 x 2 images in a sheet, one every 10 seconds
    private val info =
        TrickplayInfo(
            width = 32,
            height = 18,
            tileWidth = 2,
            tileHeight = 2,
            thumbnailCount = 6,
            interval = 10_000,
            bandwidth = 1,
        )
    private val first = sheet(Color.RED, Color.GREEN, Color.BLUE, Color.WHITE)
    private val second = sheet(Color.YELLOW, Color.CYAN, Color.BLACK, Color.BLACK)

    @Test
    fun `every position has its image`() {
        val trickplay = Trickplay.create(info, listOf(first, second))!!

        val colors = (0..5).map { trickplay.colorAt(it * 10_000L + 5_000) }

        assertEquals(
            listOf(
                Color.RED,
                Color.GREEN,
                Color.BLUE,
                Color.WHITE,
                Color.YELLOW,
                Color.CYAN,
            ),
            colors,
        )
        assertEquals("Back in the first sheet", Color.GREEN, trickplay.colorAt(10_000))
    }

    @Test
    fun `an image has the size of one preview`() {
        val image = Trickplay.create(info, listOf(first, second))!!.getImage(3)!!

        assertEquals(32 to 18, image.width to image.height)
    }

    @Test
    fun `the end of the video shows the last image`() {
        val trickplay = Trickplay.create(info, listOf(first, second))!!

        assertEquals(Color.CYAN, trickplay.colorAt(60_000))
        assertEquals(Color.CYAN, trickplay.colorAt(600_000))
    }

    @Test
    fun `a missing or unreadable sheet doesn't move the other images`() {
        val missing = Trickplay.create(info, listOf(null, second))!!
        assertNull(missing.getImage(0))
        assertEquals(Color.YELLOW, missing.colorAt(40_000))

        val unreadable = Trickplay.create(info, listOf(first, byteArrayOf(1, 2, 3)))!!
        assertNull(unreadable.getImage(4))
        assertEquals(Color.RED, unreadable.colorAt(0))
    }

    @Test
    fun `a sheet that is smaller than announced has no image there`() {
        val trickplay = Trickplay.create(info.copy(tileHeight = 3), listOf(first))!!

        assertNotNull(trickplay.getImage(3))
        assertNull(trickplay.getImage(4))
    }

    @Test
    fun `nothing to show without images or with sizes that make no sense`() {
        assertNull(Trickplay.create(info, emptyList()))
        assertNull(Trickplay.create(info, listOf(null, null)))
        assertNull(Trickplay.create(info.copy(interval = 0), listOf(first)))
        assertNull(Trickplay.create(info.copy(thumbnailCount = 0), listOf(first)))
    }

    private fun Trickplay.colorAt(position: Long): Int =
        getImage(indexAt(position))!!.getPixel(16, 9)

    private fun sheet(vararg colors: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888)
        for (x in 0..<64) for (y in 0..<36) bitmap.setPixel(x, y, colors[y / 18 * 2 + x / 32])
        return ByteArrayOutputStream()
            .also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            .toByteArray()
    }
}
