package com.landropx.app.ui.screens.picker

import android.net.Uri
import com.landropx.app.core.storage.InstalledAppEntry
import com.landropx.app.core.storage.LaunchableAppsProvider
import com.landropx.app.core.storage.OutgoingPayloadItem
import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.storage.UriPayloadResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PayloadPickerViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `installed apps load with pre-formatted sizes and filter cleanly by query`() = runTest {
        val sampleApps = listOf(
            InstalledAppEntry("com.alpha.chat", "Alpha Chat", "1.2", "/data/a.apk", 2L * 1024L * 1024L, false),
            InstalledAppEntry("org.beta.notes", "Beta Notes", "2.0", "/data/b.apk", 512L * 1024L, true),
        )
        val viewModel = PayloadPickerViewModel(
            appsProvider = LaunchableAppsProvider { sampleApps },
            fileUriResolver = UriPayloadResolver { emptyList() },
        )

        val loaded = viewModel.uiState.value
        assertFalse(loaded.isLoadingApps)
        assertEquals(2, loaded.filteredApps.size)
        assertEquals("2.0 MB", loaded.filteredApps[0].formattedSize)
        assertEquals("512.0 KB", loaded.filteredApps[1].formattedSize)

        viewModel.toggleAppSelection("com.alpha.chat")
        viewModel.updateSearchQuery("beta")

        val filtered = viewModel.uiState.value
        assertEquals(1, filtered.filteredApps.size)
        assertEquals("org.beta.notes", filtered.filteredApps.single().entry.packageName)
        // Selected total remains preserved even when filtered out of search view.
        assertEquals(1, filtered.totalSelectedCount)
        assertEquals("2.0 MB", filtered.formattedSelectedSize)
        assertEquals(listOf("Alpha Chat_1.2.apk"), filtered.selectedPayloads.map { it.name })
    }

    @Test
    fun `state mapper tracks picked files, pre-formats sizes, and updates totals on clear or remove`() {
        val file1 = OutgoingPayloadItem(
            id = "f1",
            name = "photo.jpg",
            sizeBytes = 1024L * 1024L,
            mimeType = "image/jpeg",
            category = PayloadCategory.IMAGE,
            sourceUriString = "content://media/1",
        )
        val file2 = OutgoingPayloadItem(
            id = "f2",
            name = "doc.pdf",
            sizeBytes = 512L * 1024L,
            mimeType = "application/pdf",
            category = PayloadCategory.DOCUMENT,
            sourceUriString = "content://media/2",
        )

        val pickedUi = listOf(PickedFileUiItem.from(file1), PickedFileUiItem.from(file2))
        assertTrue(pickedUi[0].canPreviewThumbnail)
        assertFalse(pickedUi[1].canPreviewThumbnail)
        assertEquals("1.0 MB", pickedUi[0].formattedSize)

        val viewModel = PayloadPickerViewModel(
            appsProvider = LaunchableAppsProvider { emptyList() },
            fileUriResolver = UriPayloadResolver { uris ->
                if (uris.isEmpty()) emptyList() else listOf(file1, file2)
            },
        )
        val fakeState = PayloadPickerStateMapper.recomputeDerived(
            viewModel.uiState.value.copy(pickedFiles = pickedUi),
        )
        assertEquals(2, fakeState.totalSelectedCount)
        assertEquals("1.5 MB", fakeState.formattedSelectedSize)
        assertEquals(listOf(file1, file2), fakeState.selectedPayloads)
    }

    @Test
    fun `clearAll resets selection, search query, and picked files`() = runTest {
        val sampleApp = InstalledAppEntry("com.alpha.chat", "Alpha", "1.0", "/a.apk", 1024L, false)
        val viewModel = PayloadPickerViewModel(
            appsProvider = LaunchableAppsProvider { listOf(sampleApp) },
            fileUriResolver = UriPayloadResolver { _: List<Uri> -> emptyList() },
        )
        viewModel.toggleAppSelection("com.alpha.chat")
        viewModel.updateSearchQuery("alp")
        viewModel.clearAll()

        val cleared = viewModel.uiState.value
        assertEquals(0, cleared.totalSelectedCount)
        assertEquals("0 B", cleared.formattedSelectedSize)
        assertEquals("", cleared.searchQuery)
        assertEquals(1, cleared.filteredApps.size)
    }
}
