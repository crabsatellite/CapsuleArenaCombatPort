package dev.combatcontent.protocol;

import java.util.ArrayList;
import java.util.List;

import static dev.combatcontent.protocol.ProtocolJson.*;

/** Authored oriented launch volumes and their forced movement steps. */
public record MapTransportDocument(ContentId id, List<Pad> pads) {
    public static final String PROFILE = "combatcontent:map-transports/1";
    public static final String PLACEMENT = "combatcontent:map-transport-placement/1";

    public record Pad(List<Float> position, List<Float> direction, List<Float> up,
                      List<Float> halfExtents, float speed, float duration) {
        public Pad {
            position = List.copyOf(position);
            direction = List.copyOf(direction);
            up = List.copyOf(up);
            halfExtents = List.copyOf(halfExtents);
            if (!valid(position) || !valid(direction) || !valid(up) || !valid(halfExtents)
                    || halfExtents.stream().anyMatch(n -> n <= 0)
                    || !Float.isFinite(speed) || speed < 1 || speed > 100
                    || !Float.isFinite(duration) || duration < 1 || duration > 300)
                throw bad("invalid map transport");
            double forwardLength = Math.sqrt(dot(direction, direction));
            double upLength = Math.sqrt(dot(up, up));
            if (forwardLength < .5 || forwardLength > 1.5 || upLength < .5 || upLength > 1.5
                    || Math.abs(dot(direction, up)) > .02 * forwardLength * upLength)
                throw bad("invalid map transport axes");
        }
    }

    public record Placement(ContentId dimension, ContentId transports, List<Double> origin, double unitsPerBlock) {
        public Placement {
            java.util.Objects.requireNonNull(dimension);
            java.util.Objects.requireNonNull(transports);
            origin = List.copyOf(origin);
            if (origin.size() != 3 || origin.stream().anyMatch(n -> !Double.isFinite(n))
                    || !Double.isFinite(unitsPerBlock) || unitsPerBlock <= 0)
                throw bad("invalid map transport placement");
        }
    }

    public MapTransportDocument {
        java.util.Objects.requireNonNull(id);
        pads = List.copyOf(pads);
        if (pads.isEmpty() || pads.size() > 64) throw bad("map transport count");
    }

    public static MapTransportDocument decode(HostDataDocument document) {
        if (!PROFILE.equals(document.profile())) throw bad("expected map transports");
        var data = document.data();
        fields(data, "pads");
        var rows = array(data.get("pads"));
        if (rows.isEmpty() || rows.size() > 64) throw bad("map transport count");
        var pads = new ArrayList<Pad>();
        for (var value : rows) {
            var row = object(value);
            fields(row, "position", "direction", "up", "halfExtents", "speed", "duration");
            pads.add(new Pad(vector(row.get("position"), 3), vector(row.get("direction"), 3),
                    vector(row.get("up"), 3), vector(row.get("halfExtents"), 3),
                    number(row.get("speed")), number(row.get("duration"))));
        }
        return new MapTransportDocument(document.id(), pads);
    }

    public static Placement decodePlacement(HostDataDocument document) {
        if (!PLACEMENT.equals(document.profile())) throw bad("expected map transport placement");
        var row = document.data();
        fields(row, "dimension", "transports", "origin", "unitsPerBlock");
        var coords = array(row.get("origin"));
        if (coords.size() != 3) throw bad("map transport origin has three coordinates");
        return new Placement(new ContentId(string(row.get("dimension"))), new ContentId(string(row.get("transports"))),
                List.of(number64(coords.get(0)), number64(coords.get(1)), number64(coords.get(2))),
                number64(row.get("unitsPerBlock")));
    }

    private static boolean valid(List<Float> triple) {
        return triple.size() == 3 && triple.stream().allMatch(Float::isFinite);
    }

    private static double dot(List<Float> a, List<Float> b) {
        return (double) a.get(0) * b.get(0) + (double) a.get(1) * b.get(1) + (double) a.get(2) * b.get(2);
    }
}
