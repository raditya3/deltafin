package dev.jdtech.jellyfin.seerr.presentation

import dev.jdtech.jellyfin.models.ExceptionUiText
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.R
import dev.jdtech.jellyfin.seerr.data.SeerrHttpException
import java.io.IOException
import timber.log.Timber

/** Runs [block], and gives [onError] a text for the user when Seerr can't do it. */
internal suspend fun <T> tryWithSeerr(onError: (UiText) -> Unit, block: suspend () -> T): T? =
    try {
        block()
    } catch (e: ExceptionUiText) {
        onError(e.uiText)
        null
    } catch (e: SeerrHttpException) {
        Timber.w("Seerr has refused a request: %s", e.message)
        // For example that the user has made too many requests
        onError(UiText.DynamicString(e.message.orEmpty()))
        null
    } catch (e: IOException) {
        Timber.w("Seerr can't be reached: %s", e.message)
        onError(UiText.StringResource(R.string.seerr_error_unreachable))
        null
    }
