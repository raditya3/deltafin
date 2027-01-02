package dev.jdtech.jellyfin.utils

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.media3.common.Player
import androidx.media3.ui.TimeBar
import dev.jdtech.jellyfin.player.core.domain.models.Trickplay
import kotlinx.coroutines.CoroutineScope
import timber.log.Timber

class PreviewScrubListener(
    private val scrubbingPreview: ImageView,
    private val timeBarView: View,
    private val player: Player,
    scope: CoroutineScope,
) : TimeBar.OnScrubListener {
    var currentTrickplay: Trickplay? = null
    private val preview = TrickplayPreview(scrubbingPreview, scope)

    override fun onScrubStart(timeBar: TimeBar, position: Long) {
        Timber.d("Scrubbing started at $position")

        if (currentTrickplay == null) {
            return
        }

        scrubbingPreview.visibility = View.VISIBLE
        onScrubMove(timeBar, position)
    }

    override fun onScrubMove(timeBar: TimeBar, position: Long) {
        Timber.d("Scrubbing to $position")

        try {
            val trickplay = currentTrickplay ?: return

            val parent = scrubbingPreview.parent as ViewGroup

            val offset = position.toFloat() / player.duration
            val minX = scrubbingPreview.left
            val maxX = parent.width - parent.paddingRight

            val startX =
                timeBarView.left + (timeBarView.right - timeBarView.left) * offset -
                    scrubbingPreview.width / 2
            val endX = startX + scrubbingPreview.width

            val layoutX =
                when {
                    startX >= minX && endX <= maxX -> startX
                    startX < minX -> minX
                    else -> maxX - scrubbingPreview.width
                }.toFloat()

            scrubbingPreview.x = layoutX

            preview.show(trickplay, position)
        } catch (e: Exception) {
            scrubbingPreview.visibility = View.GONE
            Timber.e(e)
        }
    }

    override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) {
        Timber.d("Scrubbing stopped at $position")

        scrubbingPreview.visibility = View.GONE
    }
}
