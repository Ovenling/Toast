package ing.ovenl.toast.data

import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class BrightnessPreferencesTest {
    @get:Rule val temp=TemporaryFolder()

    @Test fun new_preferences_enable_increased_screen_brightness_by_default() {
        assertEquals(JsonPrimitive(true),StorageCodec.json.encodeToJsonElement(Preferences()).jsonObject["increaseScreenBrightness"])
    }

    @Test fun previous_settings_cannot_be_read_or_overwritten() = runTest {
        val file = File(temp.root, "previous.json")
        val original = """{"schemaVersion":1,"draft":null,"preferences":{"brightness":0.27}}"""
        file.writeText(original)
        val repository = DataStorePreferencesRepository(LocalStateStore.create(file, backgroundScope))
        for (operation in listOf<suspend () -> Unit>({ repository.preferences.first() }, { repository.update { it.copy(historyEnabled = false) } })) {
            val error = runCatching { operation() }.exceptionOrNull() as StorageException
            assertEquals(StorageError.UnsupportedSchema, error.category)
            assertEquals(original, file.readText())
        }
    }

    @Test fun disabled_brightness_survives_reopen_and_unrelated_preference_updates()=runTest {
        val file=File(temp.root,"brightness.json")
        val writer=CoroutineScope(SupervisorJob()+StandardTestDispatcher(testScheduler))
        val repo=DataStorePreferencesRepository(LocalStateStore.create(file,writer))
        repo.update { preferences ->
            val fields=StorageCodec.json.encodeToJsonElement(preferences).jsonObject
            StorageCodec.json.decodeFromJsonElement<Preferences>(JsonObject(fields+("increaseScreenBrightness" to JsonPrimitive(false))))
        }
        repo.update { it.copy(historyEnabled=false) }
        writer.coroutineContext[Job]!!.cancelAndJoin()
        val reopened=DataStorePreferencesRepository(LocalStateStore.create(file,backgroundScope)).preferences.first()
        assertEquals(JsonPrimitive(false),StorageCodec.json.encodeToJsonElement(reopened).jsonObject["increaseScreenBrightness"])
        assertFalse(reopened.historyEnabled)
        assertFalse(reopened.draftRestoreEnabled)
    }
}
