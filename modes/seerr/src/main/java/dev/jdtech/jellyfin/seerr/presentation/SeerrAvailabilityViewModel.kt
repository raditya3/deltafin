package dev.jdtech.jellyfin.seerr.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.seerr.domain.SeerrRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

/** Decides if the navigation shows Seerr. */
@HiltViewModel
class SeerrAvailabilityViewModel @Inject constructor(repository: SeerrRepository) : ViewModel() {
    val isConnected =
        repository.isConnected.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
}
