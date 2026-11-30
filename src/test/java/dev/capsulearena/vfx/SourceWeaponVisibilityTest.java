package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.model.BakedArenaModel;
import com.google.gson.JsonParser;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class SourceWeaponVisibilityTest {
    @Test void unit11063ThrowHidesSurviveOrdinaryAmmoReplicationUntilSourceShow29() throws Exception {
        var model=model("4438");
        var state=new SourceWeaponVisibilityState(model.getAllBones().stream()
                .map(b->new SourceWeaponVisibility.Node(b.name,b.parentIdx)).toList());
        state.update("11063",2,2,2,List.of(),false);
        state.writeObs("BS01",false); // Literal atk03_stay HIDE frame5.
        var mask=state.update("11063",2,1,2,List.of(),false);
        assertFalse(visible(model,mask,"BS01"),"ordinary ammo is not a 6B0A70 blanket group refresh");
        assertTrue(visible(model,mask,"BS02"));
        state.writeObs("BS02",false); // Literal HIDE frame11.
        mask=state.update("11063",2,0,2,List.of(),false);
        assertFalse(visible(model,mask,"BS01"));assertFalse(visible(model,mask,"BS02"));
        assertFalse(visible(model,mask,"BR"));
        state.writeObs("BS01",true);state.writeObs("BS02",true); // Source SHOW frame29.
        assertTrue(visible(model,state.snapshot(),"BS01"));assertTrue(visible(model,state.snapshot(),"BS02"));
    }
    private static final Path ASSETS = Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
    private static final List<SourceWeaponVisibility.Node> NODES = List.of(
            new SourceWeaponVisibility.Node("body", -1),
            new SourceWeaponVisibility.Node("weapon", 0),
            new SourceWeaponVisibility.Node("tip", 1),
            new SourceWeaponVisibility.Node("other", 0));

    @Test void unit11063DisplaySelectionUsesTheRealHierarchyNotLegacyWeaponLabels() throws Exception {
        var model = model("4438");
        var hierarchy = model.getAllBones().stream()
                .map(b -> new SourceWeaponVisibility.Node(b.name, b.parentIdx)).toList();
        var state = new SourceWeaponVisibilityState(hierarchy);
        var mask = state.update("11063", 0, 2, 2, List.of(), false);
        System.out.println("UNIT_11063_SOURCE_GROUPS " + SourceWeaponVisibility.groups("11063"));
        for (var bone : model.getAllBones()) {
            if (bone.name.toLowerCase(java.util.Locale.ROOT).matches(".*(bs|br|hs|sword|lifle|shot).*")) {
                System.out.println("UNIT_11063_SOURCE_NODE " + bone.name + " parent="
                        + (bone.parentIdx >= 0 ? hierarchy.get(bone.parentIdx).name() : "ROOT")
                        + " node=" + mask.nodeVisible(model.sourceIndex(bone))
                        + " children=" + mask.attachmentVisible(model.sourceIndex(bone))
                        + " meshes=" + (bone.meshGroups == null ? 0 : bone.meshGroups.size()));
            }
        }
        assertNotNull(model.getSourceNodeByExactName("BR"));
        assertNotNull(model.getSourceNodeByExactName("BS"));
        assertTrue(visible(model, mask, "BR"));
        assertFalse(visible(model, mask, "BS"));
    }

    @Test void unit17025SelectionHideThenAuthoredSkillShowAndHideShareTheLiveFlags() throws Exception {
        var model = model("2276");
        var hierarchy = model.getAllBones().stream()
                .map(b -> new SourceWeaponVisibility.Node(b.name, b.parentIdx)).toList();
        var state = new SourceWeaponVisibilityState(hierarchy);
        assertEquals("drg14", SourceWeaponVisibility.selectionHideNodes("17025"));
        var initial = state.update("17025", 1, 1, 1, List.of(), false);
        assertFalse(visible(model, initial, "drg14"));
        assertFalse(visible(model, initial, "drg17"), "source recursion hides the entire skill tree");
        assertTrue(visible(model, initial, "Bipcore"), "do not blanket-hide ordinary unbound meshes");
        var bytes = Files.readAllBytes(ASSETS.resolve("models/2276.mod"));
        var store = dev.capsulearena.animation.obs.ObsDataStore.parse(bytes,
                ZoaModParser.parse(bytes, "2276").getKudizOffset());
        var skill = store.getAnimation("atk0_stay03");
        var hideAtZero = skill.getEventsAtFrame(0).stream()
                .filter(e -> e.rawEventType == 20 && e.boneName.equals("drg14")).findFirst().orElseThrow();
        var show = skill.getEventsAtFrame(79).stream()
                .filter(e -> e.rawEventType == 21 && e.boneName.equals("drg14")).findFirst().orElseThrow();
        var hide = skill.getEventsAtFrame(120).stream()
                .filter(e -> e.rawEventType == 20 && e.boneName.equals("drg14")).findFirst().orElseThrow();
        state.writeObs(hideAtZero.boneName, false);
        state.writeObs(show.boneName, true);
        assertTrue(visible(model, state.snapshot(), "drg14"));
        assertTrue(visible(model, state.snapshot(), "drg17"));
        assertTrue(visible(model, state.update("17025", 1, 1, 1, List.of(), false), "drg14"),
                "same selection must not erase an authored skill SHOW every render");
        assertTrue(visible(model, state.update("17025", 1, 0, 1, List.of(), false), "drg14"),
                "ammo-only display refresh is not an accepted selection");
        state.writeObs(hide.boneName, false);
        assertFalse(visible(model, state.snapshot(), "drg14"));
        state.writeObs(show.boneName, true);
        assertFalse(visible(model, state.update("17025", 2, 1, 1, List.of(), false), "drg14"),
                "a real selection must restore the source hide group");
    }

    @Test void nonUnit17025SourceSelectionHideAndDisplayGroupsUseTheSameMechanism() throws Exception {
        var model = model("0223");
        assertEquals("BS_SP", SourceWeaponVisibility.selectionHideNodes("10014"));
        assertNotNull(model.getSourceNodeByExactName("BS_SP"));
        for (int slot = 0; slot < 4; slot++)
            assertFalse(visible(model, model.weaponMask("10014", slot), "BS_SP"));
        try (var units = Files.list(ASSETS.resolve("units"))) {
            assertEquals(240, units.filter(p -> p.toString().endsWith(".json"))
                    .filter(p -> !SourceWeaponVisibility.selectionHideNodes(p.getFileName().toString().replace(".json", "")).isEmpty()).count());
        }
    }

    @Test void recursiveHideThenChildShowIsALiteralFlagWriteNotAnAncestorPredicate() {
        var mask = SourceWeaponVisibility.compile(List.of("weapon", "tip", "", ""), 1, NODES);
        assertFalse(mask.nodeVisible(1));
        assertTrue(mask.nodeVisible(2));
        assertTrue(mask.attachmentVisible(2));
        assertTrue(mask.nodeVisible(0));
    }

    @Test void dollarSuppressesRecursiveFlagWritesButHiddenParentDoesNotSubmitItsEffects() {
        var mask = SourceWeaponVisibility.compile(List.of("$weapon", "", "", ""), 1, NODES);
        assertFalse(mask.nodeVisible(1));
        assertFalse(mask.attachmentVisible(1));
        assertTrue(mask.nodeVisible(2));
        // A later nonrecursive SHOW doesn't unhide already-hidden attached children.
        mask = SourceWeaponVisibility.compile(List.of("weapon", "$weapon", "", ""), 1, NODES);
        assertTrue(mask.nodeVisible(1));
        assertFalse(mask.attachmentVisible(1));
        assertFalse(mask.nodeVisible(2));
    }

    @Test void tildeStartsAStickyExclusionSuffixAppliedOnlyOnShow() {
        var groups = List.of("body;~weapon;other;", "", "", "");
        var mask = SourceWeaponVisibility.compile(groups, 0, NODES);
        assertTrue(mask.nodeVisible(0));
        assertFalse(mask.nodeVisible(1));
        assertFalse(mask.nodeVisible(2));
        assertFalse(mask.nodeVisible(3), "other is still in the exclusion list without another ~");
        assertTrue(SourceWeaponVisibility.compile(List.of("~weapon", "", "", ""), 1, NODES)
                .nodeVisible(1), "exclusion-only HIDE must be a no-op");
    }

    @Test void exactLookupPreservesWhitespaceCaseAndFirstOccurrence() {
        var nodes = List.of(new SourceWeaponVisibility.Node("weapon", -1),
                new SourceWeaponVisibility.Node("weapon", -1),
                new SourceWeaponVisibility.Node("Weapon", -1));
        var mask = SourceWeaponVisibility.compile(List.of(";;weapon;; Weapon", "", "", ""), 1, nodes);
        assertFalse(mask.nodeVisible(0));
        assertTrue(mask.nodeVisible(1), "native lookup stops at the first identical name");
        assertTrue(mask.nodeVisible(2));
    }

    @Test void unit14004UsesTheSourceAlternateHandAndDoesNotHideShoulderDetails() throws Exception {
        var model = model("1290");
        assertEquals(List.of("BS_R03", "R03-hand",
                "FUNNEL1;FUNNEL2;FUNNEL3;FUNNEL4;FUNNEL5;FUNNEL6;R03-hand",
                "FUNNEL6;R03-hand"), SourceWeaponVisibility.groups("14004"));
        for (int slot = 0; slot < 4; slot++) {
            var mask = model.weaponMask("14004", slot);
            assertEquals(slot == 0, visible(model, mask, "BS_R03"));
            assertEquals(slot != 0, visible(model, mask, "R03-hand"));
            for (int n = 1; n <= 6; n++)
                assertEquals(slot == 2 || slot == 3 && n == 6,
                        visible(model, mask, "FUNNEL" + n));
            for (String detail : List.of("d1", "d2", "d3"))
                assertTrue(visible(model, mask, detail),
                        "legacy mesh-name anchor wrongly classified " + detail);
        }
        int funnel = model.getAllBones().indexOf(model.getSourceNodeByExactName("FUNNEL1"));
        assertFalse(model.weaponMask("14004", 0).attachmentVisible(funnel));
        assertTrue(model.weaponMask("14004", 2).attachmentVisible(funnel));
        assertFalse(model.hasSourceNodeExact("FUNNEL01"));
        System.out.println("UNIT_14004_NATIVE_SLOT2_HIDDEN="
                + model.weaponMask("14004", 2).hiddenNodes().stream().sorted()
                .map(i -> model.getAllBones().get(i).name).toList());
    }

    @Test void everyPackagedFormHasFourLiteralGroupsAndCompilesAgainstItsRealHierarchy() throws Exception {
        // Keep only hierarchy metadata, not a second entire game asset cache.
        var cache = new java.util.HashMap<String, List<SourceWeaponVisibility.Node>>();
        int forms = 0, misses = 0;
        try (var paths = Files.list(ASSETS.resolve("units"))) {
            for (var path : paths.filter(p -> p.toString().endsWith(".json")).toList()) {
                String id = path.getFileName().toString().replace(".json", "");
                var unit = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                String modelId = unit.get("model").getAsString();
                assertEquals(4, SourceWeaponVisibility.groups(id).size(), id);
                var hierarchy = cache.get(modelId);
                if (hierarchy == null) {
                    var parsed = ZoaModParser.parse(
                            Files.readAllBytes(ASSETS.resolve("models/" + modelId + ".mod")), modelId);
                    hierarchy = parsed.getBones().stream()
                            .map(b -> new SourceWeaponVisibility.Node(b.getName(), b.getParentId())).toList();
                    cache.put(modelId, hierarchy);
                }
                var live = new SourceWeaponVisibilityState(hierarchy);
                var expected = new SourceWeaponVisibility.Mask(Set.of(),Set.of());
                for (int slot : new int[]{0,1,2,3,0}) {
                    // Model-entry +E7A and each accepted selection are load-bearing;
                    // compiling only the four groups missed unit 11063's separate BS root.
                    expected = SourceWeaponVisibility.select(expected,id,slot,hierarchy);
                    assertEquals(expected,live.update(id,slot,-1,-1,List.of(),false),id+":"+slot);
                    assertEquals(expected,live.update(id,slot,-1,-1,List.of(),false),
                            "rendering again must not invent a weapon refresh "+id+":"+slot);
                }
                var exactNames = hierarchy.stream().map(SourceWeaponVisibility.Node::name)
                        .collect(java.util.stream.Collectors.toSet());
                for (var group : SourceWeaponVisibility.groups(id))
                    for (String node : group.split(";")) {
                        if (node.startsWith("$")) node = node.substring(1);
                        if (node.startsWith("~")) node = node.substring(1);
                        if (!node.isEmpty() && !exactNames.contains(node)) misses++;
                    }
                forms++;
            }
        }
        assertEquals(1111, forms);
        assertEquals(forms, SourceWeaponVisibility.size());
        System.out.println("SOURCE_WEAPON_VISIBILITY forms=" + forms + " models=" + cache.size()
                + " unresolvedLiteralOccurrences=" + misses
                + " (native no-op, never guessed aliases; not original visual parity)");
    }

    @Test void ammoSuffixHidePreservesHandAndRecoversExactlyOneFunnelPerRound() throws Exception {
        var model = model("1290");
        var hierarchy = model.getAllBones().stream()
                .map(b -> new SourceWeaponVisibility.Node(b.name, b.parentIdx)).toList();
        for (int ammo = 0; ammo <= 6; ammo++) {
            var mask = SourceWeaponVisibility.hide(model.weaponMask("14004", 2),
                    dev.capsulearena.combat.SourceFunnelDeployment.hiddenNodes("14004", 2, ammo, 6), hierarchy);
            for (int n = 1; n <= 6; n++)
                assertEquals(n <= ammo, visible(model, mask, "FUNNEL" + n));
            assertTrue(visible(model, mask, "R03-hand"));
            assertTrue(visible(model, mask, "d1"));
        }
    }

    @Test void shieldCrashHidingPersistsAcrossSlotSwitchesUntilRespawnReset() throws Exception {
        var model = model("0262"); // Unit 10006: slot 0 shows SLD01, slot 1 shows SLD; shieldId is SLD;SLD01.
        var hierarchy = model.getAllBones().stream()
                .map(b -> new SourceWeaponVisibility.Node(b.name, b.parentIdx)).toList();
        var state = new SourceWeaponVisibilityState(hierarchy);
        var initial = state.update("10006", 0, 1, 1, List.of(), false);
        assertTrue(visible(model, initial, "SLD01"), "slot 0 initially displays SLD01 on 10006");
        state.updateShieldCrash("SLD;SLD01", true);
        assertFalse(visible(model, state.snapshot(), "SLD01"), "shield crash hides SLD01");
        var switched = state.update("10006", 1, 1, 1, List.of(), false);
        assertFalse(visible(model, switched, "SLD"), "broken SLD stays hidden after switching to slot 1");
        var returned = state.update("10006", 0, 1, 1, List.of(), false);
        assertFalse(visible(model, returned, "SLD01"), "broken SLD01 stays hidden after switching back to slot 0");
        state.updateShieldCrash("SLD;SLD01", false);
        var respawned = state.update("10006", 0, 1, 1, List.of(), false);
        assertTrue(visible(model, respawned, "SLD01"), "respawn restores SLD01 visibility");
    }


    private static boolean visible(BakedArenaModel model, SourceWeaponVisibility.Mask mask, String name) {
        return mask.nodeVisible(model.getAllBones().indexOf(model.getSourceNodeByExactName(name)));
    }
    private static BakedArenaModel model(String modelId) throws Exception {
        return new BakedArenaModel(ZoaModParser.parse(
                Files.readAllBytes(ASSETS.resolve("models/" + modelId + ".mod")), modelId));
    }
}
