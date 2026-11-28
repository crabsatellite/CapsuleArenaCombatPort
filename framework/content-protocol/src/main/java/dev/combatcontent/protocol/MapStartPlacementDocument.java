package dev.combatcontent.protocol;

import java.util.List;

import static dev.combatcontent.protocol.ProtocolJson.*;

/** Explicit placement of a start-pose document in a host dimension. */
public record MapStartPlacementDocument(ContentId dimension, ContentId poses, List<Double> origin,
                                        double unitsPerBlock) {
    public static final String PROFILE = "combatcontent:map-start-placement/1";

    public MapStartPlacementDocument {
        java.util.Objects.requireNonNull(dimension);
        java.util.Objects.requireNonNull(poses);
        origin = List.copyOf(origin);
        if (origin.size() != 3 || origin.stream().anyMatch(n -> !Double.isFinite(n))
                || !Double.isFinite(unitsPerBlock) || unitsPerBlock <= 0)
            throw bad("invalid map start placement");
    }

    public static MapStartPlacementDocument decode(HostDataDocument document) {
        if (!PROFILE.equals(document.profile())) throw bad("unsupported placement profile");
        var row = document.data();
        fields(row, "dimension", "poses", "origin", "unitsPerBlock");
        var coords = array(row.get("origin"));
        if (coords.size() != 3) throw bad("map placement origin requires three coordinates");
        return new MapStartPlacementDocument(new ContentId(string(row.get("dimension"))),
                new ContentId(string(row.get("poses"))),
                List.of(number64(coords.get(0)), number64(coords.get(1)), number64(coords.get(2))),
                number64(row.get("unitsPerBlock")));
    }
}
