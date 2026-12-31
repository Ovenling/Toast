package ing.ovenl.toast.text

import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.model.Typography
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[30,36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SystemFontResolverHostTest {
    private val resolver=FontResolver(ApplicationProvider.getApplicationContext())
    @Test fun platform_generics_support_every_requested_weight() {
        for(id in listOf("sans-serif","serif","monospace")) for(weight in listOf(100,399,400,537,700,900)) {
            assertTrue("$id $weight",resolver.resolve(Typography(fontId=id,weight=weight),"Toast 00427") is FontResolution.Ready)
        }
    }
    @Test fun unsupported_alias_does_not_resolve_to_a_current_face() {
        assertTrue(resolver.resolveForLayout(Typography(fontId="sans")) is FontResolution.Unavailable)
    }
    @Test fun proof_requires_the_current_font_identity() {
        val typography = Typography()
        val key = FontResolver.currentFontKey(typography)
        assertTrue(FontResolver.isCurrentKey(key, typography))
        assertFalse(FontResolver.isCurrentKey("sans", typography))
        assertFalse(FontResolver.isCurrentKey(key, typography.copy(weight = 400)))
    }
    @Test fun missing_font_from_an_os_update_uses_safe_sans_fallback() {
        val missing=Typography(fontId="system:"+"0".repeat(64))
        assertTrue(resolver.resolve(missing,"Saved text") is FontResolution.Ready)
        assertTrue(resolver.resolveForLayout(Typography(fontId="system:broken")) is FontResolution.Unavailable)
        assertTrue(resolver.resolveForLayout(Typography(fontId="not-a-known-legacy-font")) is FontResolution.Unavailable)
    }
}
