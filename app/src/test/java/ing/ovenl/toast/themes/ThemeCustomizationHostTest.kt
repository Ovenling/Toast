package ing.ovenl.toast.themes

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.*
import ing.ovenl.toast.data.*
import ing.ovenl.toast.editor.*
import ing.ovenl.toast.history.HistoryTestRepository
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.*
import ing.ovenl.toast.text.AndroidTextBoundaries
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Synthetic production-root journeys; host native graphics, not Android device evidence. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeCustomizationHostTest {
    @get:Rule val compose=createComposeRule()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val repository=HistoryTestRepository(emptyList())
    private val personal=ThemeEditorViewModelTest.Personal()
    private val drafts=object: DraftRepository {
        override val draft=MutableStateFlow<Draft?>(null)
        override suspend fun save(draft: Draft) { this.draft.value=draft }
        override suspend fun clear() { draft.value=null }
    }
    private val prefs=object: PreferencesRepository {
        override val preferences=MutableStateFlow(Preferences(historyNoticeSeen=true))
        override suspend fun update(transform:(Preferences)->Preferences) { preferences.value=transform(preferences.value) }
    }
    private val navigation=ToastNavigationState()
    private lateinit var editor: EditorViewModel
    private lateinit var themes: ThemeEditorViewModel
    private lateinit var activity: ComponentActivity
    private lateinit var view: android.view.View
    private var scale by mutableFloatStateOf(1f)
    @Before fun setup() {
        editor=EditorViewModel(drafts,prefs,repository,AndroidTextBoundaries(),scope)
        themes=ThemeEditorViewModel(personal,scope)
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,scale)) {
            activity=LocalActivity.current as ComponentActivity; view=LocalView.current
            ToastApp(InputPolicy(),AndroidTextBoundaries(),navigation,editor=editor,themes=themes)
        } }
    }
    @After fun stop() { scope.cancel() }
    private fun open() { compose.onNodeWithTag("browse-themes").performScrollTo().performClick(); compose.onNodeWithTag("themes-root").assertExists() }
    private fun customize() { compose.customizeSelectedTheme() }
    private fun select(name: String) {
        val preset=ThemeCatalog.presets.first {it.name==name}
        compose.revealThemeFilters()
        compose.onNodeWithTag("filter-${preset.family.name}").performScrollTo().performClick()
        compose.onNodeWithTag("theme-tile-${preset.id}").performScrollTo().performClick()
    }
    @Test fun restored_different_personal_snapshot_keeps_its_name_despite_previous_selection() {
        val first=PersonalTheme("first","Amber original",ThemeCatalog.classic.copy(textColor=0xFFFFAA55),1,1)
        val second=PersonalTheme("second","Blue current",ThemeCatalog.classic.copy(textColor=0xFF5588FF),2,2)
        compose.runOnIdle {personal.rows.value=listOf(first,second)}
        compose.runOnIdle {themes.select(second.snapshot,second.id);editor.onAction(EditorAction.ApplyTheme(first.snapshot))}
        compose.onNodeWithTag("browse-themes").assertTextContains("Amber original")
    }
    @Test fun customization_offers_only_cancel_or_save_without_apply() {
        open(); customize()
        compose.onNodeWithTag("theme-apply").assertDoesNotExist()
        compose.onNodeWithText("Apply").assertDoesNotExist()
        compose.onNodeWithTag("theme-save-personal").assertIsDisplayed().assertTextContains("Save")
        compose.onNodeWithTag("theme-cancel").assertIsDisplayed()
    }
    @Test fun saving_new_custom_theme_selects_committed_snapshot_and_returns_editor() {
        val value=TextFieldValue("Café",TextRange(1,4),TextRange(3,5))
        compose.runOnIdle { editor.onAction(EditorAction.Edit(value)) }
        open(); customize()
        compose.runOnIdle { themes.set("textColor",ControlValue.Color(0xFF123456)) }
        val working=themes.state.value.working
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-name").performTextInput("My blue")
        compose.onNodeWithTag("personal-save-confirm").performClick()
        compose.waitUntil { personal.rows.value.size==1 }
        compose.runOnIdle {
            assertEquals(Destination.Editor,navigation.destination)
            assertEquals(working,editor.state.value.draft.theme)
            assertEquals(value,editor.state.value.value)
            assertEquals(personal.rows.value.single().id,themes.state.value.selectedPersonalId)
            assertEquals(0,repository.showCalls)
        }
    }
    @Test fun customization_back_discards_changes_before_browser_apply_becomes_available() {
        open(); select("Taxi Yellow")
        val selected=themes.state.value.working
        val original=editor.state.value.draft.theme
        customize(); compose.runOnIdle { themes.set("textColor",ControlValue.Color(0xFF123456)) }
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle {
            assertEquals(Destination.Themes,navigation.destination)
            assertEquals("Back must not offer unsaved customization through browser Apply",selected,themes.state.value.working)
            assertEquals(original,editor.state.value.draft.theme)
        }
        compose.onNodeWithTag("theme-apply").performClick()
        assertEquals(selected,editor.state.value.draft.theme)
    }
    @Test fun failed_new_theme_save_keeps_editor_draft_and_retry_form_intact() {
        open(); customize()
        val original=editor.state.value.draft.theme
        compose.runOnIdle { themes.set("textColor",ControlValue.Color(0xFF123456)); personal.fail=true }
        val working=themes.state.value.working
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-name").performTextInput("Retry blue")
        compose.onNodeWithTag("personal-save-confirm").performClick()
        compose.runOnIdle {
            assertEquals(Destination.ThemeEditor,navigation.destination)
            assertEquals(original,editor.state.value.draft.theme)
            assertEquals(working,themes.state.value.working)
            assertTrue(personal.rows.value.isEmpty())
        }
        compose.onNodeWithTag("personal-name").assertTextContains("Retry blue")
        compose.onNodeWithTag("personal-save-confirm").assertIsEnabled()
        compose.runOnIdle { personal.fail=false }
        compose.onNodeWithTag("personal-save-confirm").performClick()
        compose.waitUntil { personal.rows.value.size==1 }
        compose.runOnIdle { assertEquals(Destination.Editor,navigation.destination); assertEquals(working,editor.state.value.draft.theme) }
    }
    @Test fun customization_cancel_and_naming_dialog_cancel_leave_the_existing_draft_untouched() {
        val value=TextFieldValue("Café",TextRange(1,4),TextRange(3,5))
        compose.runOnIdle { editor.onAction(EditorAction.Edit(value)) }
        val original=editor.state.value.draft.theme
        open(); customize(); compose.runOnIdle { themes.set("textColor",ControlValue.Color(0xFF123456)) }
        val working=themes.state.value.working
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-name").performTextInput("Not saved")
        compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(Destination.ThemeEditor,navigation.destination); assertEquals(working,themes.state.value.working)
        compose.onNodeWithTag("theme-cancel").performClick()
        assertEquals(Destination.Editor,navigation.destination); assertEquals(original,editor.state.value.draft.theme)
        assertEquals(value,editor.state.value.value); assertTrue(personal.rows.value.isEmpty())
    }
    @Test fun naming_keyboard_done_saves_new_theme_and_selects_it() {
        open(); customize(); compose.runOnIdle { themes.set("textColor",ControlValue.Color(0xFF123456)) }
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-save-confirm").assertIsNotEnabled()
        compose.onNodeWithTag("personal-name").performTextInput("Keyboard blue")
        compose.onNodeWithTag("personal-name").performImeAction()
        compose.waitUntil { navigation.destination==Destination.Editor }
        assertEquals("Keyboard blue",personal.rows.value.single().name)
        assertEquals(personal.rows.value.single().snapshot,editor.state.value.draft.theme)
    }
    @Test fun apply_changes_draft_not_history() {
        val value=TextFieldValue(" 00427\n\nCafé ",TextRange(3,5),TextRange(9,12))
        compose.runOnIdle { editor.onAction(EditorAction.Edit(value)) }; val old=editor.state.value.draft.theme
        open(); select("Taxi Yellow"); assertEquals(old,editor.state.value.draft.theme)
        compose.onNodeWithTag("theme-apply").performClick()
        assertEquals(ThemeCatalog.presets[12].snapshot,editor.state.value.draft.theme); assertEquals(value,editor.state.value.value)
        assertEquals(0,repository.showCalls); assertEquals(Destination.Editor,navigation.destination)
    }
    @Test fun cancel_and_back_preserve_selection_composition_and_working_copy_is_not_reused() {
        val value=TextFieldValue("Café",TextRange(5),TextRange(3,5)); compose.runOnIdle { editor.onAction(EditorAction.Edit(value)) }
        val original=editor.state.value.draft.theme
        open(); select("Snowfall"); compose.onNodeWithTag("theme-cancel").performClick()
        assertEquals(original,editor.state.value.draft.theme); assertEquals(value,editor.state.value.value)
        open(); assertEquals(original,themes.state.value.working); select("Taxi Yellow")
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(original,editor.state.value.draft.theme); assertEquals(value,editor.state.value.value)
    }
    @Test fun family_and_my_themes_filters_retain_still_tiles_without_search_or_all_tab() {
        open(); compose.onNodeWithTag("theme-search").assertDoesNotExist(); compose.revealThemeFilters(); compose.onNodeWithTag("filter-Christmas").performScrollTo().performClick()
        compose.onNodeWithTag("theme-tile-snowfall").performScrollTo().assertExists()
        compose.onNodeWithTag("theme-tile-snowfall").assertTextContains("Animated")
        compose.onNodeWithTag("theme-tile-warm-lights").assertTextContains("Animated")
        compose.revealThemeFilters(); compose.onNodeWithTag("filter-Halloween").performScrollTo().performClick()
        compose.onNodeWithTag("theme-tile-pumpkin-night").performScrollTo().assertExists(); screenshot("theme-browser-halloween.png")
        compose.onNodeWithTag("theme-tile-taxi-yellow").assertDoesNotExist()
        compose.onNodeWithTag("filter-all").assertDoesNotExist()
        compose.revealThemeFilters(); compose.onNodeWithTag("filter-mine").performScrollTo().performClick(); compose.onNodeWithText("No personal themes yet").assertExists()
    }
    @Test fun customization_numeric_hex_reset_undo_and_personal_save_copy_delete() {
        open(); customize()
        compose.openThemeNumber("layout.paddingDp")
        compose.onNodeWithTag("number-layout.paddingDp").performTextReplacement("64")
        compose.onNodeWithTag("number-apply-layout.paddingDp").performClick(); assertEquals(64,themes.state.value.working.layout.paddingDp)
        compose.onNodeWithTag("picker-textColor").performScrollTo().performClick()
        compose.onNodeWithTag("hex-textColor").performTextReplacement("bad")
        compose.onNodeWithTag("color-picker-confirm").performClick(); compose.onNode(hasText("Use #RGBA or #RRGGBBAA (alpha last), or 6 RGB digits") and hasAnyAncestor(isDialog())).assertExists()
        compose.onNodeWithTag("hex-textColor").performTextReplacement("#FFEEDD")
        compose.onNodeWithTag("color-picker-confirm").performClick(); assertEquals(0xFFFFEEDD,themes.state.value.working.textColor)
        compose.openThemeOptions(); compose.onNodeWithTag("theme-reset-section").performClick(); assertEquals(16,themes.state.value.working.layout.paddingDp)
        compose.openThemeOptions(); compose.onNodeWithTag("theme-undo").performClick(); assertEquals(64,themes.state.value.working.layout.paddingDp)
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-name").performTextInput("My amber")
        compose.onNodeWithTag("personal-save-confirm").performClick(); compose.waitUntil { navigation.destination==Destination.Editor }
        val original=personal.rows.value.single()
        open(); customize()
        compose.openThemeNumber("layout.paddingDp")
        compose.onNodeWithTag("number-layout.paddingDp").performTextReplacement("32")
        compose.onNodeWithTag("number-apply-layout.paddingDp").performClick()
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-mode-new").performClick()
        compose.onNodeWithTag("personal-name").performTextReplacement("New amber")
        compose.onNodeWithTag("personal-save-confirm").performClick(); compose.waitUntil { navigation.destination==Destination.Editor }
        val saved=personal.rows.value.first { it.id!=original.id }
        assertEquals(original,personal.rows.value.first { it.id==original.id }); assertEquals(32,saved.snapshot.layout.paddingDp)
        assertEquals(saved.snapshot,editor.state.value.draft.theme)
        open(); compose.onNodeWithTag("filter-mine").performScrollTo().performClick()
        compose.onNodeWithTag("theme-tile-${saved.id}").performScrollTo().assertTextContains("New amber")
        compose.openThemeMenu(saved.id); compose.onNodeWithTag("delete-personal-${saved.id}").performClick(); compose.onNodeWithTag("personal-delete-confirm").performClick()
        compose.openThemeMenu(original.id); compose.onNodeWithTag("delete-personal-${original.id}").performClick(); compose.onNodeWithTag("personal-delete-confirm").performClick()
        compose.onNodeWithTag("filter-Essentials").assertIsSelected()
        compose.onNodeWithTag("theme-tile-classic-white-on-black").assertExists(); assertEquals(0,repository.showCalls)
    }
    @Test fun saved_personal_reopen_edit_creates_new_theme_and_keeps_original_and_history() {
        open(); customize()
        compose.onNodeWithTag("picker-textColor").performScrollTo().performClick()
        compose.onNodeWithTag("hex-textColor").performTextReplacement("#123456")
        compose.onNodeWithTag("color-picker-confirm").performClick()
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-name").performTextInput("My blue")
        compose.onNodeWithTag("personal-save-confirm").performClick(); compose.waitUntil { navigation.destination==Destination.Editor }
        val saved=personal.rows.value.single(); val sign=SignSnapshot("Earlier sign",saved.snapshot)
        val historyRow=HistoryEntry("earlier",CanonicalSign.key(sign),sign,1,1,1,null)
        compose.runOnIdle { repository.active.value=listOf(historyRow) }
        assertEquals(saved.snapshot,editor.state.value.draft.theme)
        open(); compose.onAllNodesWithText("My blue").assertCountEquals(1); assertEquals(saved.id,themes.state.value.selectedPersonalId)
        customize()
        compose.openThemeNumber("layout.paddingDp")
        compose.onNodeWithTag("number-layout.paddingDp").performTextReplacement("35")
        compose.onNodeWithTag("number-apply-layout.paddingDp").performClick()
        assertTrue(themes.state.value.custom)
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-mode-new").performClick()
        compose.onNodeWithTag("personal-save-confirm").performClick()
        compose.waitUntil { navigation.destination==Destination.Editor }
        val copy=personal.rows.value.first { it.id!=saved.id }
        assertEquals(saved,personal.rows.value.first { it.id==saved.id }); assertEquals("My blue copy",copy.name)
        assertEquals(copy.snapshot,editor.state.value.draft.theme); assertEquals(copy.id,themes.state.value.selectedPersonalId)
        assertEquals(35,copy.snapshot.layout.paddingDp)
        assertEquals(listOf(historyRow),repository.active.value); assertEquals(0,repository.showCalls)
    }
    @Test fun large_font_keeps_preview_controls_and_save_reachable() {
        compose.runOnIdle { scale=2f; editor.onAction(EditorAction.Edit(TextFieldValue(" 00427\nAda "))) }
        open()
        try { compose.waitUntil(20000) { compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty() } }
        catch(error:ComposeTimeoutException) {
            File("build/reports/native-host/night-console/editor/theme-font2-timeout.txt").apply { parentFile!!.mkdirs() }.writeText(
                "destination=${navigation.destination}; input=${editor.state.value.value}; theme=${themes.state.value.working}\n"+compose.onRoot(useUnmergedTree=true).printToString())
            throw error
        }
        screenshot("themes-200-percent.png")
        customize()
        compose.expandThemeSpacing()
        compose.onNodeWithTag("slider-layout.paddingDp").performScrollTo().assertIsDisplayed()
        screenshot("theme-controls-200-percent.png")
        compose.onNodeWithTag("theme-save-personal").assertIsDisplayed(); compose.onNodeWithTag("theme-cancel").assertIsDisplayed()
    }
    @Test fun unknown_renderer_dialog_requires_confirmation_then_apply_and_can_cancel() {
        val stored=ThemeCatalog.classic.copy(rendererVersion=99)
        compose.runOnIdle { editor.onAction(EditorAction.ApplyTheme(stored)) }; open()
        compose.onNodeWithText("Use Classic instead?").assertIsDisplayed()
        compose.onNodeWithTag("recovery-keep").performClick(); assertEquals(stored,themes.state.value.working)
        compose.onNodeWithTag("theme-apply").assertIsNotEnabled(); compose.onNodeWithTag("theme-recover").performClick()
        compose.onNodeWithTag("recovery-confirm").performClick(); assertEquals(stored,editor.state.value.draft.theme)
        compose.onNodeWithTag("theme-cancel").performClick(); assertEquals(stored,editor.state.value.draft.theme)
    }
    @Test fun motion_customization_omits_diagnostics_panel_but_keeps_motion_controls() {
        open(); select("Snowfall")
        customize()
        compose.onNodeWithTag("theme-sections").assertIsDisplayed()
        compose.onNodeWithTag("section-Motion").performScrollTo().performClick()
        compose.onNodeWithTag("toggle-motion.enabled").performScrollTo().assertExists()
        compose.onNodeWithText("Animation diagnostics").assertDoesNotExist()
        compose.onNodeWithTag("animation-diagnostics").assertDoesNotExist()
        compose.onNodeWithTag("animation-diagnostics-report").assertDoesNotExist()
    }
    @Test fun customization_omits_geometry_explanation_but_keeps_controls() {
        open(); customize()
        compose.onNodeWithText("Values are bounded. Every change refits the whole message inside safe measured geometry; Show rechecks the actual screen.").assertDoesNotExist()
        compose.onNodeWithTag("theme-sections").assertExists()
    }
    @Test fun picker_and_slider_change_exact_values_without_low_contrast_prompt_or_repair_button() {
        open(); customize()
        compose.onNodeWithTag("picker-textColor").performScrollTo().performClick()
        compose.onNodeWithTag("color-sv-textColor").assertExists()
        compose.onNodeWithTag("color-hue-textColor").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(210f) }
        compose.onNodeWithTag("hex-textColor").performScrollTo().performTextReplacement("#123456FF")
        screenshotDialog("color-picker.png")
        compose.onNodeWithTag("color-picker-confirm").performClick(); assertEquals(0xFF123456,themes.state.value.working.textColor)
        compose.expandThemeSpacing()
        compose.onNodeWithTag("slider-layout.paddingDp").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(27f) }
        assertEquals(27,themes.state.value.working.layout.paddingDp)
        compose.onNodeWithTag("theme-sections").assertIsDisplayed(); compose.onNodeWithTag("section-Decorations").performScrollTo().performClick()
        compose.onNodeWithTag("toggle-readability.enabled").assertDoesNotExist()
        compose.onNodeWithTag("hex-readability.plateColor").assertDoesNotExist()
        compose.onNodeWithTag("slider-readability.plateOpacity").assertDoesNotExist()
        compose.onNodeWithTag("theme-repair").assertDoesNotExist()
        compose.onNodeWithText("Low contrast may hide your message. Protect readability adds a safe backing plate.").assertDoesNotExist()
    }
    @Test fun preview_pause_is_absent_and_back_discards_unsaved_motion_change() {
        open(); select("Snowfall")
        compose.onNodeWithTag("theme-pause").assertDoesNotExist()
        assertFalse(themes.state.value.paused); assertTrue(themes.state.value.working.motion.enabled)
        customize()
        compose.onNodeWithTag("theme-sections").assertIsDisplayed(); compose.onNodeWithTag("section-Motion").performScrollTo().performClick()
        compose.onNodeWithTag("toggle-motion.enabled").performScrollTo().performClick(); assertFalse(themes.state.value.working.motion.enabled)
        val working=themes.state.value.working
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(Destination.Themes,navigation.destination); assertNotEquals(working,themes.state.value.working)
        assertTrue(themes.state.value.working.motion.enabled)
        compose.onNodeWithTag("theme-apply").performClick(); assertTrue(editor.state.value.draft.theme.motion.enabled)
    }
    @Test fun continuous_stop_drags_preserve_unselected_colors_in_both_directions_with_five_stops_and_ties() {
        val cases=listOf(
            Triple(listOf(0f,.5f,1f),0,true),Triple(listOf(0f,.5f,1f),2,false),
            Triple(listOf(0f,.25f,.5f,.75f,1f),1,true),Triple(listOf(0f,.25f,.5f,.75f,1f),3,false),
            Triple(listOf(0f,.5f,.5f,.5f,1f),1,true),Triple(listOf(0f,.5f,.5f,.5f,1f),3,false))
        for((positions,index,right) in cases) {
            val stops=positions.mapIndexed { i,position -> GradientStop(position,0xFF000010L+i) }
            openGradient(stops)
            val id="layers[1].stops[$index].position"
            val slider=compose.onNodeWithTag("slider-$id").performScrollTo()
            val descriptor=ThemeControls.descriptors(themes.state.value.working).first { it.id==id }
            val fraction=(positions[index]-descriptor.minimum!!)/(descriptor.maximum!!-descriptor.minimum)
            // One pointer stays down across recomposition and successive movement events.
            slider.performTouchInput {
                // Semantics bounds include 10px of expanded touch target outside the padded content.
                // Start inside the actual track, not in that parent's clipped expansion.
                down(Offset(20f+(center.x*2-40f)*fraction,center.y))
                advanceEventTime(32); moveTo(Offset(center.x*2*(if(right) .7f else .3f),center.y))
            }
            compose.waitForIdle()
            assertNotEquals("A real pointer movement must reach the production setter",positions[index],(themes.state.value.working.layers[1] as LayerSpec.Gradient).stops[index].position)
            slider.performTouchInput { advanceEventTime(32); moveTo(Offset(if(right) center.x*2-1f else 1f,center.y)) }
            compose.waitForIdle()
            slider.performTouchInput { advanceEventTime(32); moveTo(Offset(if(right) center.x*2+12f else -12f,center.y)); up() }
            val actual=(themes.state.value.working.layers[1] as LayerSpec.Gradient).stops
            stops.indices.filter { it!=index }.forEach { i -> assertEquals("Touch drag must not change another color/position",stops[i],actual[i]) }
            assertEquals(stops[index].color,actual[index].color)
            assertEquals(if(right) positions.getOrElse(index+1) { 1f } else positions.getOrElse(index-1) { 0f },actual[index].position,.011f)
            compose.onNodeWithTag("theme-cancel").performClick()
        }
    }
    @Test fun tied_stop_with_no_room_has_disabled_slider_and_visible_crossing_policy() {
        val stops=listOf(0f,.5f,.5f,.5f,1f).mapIndexed { i,p -> GradientStop(p,0xFF000010L+i) }
        openGradient(stops)
        compose.onNodeWithTag("slider-layers[1].stops[2].position").performScrollTo().assertIsNotEnabled()
        compose.onAllNodesWithText("Stops keep their order. Move neighboring stops first to make room.").assertCountEquals(5)
        screenshot("fix-1/gradient-stop-boundary.png")
    }
    private fun openGradient(stops:List<GradientStop>) {
        open(); compose.runOnIdle { themes.select(ThemeCatalog.classic.copy(layers=ThemeCatalog.classic.layers+LayerSpec.Gradient(stops,90f,.5f,.5f,1f))) }
        customize()
        compose.onNodeWithTag("theme-sections").assertIsDisplayed(); compose.onNodeWithTag("section-Background").performScrollTo().performClick()
    }
    private fun screenshotDialog(name:String) { compose.runOnIdle {
        val root=org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        val bitmap=android.graphics.Bitmap.createBitmap(root.width,root.height,android.graphics.Bitmap.Config.ARGB_8888)
        root.draw(android.graphics.Canvas(bitmap)); val file=File("build/reports/native-host/task-8/$name"); file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }; bitmap.recycle()
    } }
    private fun screenshot(name: String) { compose.runOnIdle {
        val root=view.rootView; val bitmap=android.graphics.Bitmap.createBitmap(root.width,root.height,android.graphics.Bitmap.Config.ARGB_8888)
        root.draw(android.graphics.Canvas(bitmap)); val file=File("build/reports/native-host/task-8/$name"); file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }; bitmap.recycle()
    } }
}
