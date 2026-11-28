package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.combat.SourceWeaponNodeScripts;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceWeaponNodeScriptsTest {
    @Test void allPackagedProfilesRetainOccurrencesAndSourceIdentity() {
        assertEquals(871, SourceWeaponNodeScripts.profiles().size());
        assertEquals(3172, SourceWeaponNodeScripts.profiles().stream().mapToInt(p -> p.events().size()).sum());
        assertEquals(67, SourceWeaponNodeScripts.profiles().stream()
                .flatMap(p -> p.events().stream()).filter(e -> !e.operation().equals("ChangeWeapon")).count());
        assertNull(SourceWeaponNodeScripts.profile("11009", 3, 123));
        var unit11009 = SourceWeaponNodeScripts.profile("11009", 3, 43030);
        assertEquals(3, unit11009.groupCount());
        assertEquals(5, unit11009.events().get(2).delayTicks20());
        var unit11004 = SourceWeaponNodeScripts.profile("11004", 3, 43119);
        assertEquals(List.of(143, 220, 223, 226, 364, 367, 395),
                unit11004.events().stream().map(e -> e.callPc()).toList());
        assertEquals(List.of(0, 1, 1, 1, 3, 3, 3),
                unit11004.events().stream().map(e -> e.actionIndex()).toList());
    }
    @Test void sameUpdateActionOverwriteIsNotSixIndependentAnimationWaits() {
        var profile = SourceWeaponNodeScripts.profile("11020", 3, 43098);
        assertNotNull(profile);
        assertEquals(List.of(1, 4), profile.immediateNextActions());
        assertEquals(List.of(197, 274, 290, 351, 425, 441),
                profile.actionSequence().stream().map(SourceWeaponNodeScripts.Action::actionCallPc).toList());
        assertEquals(List.of(0, 2, 3, 5), profile.actionSequence().stream()
                .map(SourceWeaponNodeScripts.Action::index).filter(profile::waitsAfterAction).toList());
        assertEquals(List.of(0, 1, 3, 4, 5), profile.events().stream()
                .map(SourceWeaponNodeScripts.Event::actionIndex).toList());
        assertEquals(1, SourceWeaponNodeScripts.profiles().stream()
                .filter(p -> !p.immediateNextActions().isEmpty()).count());
    }
    @Test void unboundOriginalGlobalsSelectZeroRatherThanInventedSpecialOrFourthSlots() {
        for (var expected : Map.of("11021", List.of(0, 1, 3, 0, 3),
                                  "11070", List.of(0, 0, 0),
                                  "15109", List.of(0, 0, 2, 3)).entrySet()) {
            var profile = SourceWeaponNodeScripts.profiles().stream()
                    .filter(p -> p.form().equals(expected.getKey()) && p.slot() == 3)
                    .findFirst().orElseThrow();
            assertEquals(expected.getValue(), profile.events().stream()
                    .map(SourceWeaponNodeScripts.Event::targetSlot).toList());
            assertTrue(profile.events().stream().allMatch(e -> e.operation().equals("ChangeWeapon")));
        }
    }
    @Test void changeHidesDeclaredGroupsAndRestoreIsNotOldMaskRollback() {
        var state = new SourceWeaponVisibilityState(List.of(
                new SourceWeaponVisibility.Node("BS", -1),
                new SourceWeaponVisibility.Node("SHOT GUN", -1),
                new SourceWeaponVisibility.Node("CHAIN MINE", -1),
                new SourceWeaponVisibility.Node("other", -1)));
        state.update("11009", 1, 1, 1, List.of(), false);
        state.writeObs("other", false);
        state.applyScriptEvent("11009", 3, 1, "ChangeWeaponNode", "CHAIN MINE");
        assertFalse(state.snapshot().nodeVisible(1));
        assertTrue(state.snapshot().nodeVisible(2));
        state.applyScriptEvent("11009", 3, 0, "RestoreWeaponNode", "CHAIN MINE");
        assertTrue(state.snapshot().nodeVisible(0)); // current slot, NOT saved rifle
        assertFalse(state.snapshot().nodeVisible(1));
        assertFalse(state.snapshot().nodeVisible(2));
        assertFalse(state.snapshot().nodeVisible(3)); // unrelated flags survive
    }
    @Test void successiveChangesDoNotUnionGroupsAndZeroCountStillShowsArgument() {
        var state = new SourceWeaponVisibilityState(List.of(
                new SourceWeaponVisibility.Node("BS", -1),
                new SourceWeaponVisibility.Node("SHOT GUN", -1),
                new SourceWeaponVisibility.Node("CHAIN MINE", -1)));
        state.applyScriptEvent("11009", 3, 3, "ChangeWeaponNode", "CHAIN MINE");
        state.applyScriptEvent("11009", 3, 3, "ChangeWeaponNode", "SHOT GUN");
        assertFalse(state.snapshot().nodeVisible(2));
        assertTrue(state.snapshot().nodeVisible(1));
        state.applyScriptEvent("11009", 0, 3, "ChangeWeaponNode", "CHAIN MINE");
        assertTrue(state.snapshot().nodeVisible(1));
        assertTrue(state.snapshot().nodeVisible(2));
    }
    @Test void cumulativeReplicationAppliesOnceAndDoesNotReplayAfterObs() {
        var profile = SourceWeaponNodeScripts.profile("11009", 3, 43030);
        var playback = new SourceWeaponNodeScripts.Playback();
        var state = new SourceWeaponVisibilityState(List.of(
                new SourceWeaponVisibility.Node("BS", -1),
                new SourceWeaponVisibility.Node("CHAIN MINE", -1)));
        playback.start(profile);
        playback.append(0, 0, 29, true, 0, 0);
        playback.append(1, 0, 30);
        String first = SourceWeaponNodeScripts.encode(playback.snapshot());
        state.consumeScript(first, "11004"); assertTrue(state.snapshot().nodeVisible(0));
        state.consumeScript(first, "11009"); assertFalse(state.snapshot().nodeVisible(0));
        state.writeObs("CHAIN MINE", false);
        state.consumeScript(first, "11009"); assertFalse(state.snapshot().nodeVisible(1));
        playback.append(2, 0, 100);
        playback.append(3, 3, 100, true, 0, 0);
        state.consumeScript(SourceWeaponNodeScripts.encode(playback.snapshot()), "11009");
        assertTrue(state.snapshot().nodeVisible(0));
        assertFalse(state.snapshot().nodeVisible(1));
        assertThrows(IllegalStateException.class, () -> playback.append(3, 3, 101));
        playback.start(profile); playback.append(0, 0, 199, true, 0, 0); playback.append(1, 0, 200);
        state.consumeScript(SourceWeaponNodeScripts.encode(playback.snapshot()), "11009");
        assertTrue(state.snapshot().nodeVisible(1));
        assertEquals(2, playback.snapshot().stamps().size());
    }
    @Test void everyRealProfileExecutesOnItsLiteralModelWithoutGuessedAliases() throws Exception {
        var json = com.google.gson.JsonParser.parseString(Files.readString(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/weapon_node_scripts.json"))))
                .getAsJsonObject().getAsJsonObject("profiles");
        for (var profile : SourceWeaponNodeScripts.profiles()) {
            // Ordinary display groups already have an all-1111-form model
            // test. Only the 38 literal temporary-node carriers need this pass.
            if (profile.events().stream().allMatch(e -> e.operation().equals("ChangeWeapon"))) continue;
            String id = json.getAsJsonObject(profile.form() + ":" + profile.slot()).get("model").getAsString();
            var model = new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(Path.of(
                    ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/") + id + ".mod")), id));
            var state = new SourceWeaponVisibilityState(model.getAllBones().stream()
                    .map(b -> new SourceWeaponVisibility.Node(b.name, b.parentIdx)).toList());
            int selected = 3;
            for (var e : profile.events()) {
                if (e.operation().equals("ChangeWeapon")) {
                    if (selected != e.targetSlot()) state.applyScriptSelection(profile.form(), e.targetSlot(), 0, 0);
                    selected = e.targetSlot();
                } else state.applyScriptEvent(profile.form(), profile.groupCount(), selected, e.operation(), e.nodes());
            }
        }
    }
    @Test void unchangedScriptSlotDoesNotEraseLaterObsWrites() {
        var profile = SourceWeaponNodeScripts.profile("11009", 3, 43030);
        var playback = new SourceWeaponNodeScripts.Playback();
        var state = new SourceWeaponVisibilityState(List.of(
                new SourceWeaponVisibility.Node("BS", -1),
                new SourceWeaponVisibility.Node("CHAIN MINE", -1)));
        state.update("11009", 0, 0, 0, List.of(), false);
        state.writeObs("CHAIN MINE", true);
        playback.start(profile); playback.append(0, 0, 1, false, 0, 0);
        state.consumeScript(SourceWeaponNodeScripts.encode(playback.snapshot()), "11009");
        assertTrue(state.snapshot().nodeVisible(1), "false native force flag means no same-slot refresh");
    }
    @Test void unit11004RestoreUsesTemporarilySelectedSlotNotCinematicOwner() {
        var state = new SourceWeaponVisibilityState(List.of(
                new SourceWeaponVisibility.Node("BS-2", -1),
                new SourceWeaponVisibility.Node("SF-1", -1),
                new SourceWeaponVisibility.Node("SF-03", -1)));
        state.applyScriptSelection("11004", 2, 1, 1);
        state.applyScriptEvent("11004", 3, 2, "ChangeWeaponNode", "SF-03");
        state.applyScriptEvent("11004", 3, 2, "ChangeWeaponNode", "SF-1");
        state.applyScriptEvent("11004", 3, 2, "RestoreWeaponNode", "SF-03");
        state.applyScriptEvent("11004", 3, 2, "RestoreWeaponNode", "SF-1");
        assertTrue(state.snapshot().nodeVisible(1), "slot2 group itself contains SF-1");
        assertFalse(state.snapshot().nodeVisible(0), "special slot is NOT current during these restores");
        state.applyScriptSelection("11004", 3, 1, 1);
        assertFalse(state.snapshot().nodeVisible(1));
        assertTrue(state.snapshot().nodeVisible(0));
    }
    @Test void unit11004FinalObsChildShowSurvivesAmmoRefreshButNotAnAcceptedSelection() throws Exception {
        var bytes = Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/1375.mod")));
        var parsed = ZoaModParser.parse(bytes, "1375");
        var model = new BakedArenaModel(parsed,
                dev.capsulearena.animation.obs.ObsDataStore.parse(bytes, parsed.getKudizOffset()));
        var state = new SourceWeaponVisibilityState(model.getAllBones().stream()
                .map(b -> new SourceWeaponVisibility.Node(b.name, b.parentIdx)).toList());
        state.update("11004", 3, 1, 1, List.of(), false);
        state.applyScriptEvent("11004", 3, 2, "RestoreWeaponNode", "SF-03");
        for (var e : model.getObsDataStore().getAnimation("atk0_stay04").getEventsBetweenFrames(-1, 100)) {
            if (e.resolvedType() == dev.capsulearena.animation.obs.AnimEventType.SHOW)
                state.writeObs(e.boneName, true);
            if (e.resolvedType() == dev.capsulearena.animation.obs.AnimEventType.HIDE)
                state.writeObs(e.boneName, false);
        }
        state.update("11004", 3, 0, 1, List.of(), false);
        assertFalse(state.snapshot().nodeVisible(model.sourceIndex(model.getSourceNodeByExactName("SF-03"))));
        assertTrue(state.snapshot().nodeVisible(model.sourceIndex(model.getSourceNodeByExactName("SF-04"))),
                "source SHOW@40 survives parent hide and an ammo-only group refresh");
        assertEquals("SF-03", SourceWeaponVisibility.selectionHideNodes("11004"));
        state.applyScriptSelection("11004", 3, 0, 1);
        assertFalse(state.snapshot().nodeVisible(model.sourceIndex(model.getSourceNodeByExactName("SF-04"))),
                "6B9600 accepted selection recursively hides unit+E7A, unlike an ammo refresh");
    }
    @Test void unit11009FinalObsShowsBodyIncludingSwordBeforeDelayedScriptRestore() throws Exception {
        var bytes = Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/0657.mod")));
        var parsed = ZoaModParser.parse(bytes, "0657");
        var model = new BakedArenaModel(parsed,
                dev.capsulearena.animation.obs.ObsDataStore.parse(bytes, parsed.getKudizOffset()));
        var state = new SourceWeaponVisibilityState(model.getAllBones().stream()
                .map(b -> new SourceWeaponVisibility.Node(b.name, b.parentIdx)).toList());
        state.update("11009", 3, 1, 1, List.of(), false);
        state.applyScriptEvent("11009", 3, 3, "ChangeWeaponNode", "CHAIN MINE");
        for (var e : model.getObsDataStore().getAnimation("atk0_stay03").getEventsBetweenFrames(-1, 115)) {
            if (e.resolvedType() == dev.capsulearena.animation.obs.AnimEventType.SHOW)
                state.writeObs(e.boneName, true);
            if (e.resolvedType() == dev.capsulearena.animation.obs.AnimEventType.HIDE)
                state.writeObs(e.boneName, false);
        }
        for (String node : List.of("CHAIN MINE", "BS"))
            assertTrue(state.snapshot().nodeVisible(model.sourceIndex(model.getSourceNodeByExactName(node))),
                    "native SHOW Bipcore reaches " + node + " before script Restore");
        assertFalse(state.snapshot().nodeVisible(model.sourceIndex(model.getSourceNodeByExactName("CM_25"))));
        state.applyScriptEvent("11009", 3, 3, "RestoreWeaponNode", "CHAIN MINE");
        assertFalse(state.snapshot().nodeVisible(model.sourceIndex(model.getSourceNodeByExactName("CHAIN MINE"))));
    }
}
