package ing.ovenl.toast.text

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class SystemFontReadiness(val ready:Boolean,val revision:Int)

/** Cold saved-device selections discover fonts off Main before native editing/thumbnail layout. */
@Composable
internal fun rememberSystemFontReadiness(fontId:String):SystemFontReadiness {
    val required=fontId.startsWith("system:")
    val revision=if(required) SystemFontCatalog.revision else 0
    val ready=!required || SystemFontCatalog.isLoaded
    LaunchedEffect(required,revision) {
        if(!ready) withContext(Dispatchers.IO) {
            try {SystemFontCatalog.ensureAttempted()} catch (cancelled:CancellationException) {throw cancelled}
            catch (_: Exception) { /* An attempted unavailable inventory uses the explicit safe fallback. */ }
        }
    }
    return SystemFontReadiness(ready,revision)
}
