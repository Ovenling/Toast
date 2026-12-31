package ing.ovenl.toast.data

import ing.ovenl.toast.model.*
import ing.ovenl.toast.themes.ThemeCatalog
import org.junit.Assert.*
import org.junit.Test

class CurrentSnapshotTest {
    @Test fun every_preset_round_trips_in_the_current_format() {
        for (preset in ThemeCatalog.presets) {
            val theme = preset.snapshot
            assertEquals("sans-serif", theme.typography.fontId)
            val encoded = StorageCodec.encode(theme)
            assertFalse("readability" in encoded)
            assertEquals(theme, StorageCodec.decodeTheme(encoded))
        }
    }

    @Test fun unsupported_formats_are_rejected_without_reinterpreting_defaults() {
        for (version in listOf(1, 3)) {
            val failure = assertThrows(StorageException::class.java) {
                StorageCodec.decodeTheme("""{"schemaVersion":$version}""")
            }
            assertEquals(StorageError.UnsupportedSchema, failure.category)
        }
        assertThrows(StorageException::class.java) {
            StorageCodec.decodeTheme("""{"schemaVersion":2,"readability":{}}""")
        }
        for (id in listOf("sans", "unknown", "system:bad", "system:" + "a".repeat(63))) {
            assertThrows(StorageException::class.java) {
                StorageCodec.decodeTheme("""{"schemaVersion":2,"typography":{"fontId":"$id"}}""")
            }
        }
    }
}
