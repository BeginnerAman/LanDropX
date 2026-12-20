package com.landropx.app.ui.screens.picker

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.landropx.app.R
import com.landropx.app.core.storage.AppIconLruCache
import com.landropx.app.core.storage.OutgoingPayloadItem
import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.ui.components.AsyncAppIconThumb
import com.landropx.app.ui.components.AsyncMediaThumb
import com.landropx.app.ui.components.EmptyStateView
import com.landropx.app.ui.components.FlatGlassListRow
import com.landropx.app.ui.components.GlassCard
import com.landropx.app.ui.components.LiquidGlassBackground
import com.landropx.app.ui.theme.LanDropColors
import com.landropx.app.ui.theme.TabularNumeralStyle

private val PillShape14 = RoundedCornerShape(14.dp)
private val SelectionBadgeShape = RoundedCornerShape(8.dp)
private val SelectedBadgeModifier = Modifier
    .size(24.dp)
    .background(color = LanDropColors.AccentPrimary, shape = SelectionBadgeShape)
private val UnselectedBadgeModifier = Modifier
    .size(24.dp)
    .background(color = LanDropColors.GlassSurface, shape = SelectionBadgeShape)
private val AppRowContentModifier = Modifier
    .fillMaxWidth()
    .padding(horizontal = 14.dp, vertical = 12.dp)
private val FileRowContentModifier = Modifier
    .fillMaxWidth()
    .padding(horizontal = 14.dp, vertical = 10.dp)
private val BadgeCheckIconModifier = Modifier.size(15.dp)
private val RemoveIconModifier = Modifier.size(18.dp)

