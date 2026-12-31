package ing.ovenl.toast.data

import ing.ovenl.toast.model.*
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import kotlinx.serialization.encodeToString
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class StrictDataStoreBoundaryTest {
    @get:Rule val temp = TemporaryFolder()
    private val original = LocalState(draft = Draft("DRAFT_ID", " 00427\n👩🏽‍🚀 ", ThemeSnapshot(), true, 10),
        preferences = Preferences(draftRestoreEnabled = true, defaultThemeId = "PREFERENCE_ID",
            defaultThemeSnapshot = ThemeSnapshot(presetId = "DEFAULT_ID")))
    private val originalJson get() = StorageCodec.json.encodeToString(original)
    private var nextFile = 0
    private fun file() = File(temp.root, "state-${nextFile++}.json")
    private suspend fun TestScope.assertReadAndUnrelatedWritePreserve(json: String) {
        val file = file().apply { writeText(json) }
        val bytes = file.readBytes()
        val store = LocalStateStore.create(file, backgroundScope)
        try { DataStoreDraftRepository(store).draft.first(); fail("Corrupt file must not restore") }
        catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category); assertNull(error.cause) }
        assertArrayEquals(bytes, file.readBytes())
        try { DataStorePreferencesRepository(store).update { it.copy(historyEnabled = false) }; fail("Unrelated update must not rewrite corruption") }
        catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category); assertNull(error.cause) }
        assertArrayEquals(bytes, file.readBytes())
    }
    @Test fun draft_without_opt_in_and_id_only_defaults_are_rejected() = runTest {
        val draft = StorageCodec.json.encodeToString(original.draft!!)
        assertReadAndUnrelatedWritePreserve("""{"schemaVersion":2,"draft":$draft,"preferences":{}}""")
        assertReadAndUnrelatedWritePreserve("""{"schemaVersion":2,"draft":null,"preferences":{"defaultThemeId":"old"}}""")
    }
    @Test fun without_a_draft_only_an_explicit_opt_in_enables_recovery() = runTest {
        for (setting in listOf(null, false, true)) {
            val preferences = setting?.let { """{"draftRestoreEnabled":$it}""" } ?: "{}"
            val file = file().apply { writeText("""{"schemaVersion":2,"draft":null,"preferences":$preferences}""") }
            val store = LocalStateStore.create(file, backgroundScope)
            assertEquals(setting == true, DataStorePreferencesRepository(store).preferences.first().draftRestoreEnabled)
        }
    }
    @Test fun explicit_opt_out_with_a_stored_draft_is_still_corrupt() = runTest {
        val invalid = original.copy(preferences = original.preferences.copy(draftRestoreEnabled = false))
        assertReadAndUnrelatedWritePreserve(StorageCodec.json.encodeToString(invalid))
    }
    @Test fun escaped_lone_surrogates_in_draft_preference_and_theme_ids_preserve_bytes() = runTest {
        for (escape in listOf("\\ud800", "\\udfff")) {
            for (marker in listOf("DRAFT_ID", "PREFERENCE_ID", "DEFAULT_ID", "classic-white-on-black")) {
                assertReadAndUnrelatedWritePreserve(originalJson.replace(marker, escape))
            }
        }
    }
    @Test fun malformed_unicode_in_typed_draft_or_preference_writes_keeps_last_commit() = runTest {
        for (surrogate in listOf("\uD800", "\uDFFF")) {
            val file = file()
            val store = LocalStateStore.create(file, backgroundScope)
            val drafts = DataStoreDraftRepository(store)
            val preferences = DataStorePreferencesRepository(store)
            preferences.update { it.copy(draftRestoreEnabled = true) }
            drafts.save(original.draft!!)
            val bytes = file.readBytes()
            try { drafts.save(original.draft.copy(id = surrogate)); fail("Malformed ID must not write") }
            catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category) }
            assertArrayEquals(bytes, file.readBytes())
            try { preferences.update { it.copy(defaultThemeId = surrogate) }; fail("Malformed preference must not write") }
            catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category) }
            assertArrayEquals(bytes, file.readBytes())
        }
    }
    @Test fun duplicate_draft_and_preferences_members_block_unrelated_updates() = runTest {
        val draft = StorageCodec.json.encodeToString(original.draft!!)
        for (members in listOf(
            "\"draft\":$draft,\"draft\":null",
            "\"draft\":$draft,\"draft\":$draft",
            "\"draft\":$draft,\"dr\\u0061ft\":null",
        )) assertReadAndUnrelatedWritePreserve("{\"schemaVersion\":2,$members,\"preferences\":{}}")
        for (preferences in listOf(
            "\"preferences\":{},\"preferences\":{}",
            "\"preferences\":{\"historyEnabled\":true},\"preferences\":{\"historyEnabled\":false}",
        )) assertReadAndUnrelatedWritePreserve("{\"schemaVersion\":2,\"draft\":$draft,$preferences}")
    }
    @Test fun duplicate_root_nested_and_default_snapshot_versions_preserve_bytes() = runTest {
        val duplicated = "\"schemaVersion\":99,\"schemaVersion\":2"
        assertReadAndUnrelatedWritePreserve(originalJson.replaceFirst("\"schemaVersion\":2", duplicated))
        assertReadAndUnrelatedWritePreserve(originalJson.replace("\"theme\":{\"schemaVersion\":2", "\"theme\":{$duplicated"))
        assertReadAndUnrelatedWritePreserve(originalJson.replace("\"defaultThemeSnapshot\":{\"schemaVersion\":2", "\"defaultThemeSnapshot\":{$duplicated"))
        assertReadAndUnrelatedWritePreserve(originalJson.replace("\"historyEnabled\":true", "\"historyEnabled\":true,\"historyEnabled\":true"))
    }
    @Test fun raw_string_controls_preserve_file_without_silent_json_repair() = runTest {
        assertReadAndUnrelatedWritePreserve(originalJson.replace("\\n", "\n"))
        assertReadAndUnrelatedWritePreserve(originalJson.replace("DRAFT_ID", "raw\tID"))
        assertReadAndUnrelatedWritePreserve(originalJson.replace("PREFERENCE_ID", "raw\u0000ID"))
    }
    @Test fun paired_surrogates_metadata_and_escaped_newlines_survive_unrelated_update() = runTest {
        val json = originalJson.replace("DRAFT_ID", "id-\\uD834\\uDD1E").replace("PREFERENCE_ID", "theme-👩🏽‍🚀")
        val file = file().apply { writeText(json) }
        val store = LocalStateStore.create(file, backgroundScope)
        val before = DataStoreDraftRepository(store).draft.first()!!
        assertEquals("id-𝄞", before.id)
        assertEquals(original.draft!!.message, before.message)
        DataStorePreferencesRepository(store).update { it.copy(historyEnabled = false) }
        assertEquals(before, DataStoreDraftRepository(store).draft.first())
        assertEquals("theme-👩🏽‍🚀", DataStorePreferencesRepository(store).preferences.first().defaultThemeId)
    }
}
