package com.landropx.app.ui.screens.picker

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.landropx.app.core.storage.FileUriResolver
import com.landropx.app.core.storage.InstalledAppEntry
import com.landropx.app.core.storage.InstalledAppsRepository
import com.landropx.app.core.storage.OutgoingPayloadItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PickerTab {
    APPS,
    FILES,
}

data class PayloadPickerUiState(
    val activeTab: PickerTab = PickerTab.APPS,
    val searchQuery: String = "",
    val isLoadingApps: Boolean = true,
    val installedApps: List<InstalledAppEntry> = emptyList(),
    val selectedPackageNames: Set<String> = emptySet(),
    val pickedFiles: List<OutgoingPayloadItem> = emptyList(),
    val isResolvingUris: Boolean = false,
) {
    val selectedPayloads: List<OutgoingPayloadItem>
        get() {
            val apps = installedApps
                .filter { it.packageName in selectedPackageNames }
                .map { it.toOutgoingPayloadItem() }
            return apps + pickedFiles
        }

    val totalSelectedCount: Int
        get() = selectedPackageNames.size + pickedFiles.size

    val totalSelectedBytes: Long
        get() {
            val appsBytes = installedApps
                .filter { it.packageName in selectedPackageNames }
                .sumOf { it.apkSizeBytes }
            val filesBytes = pickedFiles.sumOf { it.sizeBytes }
            return appsBytes + filesBytes
        }
}

class PayloadPickerViewModel(
    private val appsRepository: InstalledAppsRepository,
    private val fileUriResolver: FileUriResolver,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PayloadPickerUiState())
    val uiState: StateFlow<PayloadPickerUiState> = _uiState.asStateFlow()

    init {
        refreshInstalledApps()
    }

    fun selectTab(tab: PickerTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleAppSelection(packageName: String) {
        _uiState.update { state ->
            val updated = state.selectedPackageNames.toMutableSet()
            if (!updated.add(packageName)) {
                updated.remove(packageName)
            }
            state.copy(selectedPackageNames = updated)
        }
    }

    fun addPickedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _uiState.update { it.copy(isResolvingUris = true) }
        viewModelScope.launch {
            val resolved = fileUriResolver.resolveOutgoingUris(uris)
            _uiState.update { state ->
                val existingUris = state.pickedFiles.mapTo(HashSet()) { it.sourceUriString }
                val merged = state.pickedFiles + resolved.filter { it.sourceUriString !in existingUris }
                state.copy(
                    pickedFiles = merged,
                    isResolvingUris = false,
                    activeTab = PickerTab.FILES,
                )
            }
        }
    }

    fun removePickedFile(id: String) {
        _uiState.update { state ->
            state.copy(pickedFiles = state.pickedFiles.filterNot { it.id == id })
        }
    }

    fun clearAll() {
        _uiState.update {
            it.copy(
                selectedPackageNames = emptySet(),
                pickedFiles = emptyList(),
                searchQuery = "",
            )
        }
    }

    private fun refreshInstalledApps() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingApps = true) }
            val apps = appsRepository.loadLaunchableApps()
            _uiState.update { it.copy(installedApps = apps, isLoadingApps = false) }
        }
    }

    companion object {
        fun factory(
            appsRepository: InstalledAppsRepository,
            fileUriResolver: FileUriResolver,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return PayloadPickerViewModel(appsRepository, fileUriResolver) as T
            }
        }
    }
}
