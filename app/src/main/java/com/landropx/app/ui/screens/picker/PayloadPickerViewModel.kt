package com.landropx.app.ui.screens.picker

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.landropx.app.core.storage.InstalledAppEntry
import com.landropx.app.core.storage.LaunchableAppsProvider
import com.landropx.app.core.storage.OutgoingPayloadItem
import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.storage.UriPayloadResolver
import com.landropx.app.core.transfer.TransferFormatters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

enum class PickerTab {
    APPS,
    FILES,
}

@Immutable
data class InstalledAppUiItem(
    val entry: InstalledAppEntry,
    val formattedSize: String,
    val searchKeyLower: String,
) {
    companion object {
        fun from(entry: InstalledAppEntry): InstalledAppUiItem = InstalledAppUiItem(
            entry = entry,
            formattedSize = TransferFormatters.formatBytes(entry.apkSizeBytes),
            searchKeyLower = "${entry.appLabel}\n${entry.packageName}".lowercase(Locale.ROOT),
        )
    }
}

@Immutable
data class PickedFileUiItem(
    val payload: OutgoingPayloadItem,
    val formattedSize: String,
    val canPreviewThumbnail: Boolean,
) {
    companion object {
        fun from(payload: OutgoingPayloadItem): PickedFileUiItem = PickedFileUiItem(
            payload = payload,
            formattedSize = TransferFormatters.formatBytes(payload.sizeBytes),
            canPreviewThumbnail = payload.category == PayloadCategory.IMAGE ||
                payload.category == PayloadCategory.VIDEO,
        )
    }
}

@Immutable
data class PayloadPickerUiState(
    val activeTab: PickerTab = PickerTab.APPS,
    val searchQuery: String = "",
    val isLoadingApps: Boolean = true,
    val installedApps: List<InstalledAppUiItem> = emptyList(),
    val filteredApps: List<InstalledAppUiItem> = emptyList(),
    val selectedPackageNames: Set<String> = emptySet(),
    val pickedFiles: List<PickedFileUiItem> = emptyList(),
    val isResolvingUris: Boolean = false,
    val totalSelectedCount: Int = 0,
    val formattedSelectedSize: String = TransferFormatters.formatBytes(0L),
) {
    val selectedPayloads: List<OutgoingPayloadItem>
        get() = PayloadPickerStateMapper.buildSelectedPayloads(
            installedApps = installedApps,
            selectedPackageNames = selectedPackageNames,
            pickedFiles = pickedFiles,
        )
}

object PayloadPickerStateMapper {

    fun recomputeDerived(state: PayloadPickerUiState): PayloadPickerUiState {
        val trimmedQuery = state.searchQuery.trim().lowercase(Locale.ROOT)
        val filtered = if (trimmedQuery.isEmpty()) {
            state.installedApps
        } else {
            state.installedApps.filter { trimmedQuery in it.searchKeyLower }
        }
        var totalBytes = 0L
        if (state.selectedPackageNames.isNotEmpty()) {
            for (app in state.installedApps) {
                if (app.entry.packageName in state.selectedPackageNames) {
                    totalBytes += app.entry.apkSizeBytes
                }
            }
        }
        for (file in state.pickedFiles) {
            totalBytes += file.payload.sizeBytes
        }
        val totalCount = state.selectedPackageNames.size + state.pickedFiles.size
        return state.copy(
            filteredApps = filtered,
            totalSelectedCount = totalCount,
            formattedSelectedSize = TransferFormatters.formatBytes(totalBytes),
        )
    }

    fun buildSelectedPayloads(
        installedApps: List<InstalledAppUiItem>,
        selectedPackageNames: Set<String>,
        pickedFiles: List<PickedFileUiItem>,
    ): List<OutgoingPayloadItem> {
        val out = ArrayList<OutgoingPayloadItem>(selectedPackageNames.size + pickedFiles.size)
        if (selectedPackageNames.isNotEmpty()) {
            for (app in installedApps) {
                if (app.entry.packageName in selectedPackageNames) {
                    out.add(app.entry.toOutgoingPayloadItem())
                }
            }
        }
        for (file in pickedFiles) {
            out.add(file.payload)
        }
        return out
    }
}

class PayloadPickerViewModel(
    private val appsProvider: LaunchableAppsProvider,
    private val fileUriResolver: UriPayloadResolver,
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
        _uiState.update { state ->
            PayloadPickerStateMapper.recomputeDerived(state.copy(searchQuery = query))
        }
    }

    fun toggleAppSelection(packageName: String) {
        _uiState.update { state ->
            val updated = state.selectedPackageNames.toHashSet()
            if (!updated.add(packageName)) {
                updated.remove(packageName)
            }
            PayloadPickerStateMapper.recomputeDerived(
                state.copy(selectedPackageNames = updated),
            )
        }
    }

    fun addPickedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _uiState.update { it.copy(isResolvingUris = true) }
        viewModelScope.launch {
            val resolved = fileUriResolver.resolveOutgoingUris(uris)
            _uiState.update { state ->
                val existingUris = state.pickedFiles.mapTo(HashSet()) { it.payload.sourceUriString }
                val newItems = resolved
                    .asSequence()
                    .filter { it.sourceUriString !in existingUris }
                    .map { PickedFileUiItem.from(it) }
                    .toList()
                val merged = state.pickedFiles + newItems
                PayloadPickerStateMapper.recomputeDerived(
                    state.copy(
                        pickedFiles = merged,
                        isResolvingUris = false,
                        activeTab = PickerTab.FILES,
                    ),
                )
            }
        }
    }

    fun removePickedFile(id: String) {
        _uiState.update { state ->
            PayloadPickerStateMapper.recomputeDerived(
                state.copy(pickedFiles = state.pickedFiles.filterNot { it.payload.id == id }),
            )
        }
    }

    fun clearAll() {
        _uiState.update { state ->
            PayloadPickerStateMapper.recomputeDerived(
                state.copy(
                    selectedPackageNames = emptySet(),
                    pickedFiles = emptyList(),
                    searchQuery = "",
                ),
            )
        }
    }

    private fun refreshInstalledApps() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingApps = true) }
            val uiApps = appsProvider.loadLaunchableApps().map { InstalledAppUiItem.from(it) }
            _uiState.update { state ->
                PayloadPickerStateMapper.recomputeDerived(
                    state.copy(installedApps = uiApps, isLoadingApps = false),
                )
            }
        }
    }

    companion object {
        fun factory(
            appsProvider: LaunchableAppsProvider,
            fileUriResolver: UriPayloadResolver,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return PayloadPickerViewModel(appsProvider, fileUriResolver) as T
            }
        }
    }
}
