package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Set;
import java.nio.file.Files;
import java.nio.file.Path;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaModParser;
import static org.junit.jupiter.api.Assertions.*;

class SourceFunnelLinkVisibilityTest {
    private static SourceFunnelLinkVisibility.Bank bank(String form, boolean alternate, int ammo) {
        return new SourceFunnelLinkVisibility.Bank(form, alternate, List.of(1, 5, ammo, 1));
    }
    @Test void snapshotIsFormBoundBoundedAndNotActiveHudAliasing() {
        var normal = bank("20034", false, 3);
        var alternate = bank("20035", true, 5);
        var banks = SourceFunnelLinkVisibility.decode(normal.encode() + ";" + alternate.encode());
        assertEquals(List.of(normal, alternate), banks);
        assertTrue(SourceFunnelLinkVisibility.matches(banks, "20035", true));
        assertFalse(SourceFunnelLinkVisibility.matches(banks, "20035", false));
        for (String raw : List.of(normal.encode() + ";" + normal.encode(),
                "20034:2:1,5,3,1", "20034:0:1,5,-1,1", "20034:0:1,5,3", "x:0:1,5,3,1"))
            assertTrue(SourceFunnelLinkVisibility.decode(raw).isEmpty());
    }
    @Test void bothBanksWriteInNativeOrderWithLiteralPlaceholderPositions() {
        var banks = List.of(bank("20035", true, 5), bank("20034", false, 3));
        var writes = SourceFunnelLinkVisibility.writes(banks, false, 1);
        assertEquals(List.of("RND_1","RND_2","RND_3","RND_4","RND_5","RND_6",
                        "RND_1","RND_2","RND_3",
                        "RND_12","RND_11","RND_10","RND_9","RND_8","RND_7","RND_12"),
                writes.stream().map(SourceWeaponVisibility.Write::nodes).toList());
        assertEquals(4, writes.stream().filter(SourceWeaponVisibility.Write::hide).count());
        assertTrue(SourceFunnelLinkVisibility.writes(List.of(bank("14004", false, 0)), false, 1).isEmpty());
        assertEquals(List.of("RND_12"), SourceFunnelLinkVisibility.writes(banks, false, 2).stream()
                .filter(SourceWeaponVisibility.Write::hide).map(SourceWeaponVisibility.Write::nodes).toList());
        for (int selected : new int[]{-1, 3, 4})
            assertTrue(SourceFunnelLinkVisibility.writes(banks, false, selected).isEmpty());
    }
    @Test void realHierarchyReceivesOtherBankLinksAndDoesNotShareStateAcrossOwners() throws Exception {
        var model = new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/5284.mod"))), "5284"));
        var nodes = model.getAllBones().stream().map(b ->
                new SourceWeaponVisibility.Node(b.name, b.parentIdx)).toList();
        var banks = List.of(bank("20034", false, 3), bank("20035", true, 5));
        var a = new SourceWeaponVisibilityState(nodes);
        var b = new SourceWeaponVisibilityState(nodes);
        var mask = a.update("20034", 1, 5, 5, banks, false);
        for (int i = 1; i <= 6; i++) {
            int index = model.sourceIndex(model.getSourceNodeByExactName("RND_" + i));
            assertTrue(index >= 0);
            assertEquals(i > 3, mask.nodeVisible(index), "standard missing first three, not last three");
        }
        var full = b.update("20034", 1, 5, 5,
                List.of(bank("20034", false, 6), bank("20035", true, 6)), false);
        assertTrue(full.nodeVisible(model.sourceIndex(model.getSourceNodeByExactName("RND_1"))));
        assertFalse(mask.nodeVisible(model.sourceIndex(model.getSourceNodeByExactName("RND_1"))));
        // SHOW restores a recovered inactive round instead of accumulating hides forever.
        mask = a.update("20034", 1, 5, 5,
                List.of(bank("20034", false, 4), bank("20035", true, 5)), false);
        assertTrue(mask.nodeVisible(model.sourceIndex(model.getSourceNodeByExactName("RND_3"))));
    }
    @Test void sourceRefreshDoesNotResetUnrelatedNodeFlags() {
        var hierarchy = List.of(new SourceWeaponVisibility.Node("body", -1),
                new SourceWeaponVisibility.Node("link", 0),
                new SourceWeaponVisibility.Node("gun", 0));
        var state = SourceWeaponVisibility.write(new SourceWeaponVisibility.Mask(Set.of(), Set.of()),
                List.of(new SourceWeaponVisibility.Write("link", true)), hierarchy);
        var special = SourceWeaponVisibility.refresh(state, List.of("gun", "", "", "$body"), 3, hierarchy);
        assertFalse(special.nodeVisible(1), "raw3 has no link refresh; keep the prior write");
        assertTrue(special.nodeVisible(0));
    }
    @Test void alternateModelLiteralMissingLinksAreNoOpsNotGuessedAliases() throws Exception {
        var model = new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/5285.mod"))), "5285"));
        for (int i = 1; i <= 5; i++)
            assertNull(model.getSourceNodeByExactName("RND_" + i));
        var nodes = model.getAllBones().stream().map(b ->
                new SourceWeaponVisibility.Node(b.name, b.parentIdx)).toList();
        var state = new SourceWeaponVisibilityState(nodes);
        var mask = state.update("20035", 1, 9, 9,
                List.of(bank("20034", false, 3), bank("20035", true, 5)), true);
        assertTrue(mask.nodeVisible(model.sourceIndex(model.getSourceNodeByExactName("RND_6"))));
        for (int i = 7; i <= 12; i++)
            assertEquals(i < 12, mask.nodeVisible(model.sourceIndex(model.getSourceNodeByExactName("RND_" + i))));
        mask = state.update("20035", 1, 9, 9,
                List.of(bank("20034", false, 3), bank("20035", true, 0)), true);
        for (int i = 7; i <= 12; i++)
            assertFalse(mask.nodeVisible(model.sourceIndex(model.getSourceNodeByExactName("RND_" + i))));
        mask = state.update("20035", 1, 9, 9,
                List.of(bank("20034", false, 3), bank("20035", true, 6)), true);
        for (int i = 7; i <= 12; i++)
            assertTrue(mask.nodeVisible(model.sourceIndex(model.getSourceNodeByExactName("RND_" + i))));
    }
    @Test void activeHudReplicationMustNotUndoPreviouslyAppliedLinkHides() throws Exception {
        var model = new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/5284.mod"))), "5284"));
        var nodes = model.getAllBones().stream().map(b ->
                new SourceWeaponVisibility.Node(b.name, b.parentIdx)).toList();
        var state = new SourceWeaponVisibilityState(nodes);
        state.update("20034", 1, 6, 6,
                List.of(bank("20034", false, 6), bank("20035", true, 5)), false);
        var banks = List.of(bank("20034", false, 3), bank("20035", true, 6));
        state.update("20034", 1, 9, 6, banks, false);
        // Actual transform-return ordering: the bank snapshot already changed,
        // then active HUD ammo catches up from the alternate rifle's 9 to 6.
        var mask = state.update("20034", 1, 6, 6, banks, false);
        for (int i = 1; i <= 6; i++)
            assertEquals(i > 3,
                    mask.nodeVisible(model.sourceIndex(model.getSourceNodeByExactName("RND_" + i))),
                    "active-ammo refresh must retain normal-bank partial links");
        for (int i = 7; i <= 12; i++)
            assertTrue(mask.nodeVisible(model.sourceIndex(model.getSourceNodeByExactName("RND_" + i))));
    }
}
