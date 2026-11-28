package dev.combatcontent.protocol;

import java.util.ArrayList;
import java.util.List;

import static dev.combatcontent.protocol.ProtocolJson.*;

/** Twelve ordinal PvP start poses in a common authored map coordinate system. */
public record MapStartPosesDocument(ContentId id, List<Pose> slots) {
    public static final String PROFILE = "combatcontent:map-start-poses/1";
    public static final int SLOT_COUNT = 12;

    public record Pose(List<Float> position, List<Float> direction) {
        public Pose {
            position = List.copyOf(position);
            direction = List.copyOf(direction);
            if (position.size() != 3 || direction.size() != 3
                    || position.stream().anyMatch(v -> !Float.isFinite(v))
                    || direction.stream().anyMatch(v -> !Float.isFinite(v))
                    || Math.hypot(direction.get(0), direction.get(2)) < 1e-6)
                throw bad("invalid map start pose");
        }
    }

    public MapStartPosesDocument {
        java.util.Objects.requireNonNull(id);
        slots = List.copyOf(slots);
        if (slots.size() != SLOT_COUNT) throw bad("map start poses require 12 slots");
    }

    public static MapStartPosesDocument decode(HostDataDocument document) {
        if (!PROFILE.equals(document.profile())) throw bad("unsupported map start poses profile");
        var data = document.data();
        fields(data, "slots");
        var rows = array(data.get("slots"));
        if (rows.size() != SLOT_COUNT) throw bad("map start poses require 12 slots");
        var poses = new ArrayList<Pose>(SLOT_COUNT);
        for (int index = 0; index < SLOT_COUNT; index++) {
            var row = object(rows.get(index));
            fields(row, "slot", "position", "direction");
            if (integer(row.get("slot")) != index) throw bad("map start pose slot order");
            poses.add(new Pose(vector(row.get("position"), 3), vector(row.get("direction"), 3)));
        }
        return new MapStartPosesDocument(document.id(), poses);
    }
}
