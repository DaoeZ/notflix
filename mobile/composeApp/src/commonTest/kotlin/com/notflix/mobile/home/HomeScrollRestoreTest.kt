package com.notflix.mobile.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeScrollRestoreTest {
    @Test fun delayedFolderRestoresByIdentityAfterAnInsertion() {
        val folder = "notflix_folder_library:films"
        val restore = HomeScrollRestore(HomeScrollAnchor(folder, 72))
        assertNull(restore.target(listOf("notflix_hero", "notflix_airing")))
        assertFalse(restore.canSave())
        val keys = listOf("notflix_hero", "notflix_airing", "notflix_resume", folder)
        assertEquals(3 to 72, restore.target(keys))
        assertTrue(restore.canSave())
        assertNull(restore.target(keys))
    }

    @Test fun manualNavigationCancelsLateRestoration() {
        val restore = HomeScrollRestore(HomeScrollAnchor("notflix_row_series", 48))
        assertNull(restore.target(listOf("notflix_hero", "notflix_row_movies")))
        restore.userMoved()
        assertTrue(restore.canSave())
        assertNull(restore.target(listOf("notflix_row_series")))
    }

    @Test fun noSavedPositionDoesNotOverrideCurrentListState() {
        val restore = HomeScrollRestore(null)
        assertTrue(restore.canSave())
        assertNull(restore.target(listOf("notflix_hero")))
    }
}
