package ing.ovenl.toast.data

import java.io.IOException
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class StorageDiagnosticsTest {
    @Test fun corrupt_serialized_payload_is_not_retained_in_surfaced_diagnostics() {
        val privateText = "PRIVATE_00427_THEME_NAME"
        try {
            StorageCodec.decodeSign("{\"message\":\"$privateText\",\"theme\":BROKEN}")
            fail("Must reject malformed serialization")
        } catch (error: StorageException) {
            assertEquals(StorageError.CorruptData, error.category)
            assertFalse(error.stackTraceToString().contains(privateText))
            assertNull(error.cause)
        }
    }
    @Test fun classified_io_failure_does_not_retain_payload_from_underlying_exception() {
        val privateText = "PRIVATE_00427_THEME_NAME"
        val error = storageFailure(IOException("ENOSPC: $privateText"), writing = true)
        assertEquals(StorageError.Full, error.category)
        assertFalse(error.stackTraceToString().contains(privateText))
        assertNull(error.cause)
    }
    @Test fun cancellation_is_propagated_without_wrapping() {
        val cancellation = CancellationException("cancel")
        try { storageFailure(cancellation, writing = true); fail("Must propagate cancellation") }
        catch (error: CancellationException) { assertSame(cancellation, error) }
    }
}
