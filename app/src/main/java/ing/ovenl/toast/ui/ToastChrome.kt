package ing.ovenl.toast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** App-owned chrome only. Saved sign recipes and Display's renderer retain their own colors. */
object ToastChrome {
    val Background=Color(0xFF0E161D)
    val Surface=Color(0xFF18232D)
    val Text=Color(0xFFF5F7FA)
    val Secondary=Color(0xFFC7DEFF)
    val Muted=Color(0xFF98A9BC)
    val Placeholder=Color(0xFF687184)
    val Primary=Color(0xFFD8EF83)
    val OnPrimary=Color(0xFF1E2911)
    val DisabledPrimary=Color(0xFF435033)
    val DisabledText=Color(0xFFA6AD99)
    val Coral=Color(0xFFFF9698)
    val Divider=Color(0xFF2E3D4A)
    val Outline=Color(0xFF586B7E)
}

@Composable
fun ToastChromeTheme(content:@Composable ()->Unit) {
    MaterialTheme(colorScheme=darkColorScheme(
        error=ToastChrome.Coral,onError=ToastChrome.Background,
        primary=ToastChrome.Primary,onPrimary=ToastChrome.OnPrimary,
        primaryContainer=ToastChrome.DisabledPrimary,onPrimaryContainer=ToastChrome.Text,
        secondary=ToastChrome.Secondary,onSecondary=ToastChrome.Background,
        secondaryContainer=ToastChrome.Primary,onSecondaryContainer=ToastChrome.OnPrimary,
        tertiary=ToastChrome.Secondary,onTertiary=ToastChrome.Background,
        tertiaryContainer=ToastChrome.Surface,onTertiaryContainer=ToastChrome.Text,
        background=ToastChrome.Background,onBackground=ToastChrome.Text,
        surface=ToastChrome.Background,onSurface=ToastChrome.Text,
        surfaceVariant=ToastChrome.Surface,onSurfaceVariant=ToastChrome.Muted,
        surfaceContainer=ToastChrome.Surface,surfaceContainerHigh=ToastChrome.Surface,
        surfaceContainerLow=ToastChrome.Surface,surfaceContainerLowest=ToastChrome.Background,
        surfaceContainerHighest=ToastChrome.Surface,surfaceBright=ToastChrome.Surface,surfaceDim=ToastChrome.Background,
        surfaceTint=ToastChrome.Primary,inverseSurface=ToastChrome.Text,inverseOnSurface=ToastChrome.Background,inversePrimary=ToastChrome.DisabledPrimary,
        outline=ToastChrome.Outline,outlineVariant=ToastChrome.Outline,
    ),content=content)
}
