package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.animation.obs.AnimEventType;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceVisibilityEventsTest {
    private static final List<SourceWeaponVisibility.Node> TREE = List.of(
            new SourceWeaponVisibility.Node("root", -1),
            new SourceWeaponVisibility.Node("child", 0),
            new SourceWeaponVisibility.Node("tip", 1),
            new SourceWeaponVisibility.Node("sibling", 0));

    @Test void childShowAfterRecursiveParentHideWritesFlagsNotAnAncestorVeto() {
        var state = new SourceWeaponVisibilityState(TREE);
        state.writeObs("root", false);
        state.writeObs("child", true);
        assertFalse(state.snapshot().nodeVisible(0));
        assertTrue(state.snapshot().nodeVisible(1));
        assertTrue(state.snapshot().attachmentVisible(2));
        assertFalse(state.snapshot().nodeVisible(3));
        state.writeObs("tip", false);
        state.writeObs("root", true);
        for (int i = 0; i < TREE.size(); i++) {
            assertTrue(state.snapshot().nodeVisible(i));
            assertTrue(state.snapshot().attachmentVisible(i));
        }
    }

    @Test void obsUsesTheLiteralListDollarAndStickyExclusionGrammar() {
        var state = new SourceWeaponVisibilityState(TREE);
        state.writeObs("root", false);
        state.writeObs("$root;child;~tip;sibling", true);
        assertTrue(state.snapshot().nodeVisible(0));
        assertFalse(state.snapshot().attachmentVisible(0));
        assertTrue(state.snapshot().attachmentVisible(1));
        assertFalse(state.snapshot().nodeVisible(2));
        assertFalse(state.snapshot().nodeVisible(3));
        state.writeObs(" CHILD;Child;missing", true);
        assertFalse(state.snapshot().nodeVisible(2));
    }

    @Test void literalUnit14004EventsOverrideWeaponHideThenNextSelectionOverwritesObs() throws Exception {
        var model = model("1290");
        var state = state(model);
        state.update("14004", 1, 6, 6, List.of(), false);
        int funnel = model.sourceIndex(model.getSourceNodeByExactName("FUNNEL6"));
        assertFalse(state.snapshot().nodeVisible(funnel));
        var action = model.getObsDataStore().getAnimation("atk0_stay0");
        var show = action.getEventsAtFrame(0).stream()
                .filter(e -> e.resolvedType() == AnimEventType.SHOW).findFirst().orElseThrow();
        assertEquals("FUNNEL6", show.boneName);
        state.writeObs(show.boneName, true);
        assertTrue(state.snapshot().nodeVisible(funnel));
        assertTrue(model.isEffectAttachmentVisible("FUNNEL6", state.snapshot()));
        // An unchanged render frame is not a new weapon-group write.
        state.update("14004", 1, 6, 6, List.of(), false);
        assertTrue(state.snapshot().nodeVisible(funnel));
        var hide = action.getEventsAtFrame(10).stream()
                .filter(e -> e.resolvedType() == AnimEventType.HIDE).findFirst().orElseThrow();
        state.writeObs(hide.boneName, false);
        assertFalse(state.snapshot().nodeVisible(funnel));
        state.update("14004", 2, 6, 6, List.of(), false);
        assertTrue(state.snapshot().nodeVisible(funnel));
    }

    @Test void separateOwnersAndFormModelsNeverShareMutableFlags() {
        var first = new SourceWeaponVisibilityState(TREE);
        var second = new SourceWeaponVisibilityState(TREE);
        first.writeObs("root", false);
        second.writeObs("child", false);
        first.writeObs("child", true);
        assertTrue(first.snapshot().nodeVisible(1));
        assertFalse(second.snapshot().nodeVisible(1));
        assertTrue(second.snapshot().nodeVisible(0));
    }
    @Test void forcedFormReturnReselectsItsWeaponGroupWithoutReplayingGlobalScript() {
        var state = new SourceWeaponVisibilityState(TREE);
        state.update("10001", 0, 1, 1, List.of(), false);
        state.writeObs("root", false);
        state.invalidateSelection();
        // The reset only invalidates the selection cache; source OBS flags for
        // nodes unrelated to the selection groups remain literal.
        state.update("10001", 0, 1, 1, List.of(), false);
        assertFalse(state.snapshot().nodeVisible(0));
    }

    @Test void rendererOrdersGlobalThenWeaponThenActionAndAllConsumersUseOneMask() throws Exception {
        var root = Path.of("src/main/java/dev/capsulearena");
        String renderer = Files.readString(root.resolve("client/renderer/UnitMeshRenderer.java"));
        String compact=renderer.replaceAll("\\s+", "");
        int global = compact.indexOf("prepareObsModelEvents(entity,def,model,modelLoc,animState);");
        int weapon = compact.indexOf("visibilityState.update(");
        int action = compact.indexOf("upper.execute(entity,pass)");
        int legacy = compact.indexOf("dispatchObsAnimationEvents(entity,def,model,modelLoc,animState);");
        int snapshot = compact.indexOf("varweaponVisibility=visibilityState.snapshot();");
        assertTrue(global >= 0 && global < weapon && weapon < action && action < snapshot);
        assertTrue(weapon<legacy&&legacy<snapshot,"legacy and exact paths must both follow selection writers");
        assertTrue(renderer.contains("unitFormKey(soundOwnerForm)"),
                "same-asset form models need separate source sound ownership");
        assertFalse(renderer.contains("MechVfx.isObsNodeVisible("));
        String bridge = Files.readString(root.resolve("client/MechVfx.java"));
        assertTrue(bridge.contains("info.visibility().writeObs(nodeName, visible)"));
        assertFalse(bridge.contains("hiddenObsNodeRoots"));
        assertTrue(bridge.contains("model.isEffectAttachmentVisible(entry.boneName(), visibility)"));
        assertTrue(Files.readString(root.resolve("vfx/ArenaSwordLightRuntime.java"))
                .contains("model.isEffectAttachmentVisible(node, visibility)"));
    }

    @Test void hitReactionObsUsesTheResolvedReactionSlotInsteadOfStaleWeaponToken() throws Exception {
        String renderer = Files.readString(Path.of(
                "src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        int state = renderer.indexOf("boolean hitReaction = syncedState == AttackState.HURT_FLINCH");
        int slot = renderer.indexOf("hitReaction ? animState.currentSlot.getId()");
        int dispatch = renderer.indexOf("ObsEventProcessor.INSTANCE.selectFrame(entity,obsBinding.getObsData()",slot);
        assertTrue(state >= 0 && slot > state && dispatch > slot,
                "victim hurt OBS must bind in the same render window as the reaction packet");
    }

    private static BakedArenaModel model(String id) throws Exception {
        var bytes = Files.readAllBytes(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/") + id + ".mod"));
        var parsed = ZoaModParser.parse(bytes, id);
        return new BakedArenaModel(parsed,
                dev.capsulearena.animation.obs.ObsDataStore.parse(bytes, parsed.getKudizOffset()));
    }
    @Test void literalGlobalAttachmentsExposeUnsupportedSelectedHardpointVetoes() throws Exception {
        Path assets=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
        // Parse one source model at a time. Retaining every baked mesh/OBS table
        // for this corpus used hundreds of MiB even though only the current
        // model's hierarchy is needed. Grouping paths first preserves the full
        // corpus while allowing each large model to become unreachable before
        // the next one is parsed.
        var unitsByModel=new java.util.TreeMap<String,java.util.List<Path>>();
        int counterexamples=0,forms=0,historical3173Bindings=0;
        try(var files=Files.list(assets.resolve("units"))) {
            for(Path path:files.filter(p->p.toString().endsWith(".json")).sorted().toList()) {
                String json=Files.readString(path);
                var data=com.google.gson.JsonParser.parseString(json).getAsJsonObject();
                var vfx=data.getAsJsonObject("vfxRuntime");
                if(vfx==null||!vfx.has("globalWeaponLightResources"))continue;
                var entries=vfx.getAsJsonObject("globalWeaponLightResources").getAsJsonArray("entries");
                if(entries==null||entries.isEmpty())continue;
                unitsByModel.computeIfAbsent(data.get("model").getAsString(), ignored -> new java.util.ArrayList<>())
                        .add(path);
            }
        }
        for(var modelUnits:unitsByModel.entrySet()) {
            String id=modelUnits.getKey();
            var model=model(id);
            for(Path path:modelUnits.getValue()) {
                String json=Files.readString(path);
                var data=com.google.gson.JsonParser.parseString(json).getAsJsonObject();
                var vfx=data.getAsJsonObject("vfxRuntime");
                var entries=vfx.getAsJsonObject("globalWeaponLightResources").getAsJsonArray("entries");
                String unit=path.getFileName().toString().replace(".json","");
                // Match the old getter's authored +902 strings directly. The
                // pure JVM lane intentionally does not load Minecraft LogUtils.
                var hardpoints=vfx.getAsJsonArray("sourceWeaponAttachmentNodes");
                var slots=data.getAsJsonObject("combat").getAsJsonObject("weaponSlots");
                boolean differs=false;
                for(int slot=0;slot<4;slot++) {
                    if(!slots.has(Integer.toString(slot)))continue;
                    String raw=slot<hardpoints.size()?hardpoints.get(slot).getAsString():"";
                    var authored=java.util.Arrays.stream(raw.split(";",-1)).map(String::trim).filter(s->!s.isBlank())
                            .map(s->s.toLowerCase(java.util.Locale.ROOT)).toList();
                    var flags=SourceWeaponVisibility.select(new SourceWeaponVisibility.Mask(java.util.Set.of(),java.util.Set.of()),
                            unit,slot,model.getAllBones().stream().map(b->new SourceWeaponVisibility.Node(b.name,b.parentIdx)).toList());
                    for(var entry:entries) {
                        String node=entry.getAsJsonObject().get("node").getAsString();
                        if(!model.isEffectAttachmentVisible(node,flags)||authored.contains(node.trim().toLowerCase(java.util.Locale.ROOT)))continue;
                        if(unit.equals("12027")) {
                            assertEquals("tw20120113_3173",id);
                            assertEquals("beam sword",node);
                            assertEquals("Fxrs\\0020.zfx",entry.getAsJsonObject().get("effectPath").getAsString());
                            historical3173Bindings++;
                        }
                        if(counterexamples<12)System.out.printf("GLOBAL_HARDPOINT_VETO unit=%s model=%s slot=%d node=%s effect=%s nativeNodeVisible=true%n",
                                unit,id,slot,node,entry.getAsJsonObject().get("effectPath").getAsString());
                        counterexamples++;differs=true;
                    }
                }
                if(differs)forms++;
            }
        }
        System.out.printf("GLOBAL_HARDPOINT_VETO_SUMMARY visibleBindings=%d forms=%d scope=source-flags-vs-hardpoint-only-not-native-frames%n",counterexamples,forms);
        // The source-corrected 12027/3173 body adds one visible binding
        // and one form to this flags-vs-hardpoint counterexample census.
        assertEquals(248,counterexamples,"literal corpus domain changed; inspect before replacing this count");
        assertEquals(110,forms);
        assertEquals(1,historical3173Bindings,"the new counterexample must be the exact historical body, not another corpus drift");
        String production=Files.readString(Path.of("src/main/java/dev/capsulearena/client/MechVfx.java"));
        String update=production.substring(production.indexOf("public static void updateEffectPositionsFromRender("),
                production.indexOf("public static void updateDiveEffectFromRender("));
        assertFalse(update.contains("sourceWeaponNodeVisible"),"origin lookup must not veto source-visible Global effects");
        assertFalse(update.contains("isSourceGlobalWeaponLightNode"));
        assertTrue(update.contains("model.isEffectAttachmentVisible(entry.boneName(), visibility)"));
    }
    private static SourceWeaponVisibilityState state(BakedArenaModel model) {
        return new SourceWeaponVisibilityState(model.getAllBones().stream()
                .map(b -> new SourceWeaponVisibility.Node(b.name, b.parentIdx)).toList());
    }
}
