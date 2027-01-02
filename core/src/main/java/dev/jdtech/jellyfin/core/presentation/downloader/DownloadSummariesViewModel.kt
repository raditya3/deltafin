package dev.jdtech.jellyfin.core.presentation.downloader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.download.DownloadSummaries
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

/** The state and size of everything in the list of downloads, as long as it is visible. */
@HiltViewModel
class DownloadSummariesViewModel @Inject constructor(summaries: DownloadSummaries) : ViewModel() {
    val state =
        summaries.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(), emptyMap())
}
