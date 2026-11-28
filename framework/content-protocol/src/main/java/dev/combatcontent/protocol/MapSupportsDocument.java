package dev.combatcontent.protocol;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import static dev.combatcontent.protocol.ProtocolJson.*;

/** Identities and collision cells of the destructible supports in a placed battle map. */
public record MapSupportsDocument(ContentId id, ContentId dimension, Cell origin, List<Support> supports) {
    public static final String PROFILE = "combatcontent:map-supports/1";

    public record Cell(int x, int y, int z) { }
    public record Carrier(Cell cell, ContentId block) {
        public Carrier { Objects.requireNonNull(cell); Objects.requireNonNull(block); }
    }

    public record Support(ContentId id, List<Carrier> carriers) {
        public Support {
            Objects.requireNonNull(id);
            carriers = List.copyOf(carriers);
            if (carriers.isEmpty() || carriers.size() > 2048) throw bad("invalid support carrier count");
        }
    }

    public MapSupportsDocument {
        Objects.requireNonNull(id);
        Objects.requireNonNull(dimension);
        Objects.requireNonNull(origin);
        supports = List.copyOf(supports);
        if (supports.isEmpty() || supports.size() > 256) throw bad("invalid support count");
        var identities = new HashSet<ContentId>();
        var positions = new HashSet<Cell>();
        for (var support : supports) {
            if (!identities.add(support.id())) throw bad("duplicate support identity");
            for (var carrier : support.carriers()) {
                if (!positions.add(carrier.cell())) throw bad("duplicate support carrier location");
                try {
                    Math.addExact(origin.x(),carrier.cell().x());
                    Math.addExact(origin.y(),carrier.cell().y());
                    Math.addExact(origin.z(),carrier.cell().z());
                } catch (ArithmeticException overflow) {
                    throw bad("support carrier location overflows its placed origin");
                }
                if (positions.size() > 8192) throw bad("too many support carrier locations");
            }
        }
    }

    public static MapSupportsDocument decode(HostDataDocument document) {
        if (!PROFILE.equals(document.profile())) throw bad("expected map support bindings");
        var data = document.data();
        fields(data,"dimension","origin","supports");
        var supports = new ArrayList<Support>();
        for (var entry : array(data.get("supports"))) {
            var support = object(entry);
            fields(support,"id","carriers");
            var carriers = new ArrayList<Carrier>();
            for (var member : array(support.get("carriers"))) {
                var row = object(member);
                fields(row,"cell","block");
                carriers.add(new Carrier(cell(row.get("cell")),new ContentId(string(row.get("block")))));
            }
            supports.add(new Support(new ContentId(string(support.get("id"))),carriers));
        }
        return new MapSupportsDocument(document.id(),new ContentId(string(data.get("dimension"))),
                cell(data.get("origin")),supports);
    }

    private static Cell cell(com.google.gson.JsonElement value) {
        var values = array(value);
        if (values.size() != 3) throw bad("support cells need three block coordinates");
        return new Cell(integer(values.get(0)),integer(values.get(1)),integer(values.get(2)));
    }
}
