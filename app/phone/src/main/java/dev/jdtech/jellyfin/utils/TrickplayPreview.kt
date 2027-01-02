package dev.jdtech.jellyfin.utils

import android.widget.ImageView
import coil3.load
import coil3.request.crossfade
import coil3.request.transformations
import coil3.transform.RoundedCornersTransformation
import dev.jdtech.jellyfin.player.core.domain.models.Trickplay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shows the preview image of a position, without holding up the finger that moves it. */
class TrickplayPreview(private val view: ImageView, private val scope: CoroutineScope) {
    // One after another, so that images that were passed by in the meantime are never decoded
    private val dispatcher = Dispatchers.Default.limitedParallelism(1)
    private val roundedCorners = RoundedCornersTransformation(10f)
    private var shown: Pair<Trickplay, Int>? = null
    private var loading: Job? = null

    fun show(trickplay: Trickplay, position: Long) {
        val index = trickplay.indexAt(position)
        if (shown == trickplay to index) return
        shown = trickplay to index
        loading?.cancel()
        loading = scope.launch {
            val image = withContext(dispatcher) { trickplay.getImage(index) }
            view.load(image) {
                coroutineContext(Dispatchers.Main.immediate)
                crossfade(false)
                transformations(roundedCorners)
            }
        }
    }
}
