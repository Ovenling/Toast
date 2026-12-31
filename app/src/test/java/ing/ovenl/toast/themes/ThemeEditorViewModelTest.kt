package ing.ovenl.toast.themes

import ing.ovenl.toast.data.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.CanonicalSign
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThemeEditorViewModelTest {
    class Personal: PersonalThemeRepository {
        val rows = MutableStateFlow<List<PersonalTheme>>(emptyList())
        var fail = false
        var readFailure = false
        var gate: CompletableDeferred<Unit>? = null
        var observationGate: CompletableDeferred<Unit>? = null
        var afterCommitGate: CompletableDeferred<Unit>? = null
        override fun observe(): Flow<List<PersonalTheme>> = flow { observationGate?.await(); if(readFailure) throw StorageException(StorageError.ReadFailure); emitAll(rows) }
        override suspend fun save(theme: PersonalTheme) { gate?.await(); if(fail) throw StorageException(StorageError.WriteFailure); rows.value = rows.value.filterNot { it.id==theme.id } + theme; afterCommitGate?.await() }
        override suspend fun update(expected: PersonalTheme, replacement: PersonalTheme): PersonalThemeUpdateResult {
            gate?.await(); if(fail) throw StorageException(StorageError.WriteFailure)
            val actual=rows.value.firstOrNull { it.id==expected.id } ?: return PersonalThemeUpdateResult.Missing
            if(actual!=expected) return PersonalThemeUpdateResult.Conflict
            rows.value=rows.value.filterNot { it.id==expected.id }+replacement
            afterCommitGate?.await()
            return PersonalThemeUpdateResult.Updated
        }
        override suspend fun delete(id: String) { if(fail) throw StorageException(StorageError.WriteFailure); rows.value = rows.value.filterNot { it.id==id } }
    }
    private fun TestScope.vm(repo: Personal = Personal()) = ThemeEditorViewModel(repo, backgroundScope, { 44L }, { "personal-1" })
    private fun bytes(theme: ThemeSnapshot) = CanonicalSign.encode(SignSnapshot(" 00427\n\nAda ", theme))
    @Test fun every_object_preset_reselects_fresh_without_mutating_the_catalog_or_saved_appearance() = runTest {
        val vm = vm()
        val objectPresets = ThemeCatalog.presets.filter { it.snapshot.layers.any { layer -> layer is LayerSpec.Motifs && layer.kind != "cobweb" } }
        assertEquals(setOf("pumpkin-night","friendly-ghosts","evergreen","snowfall","warm-lights", 
            "confetti","firework-glow","festival-lights","floating-bubbles","starfield"),
            ThemeCatalog.presets.take(31).filter { it.snapshot.layers.any { layer -> layer is LayerSpec.Motifs && layer.kind != "cobweb" } }.map { it.id }.toSet())
        for (preset in objectPresets) {
            val catalogBytes = bytes(preset.snapshot)
            vm.begin(preset.snapshot)
            repeat(3) {
                val previous = vm.apply()
                vm.select(preset.snapshot)
                val selected = vm.apply()
                assertNotEquals(preset.id, previous.seed, selected.seed)
                assertNotEquals(preset.snapshot.seed, selected.seed)
                assertTrue(selected.seed in 0L..16_777_215L)
                assertEquals(preset.snapshot, selected.copy(seed = preset.snapshot.seed))
                assertEquals(preset.name, vm.state.value.displayName)
                val restored = StorageCodec.decodeSign(StorageCodec.encode(SignSnapshot("00427", selected))).theme
                vm.begin(restored); vm.pause(true); vm.pause(false); vm.resetTheme()
                assertEquals(selected, vm.apply())
                vm.select(selected, "saved-${preset.id}")
                assertEquals(selected, vm.apply())
                vm.select(preset.snapshot, "saved-catalog-${preset.id}")
                assertEquals(preset.snapshot, vm.apply())
                val customized = selected.copy(textColor = selected.textColor xor 0xFFL)
                vm.select(customized)
                assertEquals(customized, vm.apply())
                assertNull(ThemeCatalog.nameOf(customized))
                assertEquals(catalogBytes, bytes(preset.snapshot))
            }
        }
    }
    @Test fun each_explicit_evergreen_selection_has_a_fresh_bounded_snapshot_seed() = runTest {
        val vm=vm(); val preset=ThemeCatalog.presets.first { it.id=="evergreen" }
        val catalogBytes=bytes(preset.snapshot)
        vm.begin(preset.snapshot)
        repeat(24) {
            val previous=vm.state.value.working
            vm.select(preset.snapshot)
            val selected=vm.state.value.working
            assertNotEquals("Selecting or reselecting Evergreen must refresh its tree layout",previous.seed,selected.seed)
            assertNotEquals(preset.snapshot.seed,selected.seed)
            assertTrue("The generated seed must remain editable without Float precision loss",selected.seed in 0L..16_777_215L)
            assertEquals(preset.snapshot,selected.copy(seed=preset.snapshot.seed))
            assertEquals(catalogBytes,bytes(preset.snapshot))
        }
    }
    @Test fun selected_evergreen_remains_named_through_apply_storage_and_reopening() = runTest {
        val vm=vm(); val preset=ThemeCatalog.presets.first { it.id=="evergreen" }
        vm.select(preset.snapshot)
        val selected=vm.state.value.working
        assertEquals("Evergreen",vm.state.value.displayName); assertFalse(vm.state.value.custom)
        val applied=vm.apply(); assertEquals(selected,applied)
        val sign=SignSnapshot(" 00427\n\nAda ",applied)
        val restored=StorageCodec.decodeSign(StorageCodec.encode(sign))
        assertEquals(sign,restored)
        vm.begin(restored.theme)
        assertEquals(selected,vm.state.value.working); assertEquals("Evergreen",vm.state.value.displayName)
        assertEquals(CanonicalSign.encode(sign),CanonicalSign.encode(restored))
    }
    @Test fun begin_read_pause_and_resets_keep_the_selected_evergreen_layout_stable() = runTest {
        val vm=vm(); val preset=ThemeCatalog.presets.first { it.id=="evergreen" }
        vm.select(preset.snapshot); val selected=vm.apply(); val savedBytes=bytes(selected)
        repeat(3) {
            vm.begin(selected); runCurrent(); vm.pause(true); vm.pause(false)
            assertEquals(savedBytes,bytes(vm.state.value.working))
            vm.set("textColor",ControlValue.Color(0xFF334455)); vm.resetTheme()
            assertEquals(savedBytes,bytes(vm.state.value.working))
            vm.set("seed",ControlValue.Number(83f)); vm.resetSection(ThemeSection.Background)
            assertEquals(savedBytes,bytes(vm.state.value.working))
        }
    }
    @Test fun cancelling_a_new_evergreen_selection_restores_the_original_seed_exactly() = runTest {
        val vm=vm(); val preset=ThemeCatalog.presets.first { it.id=="evergreen" }
        val original=preset.snapshot.copy(seed=739L)
        vm.begin(original); vm.select(preset.snapshot)
        assertNotEquals(original.seed,vm.apply().seed)
        assertEquals(original,vm.state.value.original)
        vm.cancel(); assertEquals(bytes(original),bytes(vm.state.value.working))
    }
    @Test fun personal_evergreen_selection_and_reselection_restore_the_saved_appearance() = runTest {
        val repo=Personal(); val vm=vm(repo); runCurrent()
        val catalog=ThemeCatalog.presets.first { it.id=="evergreen" }.snapshot
        for(snapshot in listOf(catalog,catalog.copy(seed=739L))) {
            vm.begin(snapshot); val saved=vm.savePersonal(null,"My forest")
            repeat(3) {
                vm.select(saved.snapshot,saved.id)
                assertEquals(bytes(snapshot),bytes(vm.state.value.working))
                assertEquals("My forest",vm.state.value.displayName)
                vm.begin(vm.apply())
                assertEquals(bytes(snapshot),bytes(vm.state.value.working))
                assertEquals(saved.id,vm.state.value.selectedPersonalId)
            }
        }
    }
    @Test fun selecting_other_catalog_and_custom_snapshots_does_not_randomize_them() = runTest {
        val vm=vm()
        for(preset in ThemeCatalog.presets.filterNot { it.snapshot.layers.any { layer -> layer is LayerSpec.Motifs && layer.kind != "cobweb" } }) {
            repeat(2) { vm.select(preset.snapshot); assertEquals(preset.snapshot,vm.state.value.working) }
        }
        val custom=ThemeCatalog.presets.first { it.id=="evergreen" }.snapshot.copy(textColor=0xFF334455)
        repeat(2) { vm.select(custom); assertEquals(custom,vm.state.value.working) }
    }
    @Test fun setting_an_unchanged_large_seed_preserves_its_exact_layout() = runTest {
        val vm=vm(); val evergreen=ThemeCatalog.presets.first { it.id=="evergreen" }.snapshot
        for(seed in listOf(0L,21L,5_000_001L,10_000_001L,16_777_003L,16_777_214L,16_777_215L)) {
            val snapshot=evergreen.copy(seed=seed)
            vm.begin(snapshot); vm.set("seed",vm.value("seed"))
            assertEquals("Setting the displayed integer seed must not move the trees: $seed",snapshot,vm.state.value.working)
        }
    }
    @Test fun every_preset_can_change_every_applicable_control() = runTest {
        val vm=vm()
        for(preset in ThemeCatalog.presets) for(control in ThemeControls.descriptors(preset.snapshot)) {
            vm.begin(preset.snapshot)
            val before=vm.value(control.id)
            val next=when(control.kind) {
                ControlKind.Color -> ControlValue.Color(if(before==ControlValue.Color(0xFF123456)) 0xFFABCDEF else 0xFF123456)
                ControlKind.Number -> ControlValue.Number(if(before==ControlValue.Number(control.minimum!!)) control.maximum!! else control.minimum)
                ControlKind.Choice -> ControlValue.Choice(control.choices.first { before!=ControlValue.Choice(it) })
                ControlKind.Toggle -> ControlValue.Toggle(before!=ControlValue.Toggle(true))
            }
            vm.set(control.id,next)
            assertNotEquals("${preset.id}: ${control.id}",bytes(preset.snapshot),bytes(vm.state.value.working))
            if(preset.snapshot.layers.any { it is LayerSpec.Motifs && it.kind != "cobweb" } && control.id=="seed") assertEquals(preset.name,vm.state.value.displayName)
            else assertTrue(vm.state.value.custom)
            assertEquals(preset.snapshot,ThemeCatalog.presets.first { it.id==preset.id }.snapshot)
        }
    }
    @Test fun cancel_keeps_original() = runTest {
        val vm=vm(); val original=ThemeCatalog.presets[20].snapshot; vm.begin(original)
        vm.select(ThemeCatalog.presets[4].snapshot); vm.set("textColor",ControlValue.Color(0xFF334455))
        assertNotEquals(bytes(original),bytes(vm.state.value.working)); vm.cancel()
        assertEquals(bytes(original),bytes(vm.state.value.working)); assertEquals(original,vm.state.value.original)
    }
    @Test fun personal_edit_does_not_mutate_snapshots() = runTest {
        val repo=Personal(); val vm=vm(repo); vm.begin(ThemeCatalog.presets[16].snapshot)
        val first=vm.savePersonal(null,"Autumn"); val history=SignSnapshot("saved",first.snapshot); val saved=bytes(history.theme)
        vm.set("textColor",ControlValue.Color(0xFFAABBCC)); val updated=vm.savePersonal(first.id,"New autumn")
        assertNotEquals(first.snapshot,updated.snapshot); assertEquals(saved,bytes(history.theme)); assertEquals(first.createdAt,updated.createdAt)
        vm.deletePersonal(first.id); assertTrue(repo.rows.value.isEmpty()); assertEquals(saved,bytes(history.theme))
    }
    @Test fun malformed_hex_and_blank_names_reject_without_mutation() = runTest {
        val repo=Personal(); val vm=vm(repo); vm.begin(ThemeCatalog.classic); val before=bytes(vm.state.value.working)
        for(hex in listOf("", "bad", "GG0011", "#12345", "#000000000", "-123456")) assertFalse(vm.setHex("textColor",hex))
        assertEquals(before,bytes(vm.state.value.working)); assertTrue(vm.setHex("textColor","#12aB34")); assertEquals(0xFF12AB34,vm.state.value.working.textColor)
        assertTrue(vm.setHex("textColor","12AB3480")); assertEquals(0x8012AB34,vm.state.value.working.textColor)
        assertTrue(runCatching { vm.savePersonal(null," \n ") }.isFailure); assertTrue(repo.rows.value.isEmpty())
    }
    @Test fun rgba_shorthand_expands_channels_and_retains_alpha_in_model_storage() = runTest {
        val vm=vm(); vm.begin(ThemeCatalog.classic)
        assertTrue(vm.setHex("textColor", "#1a38"))
        assertEquals(0x8811AA33L, vm.state.value.working.textColor)
        val stored=StorageCodec.decodeSign(StorageCodec.encode(SignSnapshot("RGBA",vm.apply())))
        assertEquals(0x8811AA33L, stored.theme.textColor)
    }
    @Test fun rgba_hex_preserves_the_opaque_base_layer_invariant() = runTest {
        val vm=vm(); vm.begin(ThemeCatalog.classic)
        assertTrue(vm.setHex("layers[0].color", "#12345680"))
        assertEquals(ControlValue.Color(0xFF123456L), vm.value("layers[0].color"))
    }
    @Test fun numeric_limits_quantize_and_nonfinite_is_rejected() = runTest {
        val vm=vm()
        for(preset in ThemeCatalog.presets) for(d in ThemeControls.descriptors(preset.snapshot).filter { it.kind==ControlKind.Number }) {
            vm.begin(preset.snapshot); vm.set(d.id,ControlValue.Number(-999999f)); assertEquals(d.id,ControlValue.Number(d.minimum!!),vm.value(d.id))
            vm.begin(preset.snapshot); vm.set(d.id,ControlValue.Number(99999999f)); assertEquals(d.id,ControlValue.Number(d.maximum!!),vm.value(d.id))
            val before=bytes(vm.state.value.working); vm.set(d.id,ControlValue.Number(Float.NaN)); assertEquals(before,bytes(vm.state.value.working))
        }
        vm.begin(ThemeCatalog.classic); vm.set("typography.letterSpacingEm",ControlValue.Number(.1234f)); assertEquals(.12f,vm.state.value.working.typography.letterSpacingEm,0f)
    }
    @Test fun non_quantized_gradient_neighbor_bounds_remain_exact_when_clamping() {
        val stops=listOf(0f,.425f,.5f,.575f,1f).mapIndexed { index,position -> GradientStop(position,0xFF000010L+index) }
        val original=ThemeCatalog.classic.copy(layers=ThemeCatalog.classic.layers+LayerSpec.Gradient(stops,90f,.5f,.5f,1f))
        val id="layers[1].stops[2].position"
        for((request,expected) in listOf(-1f to .425f,2f to .575f,.437f to .44f)) {
            val changed=ThemeControls.edited(original,id,ControlValue.Number(request))
            val actual=(changed.layers[1] as LayerSpec.Gradient).stops
            assertEquals(expected,actual[2].position,0f)
            for(index in stops.indices.filter { it!=2 }) assertEquals(stops[index],actual[index])
            StorageCodec.validate(changed)
        }
    }
    @Test fun repeated_gradient_position_events_keep_stop_order_and_unselected_colors_in_both_directions() {
        val cases=listOf(
            listOf(0f,.5f,1f) to 0, listOf(0f,.5f,1f) to 2,
            listOf(0f,.25f,.5f,.75f,1f) to 1, listOf(0f,.25f,.5f,.75f,1f) to 3,
            listOf(0f,.5f,.5f,.5f,1f) to 1, listOf(0f,.5f,.5f,.5f,1f) to 2,
            listOf(0f,.5f,.5f,.5f,1f) to 3)
        for((positions,index) in cases) {
            val initial=positions.mapIndexed { i,position -> GradientStop(position,0xFF000010L+i) }
            var theme=ThemeCatalog.classic.copy(layers=ThemeCatalog.classic.layers+LayerSpec.Gradient(initial,90f,.5f,.5f,1f))
            val id="layers[1].stops[$index].position"
            val min=positions.getOrElse(index-1) { 0f }; val max=positions.getOrElse(index+1) { 1f }
            for(request in listOf(.6f,.8f,1f,.4f,.2f,0f,.75f)) {
                theme=ThemeControls.edited(theme,id,ControlValue.Number(request))
                val stops=(theme.layers[1] as LayerSpec.Gradient).stops
                for(i in positions.indices) {
                    assertEquals("Selected stop must keep its index during repeated events",initial[i].color,stops[i].color)
                    assertEquals("No event may move an unselected stop",if(i==index) request.coerceIn(min,max) else initial[i].position,stops[i].position,.0001f)
                }
                StorageCodec.validate(theme)
            }
        }
    }
    @Test fun gradient_position_descriptors_expose_neighbor_bounds_including_locked_ties() {
        val gradient=LayerSpec.Gradient(listOf(GradientStop(0f,0xFF000001),GradientStop(.5f,0xFF000002),GradientStop(.5f,0xFF000003),GradientStop(.5f,0xFF000004),GradientStop(1f,0xFF000005)),90f,.5f,.5f,1f)
        val theme=ThemeCatalog.classic.copy(layers=ThemeCatalog.classic.layers+gradient)
        for(i in gradient.stops.indices) {
            val d=ThemeControls.descriptors(theme).first { it.id=="layers[1].stops[$i].position" }
            assertEquals(gradient.stops.getOrNull(i-1)?.position ?: 0f,d.minimum!!,0f)
            assertEquals(gradient.stops.getOrNull(i+1)?.position ?: 1f,d.maximum!!,0f)
        }
    }
    @Test fun gradients_have_two_to_five_sorted_stops_and_opaque_base() = runTest {
        val vm=vm(); vm.begin(ThemeCatalog.classic); vm.set("layers",ControlValue.Choice("gradient"))
        assertTrue(vm.state.value.working.layers[1] is LayerSpec.Gradient)
        for(count in listOf(5,2)) {
            vm.set("layers[1].stops",ControlValue.Choice(count.toString())); val layer=vm.state.value.working.layers[1] as LayerSpec.Gradient
            assertEquals(count,layer.stops.size); assertEquals(0f,layer.stops.first().position,0f); assertEquals(1f,layer.stops.last().position,0f)
        }
        vm.set("layers[1].stops[0].position",ControlValue.Number(1f)); assertTrue((vm.state.value.working.layers[1] as LayerSpec.Gradient).stops.zipWithNext().all { it.first.position<=it.second.position })
        vm.set("layers[0].color",ControlValue.Color(0x00123456)); assertEquals(0xFF123456,(vm.state.value.working.layers[0] as LayerSpec.Solid).color)
        repeat(12) { vm.set("layers",ControlValue.Choice("motifs")) }; assertEquals(8,vm.state.value.working.layers.size)
        vm.set("layers[1].type",ControlValue.Choice("pattern")); assertTrue(vm.state.value.working.layers[1] is LayerSpec.Pattern)
        vm.set("layers[1].type",ControlValue.Choice("remove")); assertEquals(7,vm.state.value.working.layers.size)
    }
    @Test fun resets_and_undo_restore_exact_working_copy() = runTest {
        val vm=vm(); val original=ThemeCatalog.presets[12].snapshot; vm.begin(original)
        vm.set("textColor",ControlValue.Color(0xFF123456)); vm.set("layout.borderWidthDp",ControlValue.Number(8f)); val changed=vm.state.value.working
        vm.resetSection(ThemeSection.Text); assertEquals(original.textColor,vm.state.value.working.textColor); assertEquals(8,vm.state.value.working.layout.borderWidthDp)
        vm.undoReset(); assertEquals(changed,vm.state.value.working); vm.resetTheme(); assertEquals(original,vm.state.value.working)
        vm.undoReset(); assertEquals(changed,vm.state.value.working); vm.undoReset(); assertEquals(changed,vm.state.value.working)
    }
    @Test fun removed_readability_control_cannot_change_saved_identity_and_pause_is_session_only() = runTest {
        val vm=vm(); vm.begin(ThemeCatalog.presets.first { it.id == "starfield" }.snapshot); val before=bytes(vm.state.value.working)
        vm.pause(true); assertTrue(vm.state.value.paused); assertEquals(before,bytes(vm.state.value.working))
        vm.set("readability.enabled",ControlValue.Toggle(true)); assertEquals(before,bytes(vm.state.value.working))
        assertEquals(ThemeEditError.Value,vm.state.value.error)
        vm.set("motion.enabled",ControlValue.Toggle(false)); assertFalse(vm.apply().motion.enabled)
    }
    @Test fun unknown_renderer_requires_deliberate_recovery_and_cancel_preserves_stored_original() = runTest {
        val vm=vm(); val unknown=ThemeCatalog.classic.copy(rendererVersion=99); vm.begin(unknown)
        assertFalse(vm.state.value.supported); vm.set("textColor",ControlValue.Color(0xFF445566)); assertEquals(unknown,vm.state.value.working)
        assertTrue(runCatching { vm.apply() }.isFailure); vm.recoverClassic(); assertEquals(ThemeCatalog.classic,vm.state.value.working)
        assertEquals(unknown,vm.state.value.original); vm.cancel(); assertEquals(bytes(unknown),bytes(vm.state.value.working))
    }
    @Test fun stored_weights_accept_exact_integer_edits_and_survive_a_family_change() = runTest {
        val vm=vm(); val stored=ThemeCatalog.classic.copy(typography=Typography(weight=600)); vm.begin(stored)
        assertEquals(600,vm.state.value.working.typography.weight)
        vm.set("typography.weight",ControlValue.Number(537f)); assertEquals(537,vm.state.value.working.typography.weight)
        vm.set("typography.fontId",ControlValue.Choice("serif")); assertEquals(537,vm.state.value.working.typography.weight)
    }
    @Test fun reselecting_structural_choices_preserves_exact_custom_parameters() = runTest {
        val vm=vm()
        val gradient=LayerSpec.Gradient(listOf(GradientStop(.2f,0xFF123456),GradientStop(.8f,0xFFABCDEF)),37f,.2f,.7f,2.5f)
        val original=ThemeCatalog.classic.copy(layers=ThemeCatalog.classic.layers+gradient)
        for((id,value) in listOf("layers[1].type" to "gradient","layers[1].stops" to "2")) {
            vm.begin(original); vm.set(id,ControlValue.Choice(value))
            assertEquals("Reselecting the current structure must not reset its custom parameters: $id",bytes(original),bytes(vm.state.value.working))
        }
    }
    @Test fun section_reset_preserves_interleaved_layer_order() = runTest {
        val vm=vm()
        val motif=ThemeCatalog.presets[16].snapshot.layers[1]
        val original=ThemeCatalog.classic.copy(layers=ThemeCatalog.classic.layers+motif+LayerSpec.Solid(0xFFABCDEF,.25f))
        for((section,id) in listOf(ThemeSection.Background to "layers[2].color",ThemeSection.Decorations to "layers[1].color")) {
            vm.begin(original); vm.set(id,ControlValue.Color(0xFF123456)); vm.resetSection(section)
            assertEquals("Reset section must not reorder unrelated layers",original,vm.state.value.working)
        }
    }
    @Test fun section_reset_at_capacity_never_discards_layers_from_the_other_section() = runTest {
        val vm=vm()
        val base=ThemeCatalog.classic.layers.first()
        val gradient=(ThemeCatalog.presets[4].snapshot.layers[1] as LayerSpec.Gradient)
        val motif=(ThemeCatalog.presets[16].snapshot.layers[1] as LayerSpec.Motifs)
        for(section in listOf(ThemeSection.Background,ThemeSection.Decorations)) {
            val initial=ThemeCatalog.classic.copy(layers=listOf(base)+List(7) { if(section==ThemeSection.Background) gradient else motif })
            vm.begin(initial)
            repeat(7) { vm.set("layers[1].type",ControlValue.Choice("remove")) }
            repeat(7) { vm.set("layers",ControlValue.Choice(if(section==ThemeSection.Background) "motifs" else "gradient")) }
            val before=vm.state.value.working
            vm.resetSection(section)
            assertEquals("A section reset cannot silently drop the other section at capacity",before,vm.state.value.working)
            assertEquals(ThemeEditError.LayerLimit,vm.state.value.error); assertFalse(vm.state.value.canUndo)
        }
    }
    @Test fun reopening_applied_personal_theme_retains_name_and_updates_only_that_row() = runTest {
        val repo=Personal(); val vm=vm(repo); runCurrent()
        vm.begin(ThemeCatalog.classic); vm.set("textColor",ControlValue.Color(0xFF123456))
        val saved=vm.savePersonal(null,"My blue"); val snapshot=vm.apply(); vm.begin(snapshot)
        assertEquals(saved.id,vm.state.value.selectedPersonalId); assertEquals("My blue",vm.state.value.displayName)
        vm.set("layout.paddingDp",ControlValue.Number(29f)); assertTrue(vm.state.value.custom)
        assertEquals(saved.id,vm.state.value.selectedPersonalId)
        val updated=vm.savePersonal(vm.state.value.selectedPersonalId,"Updated blue")
        assertEquals(saved.id,updated.id); assertEquals(1,repo.rows.value.size)
        assertEquals(snapshot,saved.snapshot); assertEquals(16,snapshot.layout.paddingDp); assertEquals(29,updated.snapshot.layout.paddingDp)
    }
    @Test fun delayed_first_personal_observation_matches_starting_snapshot_without_erasing_working_edits() = runTest {
        val repo=Personal(); repo.observationGate=CompletableDeferred()
        val initial=ThemeCatalog.classic.copy(textColor=0xFF123456)
        val saved=PersonalTheme("saved","My blue",initial,1,1); repo.rows.value=listOf(saved)
        val vm=vm(repo); vm.begin(initial); vm.set("layout.paddingDp",ControlValue.Number(31f)); runCurrent()
        assertNull(vm.state.value.selectedPersonalId); val edited=vm.state.value.working
        repo.observationGate!!.complete(Unit); runCurrent()
        assertEquals(saved.id,vm.state.value.selectedPersonalId); assertEquals(edited,vm.state.value.working)
        assertEquals(initial,vm.state.value.original); assertTrue(vm.state.value.custom)
        vm.savePersonal(vm.state.value.selectedPersonalId,"Updated"); assertEquals(1,repo.rows.value.size)
        assertEquals(31,repo.rows.value.single().snapshot.layout.paddingDp)
    }
    @Test fun first_successful_personal_observation_after_retry_can_identify_the_open_transaction() = runTest {
        val repo=Personal(); repo.readFailure=true; val vm=vm(repo); runCurrent()
        val snapshot=ThemeCatalog.classic.copy(textColor=0xFF123456)
        vm.begin(snapshot); vm.set("layout.paddingDp",ControlValue.Number(30f))
        repo.rows.value=listOf(PersonalTheme("saved","My blue",snapshot,1,1)); repo.readFailure=false
        vm.retry(); runCurrent()
        assertEquals("saved",vm.state.value.selectedPersonalId); assertEquals(30,vm.state.value.working.layout.paddingDp)
        assertEquals(snapshot,vm.state.value.original)
    }
    @Test fun ambiguous_snapshot_matches_have_no_target_and_explicit_selection_keeps_priority() = runTest {
        val repo=Personal(); val snapshot=ThemeCatalog.classic.copy(textColor=0xFF123456)
        val a=PersonalTheme("a","Alpha",snapshot,1,1); val z=PersonalTheme("z","Zeta",snapshot,2,99)
        repo.rows.value=listOf(z,a); val vm=vm(repo); runCurrent(); vm.begin(snapshot)
        assertNull(vm.state.value.selectedPersonalId)
        repo.rows.value=listOf(a,z); runCurrent(); assertNull(vm.state.value.selectedPersonalId)
        vm.select(snapshot,"z"); vm.begin(vm.apply()); assertEquals("z",vm.state.value.selectedPersonalId)
        vm.set("layout.paddingDp",ControlValue.Number(33f)); repo.rows.value=listOf(z,a); runCurrent()
        assertEquals("z",vm.state.value.selectedPersonalId); assertTrue(vm.state.value.custom)
        vm.savePersonal(vm.state.value.selectedPersonalId,"Updated Zeta")
        assertEquals(a,repo.rows.value.first { it.id=="a" }); assertEquals(2,repo.rows.value.size)
        val fresh=vm(repo); runCurrent(); fresh.begin(snapshot); assertEquals("a",fresh.state.value.selectedPersonalId)
    }
    @Test fun late_personal_lookup_cannot_retarget_an_explicit_new_selection() = runTest {
        val repo=Personal(); repo.observationGate=CompletableDeferred()
        val snapshot=ThemeCatalog.classic.copy(textColor=0xFF123456)
        repo.rows.value=listOf(PersonalTheme("a","Alpha",snapshot,1,1))
        val vm=vm(repo); vm.begin(snapshot); runCurrent(); vm.select(ThemeCatalog.classic)
        repo.observationGate!!.complete(Unit); runCurrent()
        assertNull(vm.state.value.selectedPersonalId); assertEquals(ThemeCatalog.classic,vm.state.value.working)
    }
    @Test fun personal_labels_follow_saved_content_not_mutable_identity() = runTest {
        val vm=vm(); vm.begin(ThemeCatalog.classic); vm.set("textColor",ControlValue.Color(0xFF123456))
        assertTrue(vm.state.value.custom); val saved=vm.savePersonal(null,"My blue")
        assertFalse("A saved personal appearance is named, not an unsaved Custom",vm.state.value.custom)
        vm.set("textColor",ControlValue.Color(0xFF654321)); assertTrue(vm.state.value.custom)
        vm.select(saved.snapshot,saved.id); assertFalse(vm.state.value.custom)
    }
    @Test fun cancel_preserves_original_personal_identity_when_duplicate_snapshots_have_different_names() = runTest {
        val repo=Personal(); val snapshot=ThemeCatalog.classic.copy(textColor=0xFF123456)
        repo.rows.value=listOf(PersonalTheme("a","Alpha",snapshot,1,1),PersonalTheme("z","Zeta",snapshot,2,2))
        val vm=vm(repo); runCurrent(); vm.select(snapshot,"z"); vm.begin(snapshot)
        vm.select(ThemeCatalog.classic); vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF654321)); vm.cancel()
        assertEquals(snapshot,vm.state.value.working); assertEquals("z",vm.state.value.selectedPersonalId)
        assertEquals("Zeta",vm.state.value.displayName)
    }
    @Test fun new_theme_save_completion_survives_caller_cancellation_and_is_consumed_once() = runTest {
        val repo=Personal(); val vm=vm(repo); runCurrent()
        vm.begin(ThemeCatalog.classic); vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF123456))
        repo.gate=CompletableDeferred()
        val caller=launch { vm.savePersonal(null,"Saved blue",selectForEditor=true) }; runCurrent()
        caller.cancelAndJoin(); repo.gate!!.complete(Unit); runCurrent()
        val saved=repo.rows.value.single()
        assertEquals(saved,vm.state.value.savedForEditor); assertEquals(saved.id,vm.state.value.selectedPersonalId)
        assertFalse(vm.state.value.saving)
        assertNull(vm.consumeSavedForEditor("wrong-id")); assertEquals(saved,vm.state.value.savedForEditor)
        assertEquals(saved,vm.consumeSavedForEditor(saved.id)); assertNull(vm.state.value.savedForEditor)
        assertNull(vm.consumeSavedForEditor(saved.id))
    }
    @Test fun queued_save_completion_cannot_be_consumed_after_the_user_cancels() = runTest {
        val vm=vm(); vm.begin(ThemeCatalog.classic); vm.beginCustomization()
        val saved=vm.savePersonal(null,"Saved",selectForEditor=true)
        assertEquals(saved,vm.state.value.savedForEditor)
        vm.cancel()
        assertNull(vm.consumeSavedForEditor(saved.id))
    }
    @Test fun late_saved_theme_cannot_apply_after_cancel_back_or_new_browser_selection() = runTest {
        for(exit in listOf("cancel","back","select","reopen")) {
            val repo=Personal(); val vm=vm(repo); runCurrent()
            vm.begin(ThemeCatalog.classic); vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF123456))
            repo.gate=CompletableDeferred()
            val caller=launch { vm.savePersonal(null,"Saved before $exit",selectForEditor=true) }; runCurrent()
            when(exit) {
                "cancel" -> vm.cancel()
                "back" -> vm.discardCustomization()
                "select" -> vm.select(ThemeCatalog.presets[4].snapshot)
                "reopen" -> { vm.cancel(); vm.begin(ThemeCatalog.presets[4].snapshot) }
            }
            val current=vm.state.value.working
            repo.gate!!.complete(Unit); caller.join(); runCurrent()
            assertEquals("A deliberate Save may finish after leaving",1,repo.rows.value.size)
            assertNull("$exit must invalidate the navigation completion",vm.state.value.savedForEditor)
            assertEquals(current,vm.state.value.working)
            assertNull(vm.state.value.selectedPersonalId)
        }
    }
    @Test fun back_from_customization_restores_exact_randomized_browser_selection_and_personal_identity() = runTest {
        val repo=Personal(); val vm=vm(repo); runCurrent()
        vm.begin(ThemeCatalog.classic)
        vm.select(ThemeCatalog.presets.first { it.id=="evergreen" }.snapshot)
        val selected=vm.state.value.working
        vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF123456)); vm.discardCustomization()
        assertEquals(selected,vm.state.value.working)
        val saved=vm.savePersonal(null,"Evergreen saved")
        vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF654321)); vm.discardCustomization()
        assertEquals(saved.snapshot,vm.state.value.working); assertEquals(saved.id,vm.state.value.selectedPersonalId)
        vm.beginCustomization(); vm.recoverClassic(); vm.discardCustomization()
        vm.beginCustomization(); vm.set("layout.paddingDp",ControlValue.Number(31f)); vm.resetTheme()
        assertEquals("Discard must also restore the next customization reset baseline",saved.snapshot,vm.state.value.working)
    }
    @Test fun failed_save_and_interrupted_save_do_not_claim_or_change_new_selection() = runTest {
        val repo=Personal(); val vm=vm(repo); vm.begin(ThemeCatalog.classic); repo.fail=true
        assertTrue(runCatching { vm.savePersonal(null,"Fail") }.isFailure); assertNull(vm.state.value.selectedPersonalId)
        repo.fail=false; repo.gate=CompletableDeferred(); val job=launch { vm.savePersonal(null,"Old") }; runCurrent()
        vm.cancel(); vm.begin(ThemeCatalog.presets.first { it.id == "starfield" }.snapshot); repo.gate!!.complete(Unit); job.join()
        assertEquals(ThemeCatalog.presets.first { it.id == "starfield" }.snapshot,vm.state.value.working); assertNull(vm.state.value.selectedPersonalId)
    }
    @Test fun customization_update_preserves_exact_deliberate_id_creation_time_and_snapshots() = runTest {
        val repo=Personal(); val source=PersonalTheme("chosen","Same name",ThemeCatalog.classic,3,4)
        val other=source.copy(id="other",createdAt=8,updatedAt=9)
        repo.rows.value=listOf(other,source); val vm=vm(repo); runCurrent()
        vm.select(source.snapshot,source.id); vm.beginCustomization()
        val history=SignSnapshot("History",source.snapshot); val favorite=SignSnapshot("Favorite",source.snapshot)
        vm.set("textColor",ControlValue.Color(0xFF123456))
        val saved=vm.savePersonal(source.id,"  Renamed  ",selectForEditor=true)
        assertEquals(source.id,saved.id); assertEquals("Renamed",saved.name); assertEquals(source.createdAt,saved.createdAt)
        assertEquals(2,repo.rows.value.size); assertEquals(other,repo.rows.value.single { it.id==other.id })
        assertEquals(saved,vm.state.value.savedForEditor); assertEquals(source.snapshot,history.theme); assertEquals(source.snapshot,favorite.theme)
    }
    @Test fun customization_source_name_does_not_change_when_original_row_is_renamed_elsewhere() = runTest {
        val repo=Personal(); val source=PersonalTheme("source","Original name",ThemeCatalog.classic,3,4)
        repo.rows.value=listOf(source); val vm=vm(repo); runCurrent()
        vm.select(source.snapshot,source.id); vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF123456))
        repo.rows.value=listOf(source.copy(name="Changed elsewhere",updatedAt=5)); runCurrent()
        assertEquals("Original name",vm.state.value.customizationDisplayName)
    }
    @Test fun customization_update_rejects_changed_original_without_overwriting_or_losing_edits() = runTest {
        val repo=Personal(); val source=PersonalTheme("source","Original",ThemeCatalog.classic,3,4)
        repo.rows.value=listOf(source); val vm=vm(repo); runCurrent()
        vm.select(source.snapshot,source.id); vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF123456))
        val edited=vm.state.value.working; val replacement=source.copy(name="Changed elsewhere",updatedAt=5)
        repo.rows.value=listOf(replacement); runCurrent()
        assertTrue(runCatching { vm.savePersonal(source.id,"Updated",selectForEditor=true) }.isFailure)
        assertEquals("Conflict",vm.state.value.error?.name); assertEquals(listOf(replacement),repo.rows.value)
        assertEquals(edited,vm.state.value.working); assertNull(vm.state.value.savedForEditor); assertFalse(vm.state.value.saving)
        val copy=vm.savePersonal(null,"Original copy",selectForEditor=true)
        assertNotEquals(source.id,copy.id); assertEquals(edited,copy.snapshot); assertEquals(2,repo.rows.value.size)
    }
    @Test fun customization_update_rejects_deleted_original_and_can_save_new_copy() = runTest {
        val repo=Personal(); val source=PersonalTheme("source","Original",ThemeCatalog.classic,3,4)
        repo.rows.value=listOf(source); val vm=vm(repo); runCurrent()
        vm.select(source.snapshot,source.id); vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF123456))
        repo.rows.value=emptyList(); runCurrent(); val edited=vm.state.value.working
        assertTrue(runCatching { vm.savePersonal(source.id,"Updated",selectForEditor=true) }.isFailure)
        assertEquals("Missing",vm.state.value.error?.name); assertTrue(repo.rows.value.isEmpty()); assertEquals(edited,vm.state.value.working)
        val copy=vm.savePersonal(null,"Original copy",selectForEditor=true)
        assertNotEquals(source.id,copy.id); assertEquals(edited,copy.snapshot); assertEquals(1,repo.rows.value.size)
    }
    @Test fun delayed_initial_lookup_captures_customization_target_and_cancel_restores_its_identity() = runTest {
        val repo=Personal(); repo.observationGate=CompletableDeferred()
        val snapshot=ThemeCatalog.classic.copy(textColor=0xFF123456); val source=PersonalTheme("source","Blue source",snapshot,3,4)
        repo.rows.value=listOf(source); val vm=vm(repo)
        vm.begin(snapshot); vm.beginCustomization(); vm.set("layout.paddingDp",ControlValue.Number(31f)); runCurrent()
        repo.observationGate!!.complete(Unit); runCurrent()
        assertEquals(source.id,vm.state.value.selectedPersonalId); assertEquals(source.name,vm.state.value.customizationDisplayName)
        vm.discardCustomization()
        assertEquals(source.id,vm.state.value.selectedPersonalId); assertEquals(source.snapshot,vm.state.value.working)
        vm.beginCustomization(); vm.set("layout.paddingDp",ControlValue.Number(30f))
        val updated=vm.savePersonal(source.id,source.name,selectForEditor=true)
        assertEquals(source.id,updated.id); assertEquals(1,repo.rows.value.size)
    }
    @Test fun update_completion_survives_caller_cancellation_without_inserting_copy() = runTest {
        val repo=Personal(); val source=PersonalTheme("source","Original",ThemeCatalog.classic,3,4)
        repo.rows.value=listOf(source); val vm=vm(repo); runCurrent()
        vm.select(source.snapshot,source.id); vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF123456))
        repo.gate=CompletableDeferred()
        val caller=launch { vm.savePersonal(source.id,"Updated",selectForEditor=true) }; runCurrent()
        assertTrue(vm.state.value.saving); caller.cancelAndJoin(); repo.gate!!.complete(Unit); runCurrent()
        val saved=repo.rows.value.single(); assertEquals(source.id,saved.id); assertEquals("Updated",saved.name)
        assertEquals(saved,vm.state.value.savedForEditor); assertFalse(vm.state.value.saving)
    }
    @Test fun editing_away_and_back_during_save_does_not_apply_stale_completion() = runTest {
        val repo=Personal(); val vm=vm(repo); runCurrent()
        vm.begin(ThemeCatalog.classic); vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF123456))
        repo.gate=CompletableDeferred()
        val caller=launch { vm.savePersonal(null,"Blue",selectForEditor=true) }; runCurrent()
        vm.set("textColor",ControlValue.Color(0xFF654321)); vm.set("textColor",ControlValue.Color(0xFF123456))
        repo.gate!!.complete(Unit); caller.join(); runCurrent()
        assertEquals(1,repo.rows.value.size); assertNull(vm.state.value.savedForEditor); assertNull(vm.state.value.selectedPersonalId)
        assertFalse(vm.state.value.saving)
    }
    @Test fun newer_edit_invalidates_queued_completion_before_it_is_consumed() = runTest {
        val vm=vm(); vm.begin(ThemeCatalog.classic); vm.beginCustomization()
        val saved=vm.savePersonal(null,"Original",selectForEditor=true)
        vm.set("textColor",ControlValue.Color(0xFF123456))
        assertNull(vm.consumeSavedForEditor(saved.id))
    }
    @Test fun concurrent_save_calls_do_not_create_two_copies() = runTest {
        val repo=Personal(); var ids=0
        val vm=ThemeEditorViewModel(repo,backgroundScope,{44L},{"new-${++ids}"}); runCurrent()
        vm.begin(ThemeCatalog.classic); vm.beginCustomization(); repo.gate=CompletableDeferred()
        val first=launch { vm.savePersonal(null,"First",selectForEditor=true) }; runCurrent()
        assertTrue(runCatching { vm.savePersonal(null,"Second",selectForEditor=true) }.isFailure)
        repo.gate!!.complete(Unit); first.join(); runCurrent()
        assertEquals(1,repo.rows.value.size); assertEquals("First",repo.rows.value.single().name)
    }

    @Test fun copy_name_suggestion_trims_and_skips_occupied_case_insensitive_suffixes() {
        val source=PersonalTheme("source","Aurora",ThemeCatalog.classic,1,1)
        assertEquals("Aurora copy",availablePersonalCopyName("  Aurora  ",listOf(source)))
        val occupied=listOf(source,source.copy(id="copy",name="AURORA COPY"),source.copy(id="copy2",name=" Aurora copy 2 "))
        assertEquals("Aurora copy 3",availablePersonalCopyName("Aurora",occupied))
        assertEquals("Aurora copy 2",availablePersonalCopyName("Aurora",occupied.filterNot { it.id=="copy2" }))
        assertTrue(runCatching { availablePersonalCopyName("  ",emptyList()) }.isFailure)
    }
    @Test fun repeated_identical_copy_save_before_completion_consumption_returns_one_row() = runTest {
        val repo=Personal(); var ids=0
        val vm=ThemeEditorViewModel(repo,backgroundScope,{44L},{"copy-${++ids}"}); runCurrent()
        vm.begin(ThemeCatalog.classic); vm.beginCustomization()
        val first=vm.savePersonal(null,"A copy",selectForEditor=true)
        val repeated=vm.savePersonal(null," A copy ",selectForEditor=true)
        assertEquals(first,repeated); assertEquals(listOf(first),repo.rows.value)
    }
    @Test fun deleted_deliberate_source_is_not_retargeted_to_an_identical_remaining_theme() = runTest {
        val repo=Personal(); val source=PersonalTheme("z","Source",ThemeCatalog.classic,3,4)
        val other=source.copy(id="a",name="Other")
        repo.rows.value=listOf(source,other); val vm=vm(repo); runCurrent()
        vm.select(source.snapshot,source.id); vm.begin(source.snapshot)
        repo.rows.value=listOf(other); runCurrent()
        vm.begin(source.snapshot); vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF123456))
        assertEquals(source,vm.state.value.customizationTarget)
        assertEquals(source.id,vm.state.value.customizationPersonalId); assertEquals(source.name,vm.state.value.customizationName)
        assertTrue(runCatching { vm.savePersonal(source.id,"Updated",selectForEditor=true) }.isFailure)
        assertEquals(ThemeEditError.Missing,vm.state.value.error); assertEquals(listOf(other),repo.rows.value)
        vm.discardCustomization(); assertEquals(source.id,vm.state.value.selectedPersonalId)
    }
    @Test fun explicit_source_lookup_never_falls_back_to_an_identical_different_id() = runTest {
        val repo=Personal(); repo.observationGate=CompletableDeferred()
        val other=PersonalTheme("other","Other",ThemeCatalog.classic,3,4)
        repo.rows.value=listOf(other); val vm=vm(repo)
        vm.select(other.snapshot,"missing"); vm.beginCustomization(); runCurrent()
        repo.observationGate!!.complete(Unit); runCurrent()
        assertEquals("missing",vm.state.value.selectedPersonalId); assertNull(vm.state.value.customizationTarget)
        assertTrue(runCatching { vm.savePersonal("missing","Edited",selectForEditor=true) }.isFailure)
        assertEquals(ThemeEditError.Missing,vm.state.value.error); assertEquals(listOf(other),repo.rows.value)
    }
    @Test fun row_deleted_while_update_is_waiting_remains_deleted_and_edits_remain_available() = runTest {
        val repo=Personal(); val source=PersonalTheme("source","Source",ThemeCatalog.classic,3,4)
        repo.rows.value=listOf(source); val vm=vm(repo); runCurrent()
        vm.select(source.snapshot,source.id); vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF123456))
        val edited=vm.state.value.working; repo.gate=CompletableDeferred()
        val result=async { runCatching { vm.savePersonal(source.id,"Edited",selectForEditor=true) } }; runCurrent()
        repo.rows.value=emptyList(); runCurrent(); repo.gate!!.complete(Unit); runCurrent()
        assertTrue(result.await().isFailure); assertTrue(repo.rows.value.isEmpty())
        assertEquals(source,vm.state.value.customizationTarget); assertEquals(edited,vm.state.value.working)
        assertEquals(ThemeEditError.Missing,vm.state.value.error)
    }
    @Test fun stale_post_commit_completion_cannot_replace_newer_observed_row_or_navigation_result() = runTest {
        val repo=Personal(); val source=PersonalTheme("source","Source",ThemeCatalog.classic,3,4)
        repo.rows.value=listOf(source); val vm=vm(repo); runCurrent()
        vm.select(source.snapshot,source.id); vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF123456))
        val oldRelease=CompletableDeferred<Unit>(); repo.afterCommitGate=oldRelease
        val first=async { vm.savePersonal(source.id,"First",selectForEditor=true) }; runCurrent()
        val committed=repo.rows.value.single()
        vm.discardCustomization(); vm.select(committed.snapshot,committed.id); vm.beginCustomization()
        vm.set("textColor",ControlValue.Color(0xFF654321)); repo.afterCommitGate=null
        val latest=vm.savePersonal(source.id,"Latest",selectForEditor=true); runCurrent()
        oldRelease.complete(Unit); first.await(); runCurrent()
        assertEquals(listOf(latest),repo.rows.value)
        assertEquals(listOf(latest),vm.state.value.personalThemes)
        assertEquals(latest,vm.state.value.savedForEditor); assertEquals(latest,vm.state.value.customizationTarget)
    }

    @Test fun customization_cannot_overwrite_a_different_known_row() = runTest {
        val repo=Personal(); val source=PersonalTheme("source","Source",ThemeCatalog.classic,3,4)
        val target=source.copy(id="target",name="Target",createdAt=8,updatedAt=9)
        repo.rows.value=listOf(source,target); val vm=vm(repo); runCurrent()
        vm.select(source.snapshot,source.id); vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF123456))
        val failure=runCatching { vm.savePersonal(target.id,"Unrelated update",selectForEditor=false) }
        assertTrue(failure.exceptionOrNull() is PersonalThemeUpdateException)
        assertEquals(listOf(source,target),repo.rows.value)
        assertNull(vm.state.value.savedForEditor)
    }
    @Test fun reopening_missing_deliberate_id_after_delayed_lookup_never_adopts_identical_other_row() = runTest {
        val repo=Personal(); repo.observationGate=CompletableDeferred()
        val other=PersonalTheme("other","Other",ThemeCatalog.classic,3,4)
        repo.rows.value=listOf(other); val vm=vm(repo)
        vm.select(other.snapshot,"missing"); runCurrent(); repo.observationGate!!.complete(Unit); runCurrent()
        vm.begin(other.snapshot); vm.beginCustomization()
        assertNull(vm.state.value.customizationTarget)
        assertNotEquals(other.id,vm.state.value.selectedPersonalId)
        assertTrue(runCatching { vm.savePersonal("missing","Edited",selectForEditor=true) }.isFailure)
        assertEquals(ThemeEditError.Missing,vm.state.value.error); assertEquals(listOf(other),repo.rows.value)
    }

    @Test fun post_commit_completion_does_not_reintroduce_an_observed_deleted_row() = runTest {
        val repo=Personal(); val source=PersonalTheme("source","Source",ThemeCatalog.classic,3,4)
        repo.rows.value=listOf(source); val vm=vm(repo); runCurrent()
        vm.select(source.snapshot,source.id); vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF123456))
        val release=CompletableDeferred<Unit>(); repo.afterCommitGate=release
        val save=async { vm.savePersonal(source.id,"Saved",selectForEditor=true) }; runCurrent()
        repo.rows.value=emptyList(); runCurrent()
        release.complete(Unit); save.await(); runCurrent()
        assertTrue(repo.rows.value.isEmpty()); assertTrue(vm.state.value.personalThemes.isEmpty())
    }

    @Test fun explicit_copy_is_not_coalesced_with_unconsumed_update_completion() = runTest {
        val repo=Personal(); val source=PersonalTheme("source","Original",ThemeCatalog.classic,3,4)
        repo.rows.value=listOf(source); val vm=vm(repo); runCurrent()
        vm.select(source.snapshot,source.id); vm.beginCustomization(); vm.set("textColor",ControlValue.Color(0xFF123456))
        val updated=vm.savePersonal(source.id,"Updated",selectForEditor=true)
        val copy=vm.savePersonal(null,"Updated",selectForEditor=true)
        assertNotEquals(updated.id,copy.id); assertEquals(updated.snapshot,copy.snapshot)
        assertEquals(2,repo.rows.value.size); assertEquals(copy,vm.state.value.savedForEditor)
        assertEquals(updated,repo.rows.value.single { it.id==source.id })
    }

}
