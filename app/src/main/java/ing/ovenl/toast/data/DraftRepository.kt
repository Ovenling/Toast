package ing.ovenl.toast.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import ing.ovenl.toast.model.Draft
import ing.ovenl.toast.model.SNAPSHOT_SCHEMA_VERSION
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

interface DraftRepository {
    val draft: Flow<Draft?>
    /** Call only with committed editor text, never an IME composing value. */
    suspend fun save(draft: Draft)
    suspend fun clear()
}

@Serializable
internal data class LocalState(val schemaVersion: Int = SNAPSHOT_SCHEMA_VERSION, val draft: Draft? = null, val preferences: Preferences = Preferences())

/** One application-scoped instance per file. A single atomic document prevents restore-toggle/save races. */
class LocalStateStore private constructor(internal val dataStore: DataStore<LocalState>) {
    companion object {
        fun create(file: File, scope: CoroutineScope): LocalStateStore = LocalStateStore(
            DataStoreFactory.create(serializer = LocalStateSerializer, scope = scope, produceFile = { file }),
        )
        fun open(context: Context, scope: CoroutineScope): LocalStateStore =
            create(File(context.applicationContext.filesDir, "datastore/editor-state.json"), scope)
    }
    internal val data: Flow<LocalState> = dataStore.data.catch {
        throw storageFailure(it as? Exception ?: throw it, writing = false)
    }
    internal suspend fun update(transform: (LocalState) -> LocalState) = storageOperation(writing = true) {
        dataStore.updateData { state -> transform(state).also(LocalStateSerializer::validate) }
        Unit
    }
}

internal object LocalStateSerializer : Serializer<LocalState> {
    override val defaultValue: LocalState = LocalState()
    override suspend fun readFrom(input: InputStream): LocalState {
        // I/O errors retain their read/write classification; malformed bytes/syntax remain corruption.
        val bytes = input.readBytes()
        return StorageCodec.decode {
            val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
            val root = StorageCodec.parse(text).jsonObject
            StorageCodec.checkVersion(root)
            require(root.containsKey("draft") && root.containsKey("preferences"))
            root["draft"]?.takeUnless { it == JsonNull }?.jsonObject?.get("theme")?.jsonObject?.let(StorageCodec::checkVersion)
            root["preferences"]?.jsonObject?.get("defaultThemeSnapshot")?.takeUnless { it == JsonNull }
                ?.jsonObject?.let(StorageCodec::checkVersion)
            StorageCodec.json.decodeFromJsonElement<LocalState>(root).also(::validate)
        }
    }
    override suspend fun writeTo(t: LocalState, output: OutputStream) {
        validate(t)
        output.write(StorageCodec.json.encodeToString(t).toByteArray(Charsets.UTF_8))
    }
    fun validate(value: LocalState) {
        if (value.schemaVersion != SNAPSHOT_SCHEMA_VERSION) throw StorageException(StorageError.UnsupportedSchema)
        StorageCodec.decode {
            StorageCodec.validateStrings(StorageCodec.json.encodeToJsonElement(value))
            value.draft?.let {
                require(it.id.isNotBlank())
                StorageCodec.validate(it.theme)
            }
            require(value.preferences.defaultThemeId == null || value.preferences.defaultThemeSnapshot != null)
            value.preferences.defaultThemeSnapshot?.let(StorageCodec::validate)
            require(value.preferences.draftRestoreEnabled || value.draft == null)
        }
    }
}

class DataStoreDraftRepository(private val store: LocalStateStore) : DraftRepository {
    override val draft: Flow<Draft?> = store.data.map { it.draft }.distinctUntilChanged()
    override suspend fun save(draft: Draft) = store.update { state ->
        if (state.preferences.draftRestoreEnabled) state.copy(draft = draft) else state.copy(draft = null)
    }
    override suspend fun clear() = store.update { it.copy(draft = null) }
}

/** Editor integration: edited() for committed changes; flush() before Show and on background.
 * An unflushed edit is intentionally not guaranteed after process death. Failed writes stay pending.
 */
class DraftCommitter(private val repository: DraftRepository, private val scope: CoroutineScope) {
    private val mutex = Mutex()
    private var pending: Draft? = null
    private var scheduled: Job? = null
    private val mutableError = MutableStateFlow<StorageError?>(null)
    val error: StateFlow<StorageError?> = mutableError.asStateFlow()

    suspend fun edited(draft: Draft, composing: Boolean = false) {
        if (composing) return
        mutex.withLock {
            scheduled?.cancel()
            pending = draft
            scheduled = scope.launch {
                delay(300)
                mutex.withLock {
                    try { commitPending() }
                    catch (error: StorageException) { mutableError.value = error.category }
                }
            }
        }
    }
    suspend fun flush() {
        mutex.withLock {
            scheduled?.cancel()
            scheduled = null
            commitPending()
        }
    }
    private suspend fun commitPending() {
        val value = pending ?: return
        try { repository.save(value) }
        catch (error: Exception) {
            val failure = storageFailure(error, writing = true)
            mutableError.value = failure.category
            throw failure
        }
        pending = null
        mutableError.value = null
    }
}
