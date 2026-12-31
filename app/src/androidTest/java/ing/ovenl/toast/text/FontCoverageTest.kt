package ing.ovenl.toast.text

import androidx.test.platform.app.InstrumentationRegistry
import ing.ovenl.toast.model.Typography
import org.junit.Assert.*
import org.junit.Test

class FontCoverageTest {
    private val resolver=FontResolver(InstrumentationRegistry.getInstrumentation().targetContext)
    @Test fun packaged_faces_resolve_only_real_regular_and_bold_weights() {
        for (font in listOf("sans-serif","serif")) for (weight in listOf(400,700))
            assertTrue(resolver.resolve(Typography(fontId=font,weight=weight),"Taxi 007") is FontResolution.Ready)
        assertTrue(resolver.resolve(Typography(weight=500),"Taxi") is FontResolution.Unavailable)
        assertTrue(resolver.resolve(Typography(fontId="unknown"),"Taxi") is FontResolution.Unavailable)
    }
    @Test fun ordinary_combining_cluster_is_not_misclassified_as_missing_ligature() {
        assertTrue(resolver.resolve(Typography(),"Cafe\u0301 A\u0308") is FontResolution.Ready)
    }
    @Test fun missing_scalar_blocks_admission() {
        assertTrue(resolver.resolve(Typography(),"Missing \uDBFF\uDFFF") is FontResolution.Unavailable)
    }
    @Test fun complex_scripts_are_attempted_without_a_language_blacklist() {
        for(text in listOf("नमस्ते","ไทย","مرحبا","שלום 007","東京駅","👩🏽‍🚀 🇬🇧")) {
            val result=resolver.resolve(Typography(),text)
            if(result is FontResolution.Unavailable) {
                assertTrue(result.coverageFailure)
                assertTrue(result.reason.contains("U+") || result.reason.contains("emoji") || result.reason.contains("flag"))
            } else assertTrue(result is FontResolution.Ready)
        }
    }
    @Test fun rgi_subdivision_forms_require_concrete_fallback_evidence() {
        // These are RGI forms, not a claim that this particular device supports them.
        for(tag in listOf("gbeng","gbsct","gbwls")) assertUnverifiedTag(tag)
    }
    @Test fun unsupported_california_tag_cannot_be_admitted_as_a_black_flag() {
        assertUnverifiedTag("usca")
    }
    private fun assertUnverifiedTag(tag: String) {
        val sequence=buildString {
            appendCodePoint(0x1F3F4)
            tag.forEach { appendCodePoint(0xE0000+it.code) }
            appendCodePoint(0xE007F)
        }
        val result=resolver.resolve(Typography(),sequence)
        assertTrue(result is FontResolution.Unavailable)
        result as FontResolution.Unavailable
        assertTrue(result.coverageFailure)
        assertTrue(result.reason.contains("tag-sequence"))
    }

}
