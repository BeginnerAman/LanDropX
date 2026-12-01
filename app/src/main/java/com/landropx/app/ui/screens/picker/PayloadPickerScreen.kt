package com.landropx.app.ui.screens.picker

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.landropx.app.R
import com.landropx.app.core.storage.InstalledAppEntry
import com.landropx.app.core.storage.InstalledAppsRepository
import com.landropx.app.core.storage.OutgoingPayloadItem
import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.transfer.TransferFormatters
import com.landropx.app.ui.components.GlassCard
import com.landropx.app.ui.components.LiquidGlassBackground
import com.landropx.app.ui.theme.LanDropColors
import com.landropx.app.ui.theme.TabularNumeralStyle

@Composable
fun PayloadPickerScreen(
    state: PayloadPickerUiState,
    appsRepository: InstalledAppsRepository,
    onBack: () -> Unit,
    onSelectTab: (PickerTab) -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleApp: (String) -> Unit,
    onUrisPicked: (List<android.net.Uri>) -> Unit,
    onRemoveFile: (String) -> Unit,
    onContinueToQr: (List<OutgoingPayloadItem>) -> Unit,
) {
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        onUrisPicked(uris)
    }

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 100),
    ) { uris ->
        onUrisPicked(uris)
    }

    LiquidGlassBackground {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 580.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lucide_arrow_left),
                            contentDescription = stringResource(R.string.action_back),
                            tint = LanDropColors.TextPrimary,
                        )
                    }
                    Text(
                        text = stringResource(R.string.picker_title),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PickerTabPill(
                        label = stringResource(R.string.picker_tab_apps),
                        selected = state.activeTab == PickerTab.APPS,
                        onClick = { onSelectTab(PickerTab.APPS) },
                        modifier = Modifier.weight(1f),
                    )
                    PickerTabPill(
                        label = stringResource(R.string.picker_tab_files),
                        selected = state.activeTab == PickerTab.FILES,
                        onClick = { onSelectTab(PickerTab.FILES) },
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Box(modifier = Modifier.weight(1f)) {
                    when (state.activeTab) {
                        PickerTab.APPS -> AppsTabContent(
                            state = state,
                            appsRepository = appsRepository,
                            onSearchChange = onSearchChange,
                            onToggleApp = onToggleApp,
                        )

                        PickerTab.FILES -> FilesTabContent(
                            state = state,
                            onPickDocuments = { filePickerLauncher.launch(arrayOf("*/*")) },
                            onPickMedia = {
                                mediaPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                                )
                            },
                            onRemoveFile = onRemoveFile,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    elevated = true,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(
                                R.string.picker_selected_summary,
                                state.totalSelectedCount,
                                TransferFormatters.formatBytes(state.totalSelectedBytes),
                            ),
                            style = MaterialTheme.typography.labelLarge.merge(TabularNumeralStyle),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                        )

                        Button(
                            onClick = { onContinueToQr(state.selectedPayloads) },
                            enabled = state.totalSelectedCount > 0,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LanDropColors.AccentPrimary,
                                contentColor = LanDropColors.CanvasBg,
                                disabledContainerColor = LanDropColors.GlassSurface,
                                disabledContentColor = LanDropColors.TextMuted,
                            ),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_qr_code),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = stringResource(R.string.picker_continue_qr),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(44.dp),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) LanDropColors.AccentPrimarySubtle else LanDropColors.GlassSurface,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (selected) LanDropColors.AccentPrimary.copy(alpha = 0.55f) else LanDropColors.GlassBorder,
        ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) LanDropColors.AccentPrimary else LanDropColors.TextSecondary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun AppsTabContent(
    state: PayloadPickerUiState,
    appsRepository: InstalledAppsRepository,
    onSearchChange: (String) -> Unit,
    onToggleApp: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onSearchChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = {
                Text(
                    text = stringResource(R.string.picker_search_apps),
                    color = LanDropColors.TextMuted,
                )
            },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = LanDropColors.TextPrimary,
                unfocusedTextColor = LanDropColors.TextPrimary,
                focusedBorderColor = LanDropColors.AccentPrimary,
                unfocusedBorderColor = LanDropColors.GlassBorder,
                focusedContainerColor = LanDropColors.GlassSurface,
                unfocusedContainerColor = LanDropColors.GlassSurface,
            ),
        )

        Spacer(modifier = Modifier.height(10.dp))

        when {
            state.isLoadingApps -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = LanDropColors.AccentPrimary)
                }
            }

            else -> {
                val query = state.searchQuery.trim()
                val filtered = remember(state.installedApps, query) {
                    if (query.isEmpty()) {
                        state.installedApps
                    } else {
                        state.installedApps.filter {
                            it.appLabel.contains(query, ignoreCase = true) ||
                                it.packageName.contains(query, ignoreCase = true)
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.picker_no_apps),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 8.dp),
                    ) {
                        items(filtered, key = { it.packageName }) { app ->
                            AppEntryRow(
                                entry = app,
                                selected = app.packageName in state.selectedPackageNames,
                                appsRepository = appsRepository,
                                onClick = { onToggleApp(app.packageName) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppEntryRow(
    entry: InstalledAppEntry,
    selected: Boolean,
    appsRepository: InstalledAppsRepository,
    onClick: () -> Unit,
) {
    var iconBitmap by remember(entry.packageName) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(entry.packageName) {
        iconBitmap = appsRepository.loadAppIcon(entry.packageName)
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        elevated = selected,
        borderColor = if (selected) LanDropColors.AccentPrimary else LanDropColors.GlassBorder,
        cornerRadius = 16.dp,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap!!,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(LanDropColors.AccentPrimarySubtle, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_package),
                        contentDescription = null,
                        tint = LanDropColors.AccentPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.appLabel,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = TransferFormatters.formatBytes(entry.apkSizeBytes),
                        style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                        color = LanDropColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (entry.hasSplitApks) {
                        Text(
                            text = stringResource(R.string.picker_split_apk_badge),
                            style = MaterialTheme.typography.labelMedium,
                            color = LanDropColors.AccentWarning,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            SelectionBadge(selected = selected)
        }
    }
}

@Composable
private fun FilesTabContent(
    state: PayloadPickerUiState,
    onPickDocuments: () -> Unit,
    onPickMedia: () -> Unit,
    onRemoveFile: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassCard(
                modifier = Modifier.weight(1f),
                elevated = true,
                cornerRadius = 16.dp,
                onClick = onPickDocuments,
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_file_text),
                        contentDescription = null,
                        tint = LanDropColors.AccentPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.picker_add_files),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            GlassCard(
                modifier = Modifier.weight(1f),
                elevated = false,
                cornerRadius = 16.dp,
                onClick = onPickMedia,
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_image),
                        contentDescription = null,
                        tint = LanDropColors.AccentSuccess,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.picker_add_media),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (state.isResolvingUris) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    color = LanDropColors.AccentPrimary,
                    modifier = Modifier.size(28.dp),
                )
            }
        }

        if (state.pickedFiles.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.picker_empty_files),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LanDropColors.TextSecondary,
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                items(state.pickedFiles, key = { it.id }) { item ->
                    PickedFileRow(item = item, onRemove = { onRemoveFile(item.id) })
                }
            }
        }
    }
}

@Composable
private fun PickedFileRow(
    item: OutgoingPayloadItem,
    onRemove: () -> Unit,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(categoryIconRes(item.category)),
                contentDescription = null,
                tint = LanDropColors.AccentPrimary,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = TransferFormatters.formatBytes(item.sizeBytes),
                    style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_x),
                    contentDescription = stringResource(R.string.action_cancel),
                    tint = LanDropColors.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun SelectionBadge(selected: Boolean) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .background(
                color = if (selected) LanDropColors.AccentPrimary else LanDropColors.GlassSurface,
                shape = RoundedCornerShape(8.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.ic_lucide_check),
                contentDescription = null,
                tint = LanDropColors.CanvasBg,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

fun categoryIconRes(category: PayloadCategory): Int = when (category) {
    PayloadCategory.APK -> R.drawable.ic_lucide_package
    PayloadCategory.IMAGE -> R.drawable.ic_lucide_image
    PayloadCategory.VIDEO -> R.drawable.ic_lucide_video
    PayloadCategory.ARCHIVE -> R.drawable.ic_lucide_archive
    PayloadCategory.DOCUMENT,
    PayloadCategory.OTHER,
    -> R.drawable.ic_lucide_file_text
}
