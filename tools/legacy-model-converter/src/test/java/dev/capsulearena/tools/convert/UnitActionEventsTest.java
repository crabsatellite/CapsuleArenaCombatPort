package dev.capsulearena.tools.convert;

import com.google.gson.*;
import dev.capsulearena.animation.obs.ObsDataStore;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class UnitActionEventsTest {
    /** The generator's {@code animation_ticks_20tps_at_rate}, checked against original weapon data
     * (unit 14004: melee 21/14/15/16 frames at 1.4 -> 10/7/7/8 ticks, release frame 7 -> 4; rifle 31 frames
     * at 1.6 -> 13, release frame 7 -> 3; funnel 31 frames at 1 -> 20). */
    @Test void ticksFollowTheOriginalRounding() {
        assertEquals(10, UnitActionEvents.ticks(21, 1.4f));
        assertEquals(7, UnitActionEvents.ticks(14, 1.4f));
        assertEquals(7, UnitActionEvents.ticks(15, 1.4f));
        assertEquals(8, UnitActionEvents.ticks(16, 1.4f));
        assertEquals(4, UnitActionEvents.ticks(8, 1.4f));
        assertEquals(13, UnitActionEvents.ticks(31, 1.6f));
        assertEquals(3, UnitActionEvents.ticks(8, 1.6f));
        assertEquals(20, UnitActionEvents.ticks(31, 1f));
        assertEquals(1, UnitActionEvents.ticks(1, 1f));
    }

    /** Declarations first (frame -1), then frame groups; control ordinals count every event in that order,
     * as the original OBS parser assigns them; the controls row and weapon timing come from the same events. */
    @Test void eventsControlsAndWeaponTimingShareOneLayout() {
        var actions = JsonParser.parseString("{\"wait_01\":\"1\",\"atk02_stay\":\"2\",\"atk02_run_forward\":\"3\"}").getAsJsonObject();
        var events = JsonParser.parseString("{\"atk02_*\":[{\"frame\":15,\"delay\":3},{\"frame\":10,\"sound\":\"90001\"},{\"frame\":10,\"delay\":1}]}").getAsJsonObject();
        var built = UnitActionEvents.actions(actions, events);
        var stay = built.get("atk02_stay");
        assertEquals(List.of("sdrs\\90001.zsd"), stay.paths());
        assertEquals(List.of(ObsDataStore.RES_TYPE_SOUND), stay.types());
        assertEquals(List.of(new ObsDataStore.RawSelfControl(10, 2, 12, 1f), new ObsDataStore.RawSelfControl(15, 3, 12, 3f)), stay.controls());
        assertEquals(List.of(10), stay.releaseFrames());
        assertTrue(built.get("wait_01").controls().isEmpty());
        var frames = Map.of("1", 101, "2", 31, "3", 31);
        var store = UnitActionEvents.presentation(built, frames);
        var data = store.getAnimation("atk02_stay");
        assertEquals("sdrs\\90001.zsd", store.getSourceResource(data, 0).path());
        assertEquals(stay.controls(), store.getCommonActions().stream().filter(c -> c.action().equals("atk02_stay")).findFirst().orElseThrow().selfControls());
        var table = UnitActionEvents.controlsTable(built);
        assertEquals(Set.of("atk02_stay", "atk02_run_forward"), table.keySet());
        assertEquals("[[10,2,12,1.0],[15,3,12,3.0]]", table.getAsJsonObject("atk02_stay").get("controls").toString());
        var weapon = new JsonObject();
        UnitActionEvents.weaponTiming(weapon, JsonParser.parseString("{\"attackSpeedRate\":1.4,\"tokens\":{\"range_fire\":\"atk02_stay\",\"dash01\":\"atk02_run_forward\"}}").getAsJsonObject(), built, frames, "90001");
        assertEquals(15, weapon.getAsJsonObject("sourceAnimationTicks20").get("range_fire").getAsInt());
        assertEquals(20, weapon.getAsJsonObject("sourceAnimationTicks20").get("dash01").getAsInt());
        assertEquals(5, weapon.getAsJsonObject("sourceReleaseTicks20").get("range_fire").getAsInt());
        assertEquals("atk02_stay", weapon.getAsJsonObject("sourceActionTimeline").getAsJsonObject("range_fire").get("bindingObsAction").getAsString());
        assertThrows(IllegalArgumentException.class, () -> UnitActionEvents.actions(actions, JsonParser.parseString("{\"atk09_*\":[]}").getAsJsonObject()));
    }
}