@Composable
fun PayloadPickerScreen(
    state: PayloadPickerUiState,
    iconCache: AppIconLruCache,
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

    val rowThumbPx = with(LocalDensity.current) { 40.dp.roundToPx() }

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
                            iconCache = iconCache,
                            iconPx = rowThumbPx,
                            onSearchChange = onSearchChange,
                            onToggleApp = onToggleApp,
                        )

                        PickerTab.FILES -> FilesTabContent(
                            state = state,
                            iconCache = iconCache,
                            thumbPx = rowThumbPx,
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
                                state.formattedSelectedSize,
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
                            shape = PillShape14,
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
    val border = remember(selected) {
        BorderStroke(
            1.dp,
            if (selected) LanDropColors.AccentPrimary.copy(alpha = 0.55f) else LanDropColors.GlassBorder,
        )
    }
    Surface(
        onClick = onClick,
        modifier = modifier.height(44.dp),
        shape = PillShape14,
        color = if (selected) LanDropColors.AccentPrimarySubtle else LanDropColors.GlassSurface,
        border = border,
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
    iconCache: AppIconLruCache,
    iconPx: Int,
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
            trailingIcon = if (state.searchQuery.isNotEmpty()) {
                {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lucide_x),
                            contentDescription = stringResource(R.string.action_clear_search),
                            tint = LanDropColors.TextSecondary,
                            modifier = RemoveIconModifier,
                        )
                    }
                }
            } else {
                null
            },
            shape = PillShape14,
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

            state.filteredApps.isEmpty() -> {
                val isSearching = state.searchQuery.isNotBlank()
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyStateView(
                        iconRes = R.drawable.ic_lucide_package,
                        title = stringResource(
                            if (isSearching) R.string.picker_no_apps_search_title else R.string.picker_no_apps,
                        ),
                        subtitle = stringResource(
                            if (isSearching) R.string.picker_no_apps_search_subtitle else R.string.picker_no_apps_subtitle,
                        ),
                        actionLabel = if (isSearching) stringResource(R.string.action_clear_search) else null,
                        onActionClick = if (isSearching) {
                            { onSearchChange("") }
                        } else {
                            null
                        },
                    )
                }
            }

            else -> {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    items(
                        items = state.filteredApps,
                        key = { it.entry.packageName },
                        contentType = { "app_row" },
                    ) { appItem ->
                        AppEntryRow(
                            item = appItem,
                            selected = appItem.entry.packageName in state.selectedPackageNames,
                            iconCache = iconCache,
                            iconPx = iconPx,
                            onToggleApp = onToggleApp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppEntryRow(
    item: InstalledAppUiItem,
    selected: Boolean,
    iconCache: AppIconLruCache,
    iconPx: Int,
    onToggleApp: (String) -> Unit,
) {
    val pkg = item.entry.packageName
    val clickHandler = remember(pkg, onToggleApp) { { onToggleApp(pkg) } }
    val sizeTextStyle = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle)

    FlatGlassListRow(
        selected = selected,
        onClick = clickHandler,
    ) {
        Row(
            modifier = AppRowContentModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AsyncAppIconThumb(
                packageName = pkg,
                iconCache = iconCache,
                targetPx = iconPx,
                placeholderIconRes = R.drawable.ic_lucide_package,
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.entry.appLabel,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = item.formattedSize,
                        style = sizeTextStyle,
                        color = LanDropColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (item.entry.hasSplitApks) {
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
    iconCache: AppIconLruCache,
    thumbPx: Int,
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
                elevated = false,
                cornerRadius = 14.dp,
                onClick = onPickDocuments,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_file_text),
                        contentDescription = null,
                        tint = LanDropColors.AccentPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.picker_add_files),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            GlassCard(
                modifier = Modifier.weight(1f),
                elevated = false,
                cornerRadius = 14.dp,
                onClick = onPickMedia,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_image),
                        contentDescription = null,
                        tint = LanDropColors.AccentSuccess,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.picker_add_media),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        when {
            state.isResolvingUris && state.pickedFiles.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            color = LanDropColors.AccentPrimary,
                            modifier = Modifier.size(28.dp),
                        )
                        Text(
                            text = stringResource(R.string.picker_adding_files),
                            style = MaterialTheme.typography.bodyMedium,
                            color = LanDropColors.TextSecondary,
                        )
                    }
                }
            }

            state.pickedFiles.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyStateView(
                        iconRes = R.drawable.ic_lucide_folder_open,
                        title = stringResource(R.string.picker_empty_files_title),
                        subtitle = stringResource(R.string.picker_empty_files),
                    )
                }
            }

            else -> {
                if (state.isResolvingUris) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            color = LanDropColors.AccentPrimary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    items(
                        items = state.pickedFiles,
                        key = { it.payload.id },
                        contentType = { it.payload.category },
                    ) { fileItem ->
                        PickedFileRow(
                            item = fileItem,
                            iconCache = iconCache,
                            thumbPx = thumbPx,
                            onRemoveFile = onRemoveFile,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PickedFileRow(
    item: PickedFileUiItem,
    iconCache: AppIconLruCache,
    thumbPx: Int,
    onRemoveFile: (String) -> Unit,
) {
    val payload = item.payload
    val removeHandler = remember(payload.id, onRemoveFile) { { onRemoveFile(payload.id) } }
    val sizeTextStyle = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle)

    FlatGlassListRow {
        Row(
            modifier = FileRowContentModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AsyncMediaThumb(
                cacheId = payload.directFilePath ?: payload.sourceUriString,
                sourceUriString = payload.sourceUriString,
                directFilePath = payload.directFilePath,
                category = payload.category,
                iconCache = iconCache,
                targetPx = thumbPx,
                placeholderIconRes = categoryIconRes(payload.category),
                placeholderTint = LanDropColors.AccentPrimary,
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = payload.name,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.formattedSize,
                    style = sizeTextStyle,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            IconButton(onClick = removeHandler) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_x),
                    contentDescription = stringResource(R.string.action_cancel),
                    tint = LanDropColors.TextSecondary,
                    modifier = RemoveIconModifier,
                )
            }
        }
    }
}

@Composable
private fun SelectionBadge(selected: Boolean) {
    Box(
        modifier = if (selected) SelectedBadgeModifier else UnselectedBadgeModifier,
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.ic_lucide_check),
                contentDescription = null,
                tint = LanDropColors.CanvasBg,
                modifier = BadgeCheckIconModifier,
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
