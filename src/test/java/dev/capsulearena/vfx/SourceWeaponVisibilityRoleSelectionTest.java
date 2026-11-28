package dev.capsulearena.vfx;

import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.combat.SourceWeaponNodeScripts;
import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.format.ZoaModParser;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A ChangeWeapon only this client's cinematic role runs (22121, CALL at PC 20) and the replicated
 * calls after it. 22121's groups are BS, GN_Lan, BR01, BR01: the third weapon and the special share
 * BR01, so the accepted change shows the same weapon; what it does is refresh the groups at once.
 */
class SourceWeaponVisibilityRoleSelectionTest {
    private static final String FORM = "22121";
    private static final Path ASSETS = Path.of("content/original/assets/" + ContentIdentity.namespace()
            + "/" + ContentIdentity.root());

    private static List<SourceWeaponVisibility.Node> hierarchy() throws Exception {
        var model = new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(ASSETS.resolve("models/5413.mod")), "5413"));
        return model.getAllBones().stream().map(b -> new SourceWeaponVisibility.Node(b.name, b.parentIdx)).toList();
    }

    private static int groupCount() throws Exception {
        var weapon = JsonParser.parseString(Files.readString(ASSETS.resolve("units/" + FORM + ".json")))
                .getAsJsonObject().getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("3");
        return SourceWeaponNodeScripts.profile(FORM, 3, weapon.get("sourceWeaponId").getAsInt()).groupCount();
    }

    @Test void roleSelectionShowsTheThirdWeaponAndTheReplicatedCatchUpRefreshesNothing() throws Exception {
        var nodes = hierarchy();
        var groups = SourceWeaponVisibility.groups(FORM);
        assertTrue(groups.size() > 3, "22121 has a special weapon group");
        var state = new SourceWeaponVisibilityState(nodes);
        var special = state.update(FORM, 3, -1, -1, List.of(), false);

        assertFalse(state.applyRoleSelection(FORM, 3, groupCount(), slot -> -1, slot -> -1),
                "a same-slot call accepts nothing");
        assertTrue(state.applyRoleSelection(FORM, 2, groupCount(), slot -> -1, slot -> -1));
        var third = SourceWeaponVisibility.select(special, FORM, 2, nodes);
        assertEquals(third, state.snapshot());

        // An OBS SHOW of another group while the role selection holds survives the replicated
        // ChangeWeapon(THIRD): on this client that call is a same-slot call, with no refresh.
        state.writeObs(groups.get(0), true);
        var shown = state.snapshot();
        assertNotEquals(third, shown);
        assertEquals(shown, state.update(FORM, 2, -1, -1, List.of(), false));
        assertEquals(1, state.takeAbsorbedSelectionChanges());
        assertEquals(0, state.takeAbsorbedSelectionChanges());

        // A replicated change to another slot moves this client as usual.
        assertEquals(SourceWeaponVisibility.select(shown, FORM, 1, nodes),
                state.update(FORM, 1, -1, -1, List.of(), false));
        assertEquals(0, state.takeAbsorbedSelectionChanges());
    }

    @Test void withoutARoleSelectionReplicatedChangesRefreshAsBefore() throws Exception {
        var nodes = hierarchy();
        var state = new SourceWeaponVisibilityState(nodes);
        var special = state.update(FORM, 3, -1, -1, List.of(), false);
        state.writeObs(SourceWeaponVisibility.groups(FORM).get(0), true);
        var shown = state.snapshot();
        assertNotEquals(special, shown);
        var refreshed = state.update(FORM, 2, -1, -1, List.of(), false);
        assertEquals(SourceWeaponVisibility.select(shown, FORM, 2, nodes), refreshed);
        assertNotEquals(shown, refreshed, "the observer's accepted change re-hides the shown group");
        assertEquals(0, state.takeAbsorbedSelectionChanges());
    }
}
