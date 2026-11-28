package dev.combatcontent.protocol;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static dev.combatcontent.protocol.ProtocolJson.*;

/** Authored death volumes. Bounds are expressed in map units before placement. */
public record MapHazardsDocument(ContentId id, List<Bounds> zones) {
    public static final String PROFILE = "combatcontent:map-hazards/1";
    public static final String PLACEMENT = "combatcontent:map-hazards-placement/1";

    public record Bounds(List<Double> min, List<Double> max) {
        public Bounds {
            min = checkedPoint(min);
            max = checkedPoint(max);
            for (int axis = 0; axis < 3; axis++) {
                if (min.get(axis) >= max.get(axis))
                    throw bad("map hazard requires ordered non-empty bounds");
            }
        }
    }

    public record Placement(ContentId dimension, ContentId hazards, List<Double> origin, double unitsPerBlock) {
        public Placement {
            Objects.requireNonNull(dimension);
            Objects.requireNonNull(hazards);
            origin = checkedPoint(origin);
            if (!Double.isFinite(unitsPerBlock) || unitsPerBlock <= 0)
                throw bad("invalid map hazard scale");
        }
    }

    public MapHazardsDocument {
        Objects.requireNonNull(id);
        zones = List.copyOf(zones);
        if (zones.isEmpty() || zones.size() > 256) throw bad("invalid map hazard count");
    }

    public static MapHazardsDocument decode(HostDataDocument document) {
        if (!PROFILE.equals(document.profile())) throw bad("expected map hazards");
        var data = document.data();
        fields(data, "zones");
        var zones = new ArrayList<Bounds>();
        for (var member : array(data.get("zones"))) {
            var row = object(member);
            fields(row, "min", "max");
            zones.add(new Bounds(point(row.get("min")), point(row.get("max"))));
        }
        return new MapHazardsDocument(document.id(), zones);
    }

    public static Placement decodePlacement(HostDataDocument document) {
        if (!PLACEMENT.equals(document.profile())) throw bad("expected map hazard placement");
        var data = document.data();
        fields(data, "dimension", "hazards", "origin", "unitsPerBlock");
        return new Placement(new ContentId(string(data.get("dimension"))),
                new ContentId(string(data.get("hazards"))), point(data.get("origin")), number64(data.get("unitsPerBlock")));
    }

    private static List<Double> point(com.google.gson.JsonElement input) {
        var row = array(input);
        if (row.size() != 3) throw bad("map points have three coordinates");
        return List.of(number64(row.get(0)), number64(row.get(1)), number64(row.get(2)));
    }

    private static List<Double> checkedPoint(List<Double> point) {
        var result = List.copyOf(point);
        if (result.size() != 3 || result.stream().anyMatch(axis -> !Double.isFinite(axis)))
            throw bad("invalid map point");
        return result;
    }
}
