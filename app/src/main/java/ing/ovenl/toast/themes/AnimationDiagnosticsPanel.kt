package ing.ovenl.toast.themes

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ing.ovenl.toast.BuildConfig
import ing.ovenl.toast.ui.ToastChrome

/** Static capture, not a live HUD: reading diagnostics must never cause the tested surfaces to draw. */
@Composable
internal fun AnimationDiagnosticsPanel() {
    val report=remember { animationDiagnosticReport() }
    Column(Modifier.fillMaxWidth().background(ToastChrome.Background).padding(vertical=8.dp)
        .testTag("animation-diagnostics")) {
        Text("Animation diagnostics",style=MaterialTheme.typography.titleMedium)
        Text("Temporary test readout. Test the editor and Show for 5 seconds each, then return here.\nNo message text is recorded.",
            fontSize=12.sp,lineHeight=16.sp,color=ToastChrome.Secondary)
        Spacer(Modifier.height(8.dp))
        Text(report,fontFamily=FontFamily.Monospace,fontSize=12.sp,lineHeight=16.sp,
            modifier=Modifier.testTag("animation-diagnostics-report"))
        Text("Counts are captured when this section opens. Canvas draws do not prove screen presentation.",
            fontSize=11.sp,lineHeight=15.sp,color=ToastChrome.Secondary)
    }
}

internal fun animationDiagnosticReport():String = buildString {
    fun flag(value:Boolean?)=value?.toString() ?: "unknown"
    append("Toast ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · API ${Build.VERSION.SDK_INT}\n")
    append("${Build.MANUFACTURER} ${Build.MODEL}\n")
    for(surface in AnimationSurface.entries) {
        append("\n${surface.name}\n")
        val value=animationDiagnostics.snapshot(surface)
        if(value==null) { append("Not observed in this app run\n"); continue }
        append("Ticks asked/got/sent: ${value.requested}/${value.received}/${value.emitted}\n")
        append("Draws/advancing: ${value.draws}/${value.advancingDraws}\n")
        val drawn=value.drawNanos?.let { "${it/1_000_000}ms" } ?: "unknown"
        append("Sent ${value.emittedNanos/1_000_000}ms; drawn $drawn\n")
        append("Eligible ever: ${value.eligibleEver}; HW canvas: ${value.hardware?.toString() ?: "unknown"}\n")
        append("Last active/host: ${flag(value.active)}/${flag(value.hostActive)}\n")
        append("Motion/pause/failed: ${flag(value.enabled)}/${flag(value.paused)}/${flag(value.failed)}\n")
        append("Exception: ${value.failure ?: "none recorded"}\n")
    }
}
