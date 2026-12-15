package com.auvra.app.ui.screens.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.auvra.app.data.model.AppRelease
import com.auvra.app.utils.AppUpdateChecker
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AppUpdateViewModel @Inject constructor(
    private val appUpdateChecker: AppUpdateChecker
) : ViewModel() {

    private val _availableUpdate = MutableStateFlow<AppRelease?>(null)
    val availableUpdate: StateFlow<AppRelease?> = _availableUpdate.asStateFlow()

    val installedVersion: String = appUpdateChecker.getInstalledVersionName()

    init {
        // Automatically check for update once when opening the app
        checkForUpdate(force = false)
    }

    fun checkForUpdate(force: Boolean = false) {
        viewModelScope.launch {
            _availableUpdate.value = appUpdateChecker.checkForUpdate(force)
        }
    }

    fun dismissUpdate(release: AppRelease) {
        appUpdateChecker.dismissRelease(release.tagName)
        _availableUpdate.value = null
    }

    fun dismissForNow() {
        _availableUpdate.value = null
    }
}

