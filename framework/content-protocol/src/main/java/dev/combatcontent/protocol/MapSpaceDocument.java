package dev.combatcontent.protocol;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Base64;
import java.util.List;
import java.util.Objects;

import static dev.combatcontent.protocol.ProtocolJson.*;

/** Authored space play area, flat lower terrain and raw, source-ordered terrain cells. */
public record MapSpaceDocument(ContentId id, double floorY, double terrainHalfX, double terrainHalfZ,
                               double playHalfX, double playHalfZ, double cellSize,
                               int columns, int rows, int[] terrainFlags) {
    public static final String PROFILE = "combatcontent:map-space/1";
    public static final String PLACEMENT = "combatcontent:map-space-placement/1";
    private static final int MAX_CELLS = 1_048_576;

    public MapSpaceDocument {
        Objects.requireNonNull(id);
        if (!Double.isFinite(floorY) || !positive(terrainHalfX) || !positive(terrainHalfZ)
                || !positive(playHalfX) || !positive(playHalfZ) || !positive(cellSize)
                || playHalfX > terrainHalfX || playHalfZ > terrainHalfZ
                || columns < 1 || rows < 1 || (long)columns * rows > MAX_CELLS
                || (int)(terrainHalfX * 2 / cellSize) != columns || (int)(terrainHalfZ * 2 / cellSize) != rows
                || terrainFlags.length != columns * rows)
            throw bad("invalid space map bounds or terrain cell grid");
        terrainFlags = terrainFlags.clone();
    }

    @Override public int[] terrainFlags() { return terrainFlags.clone(); }

    /** Row zero is at +Z. The source coordinate sample clamps to the edge cells. */
    public int flagsAt(double x, double z) {
        int column = Math.clamp((int)((x + terrainHalfX) / cellSize), 0, columns - 1);
        int row = Math.clamp((int)((terrainHalfZ - z) / cellSize), 0, rows - 1);
        return terrainFlags[row * columns + column];
    }

    public record Placement(ContentId dimension, ContentId space, List<Double> origin, double unitsPerBlock) {
        public Placement {
            Objects.requireNonNull(dimension);
            Objects.requireNonNull(space);
            origin = List.copyOf(origin);
            if (origin.size() != 3 || origin.stream().anyMatch(value -> !Double.isFinite(value))
                    || !positive(unitsPerBlock))
                throw bad("invalid space map placement");
        }
    }

    public static MapSpaceDocument decode(HostDataDocument document) {
        if (!PROFILE.equals(document.profile())) throw bad("expected authored space map");
        var data = document.data();
        fields(data, "floorY", "terrainHalfX", "terrainHalfZ", "playHalfX", "playHalfZ",
                "cellSize", "columns", "rows", "terrainFlagsU32Le");
        int columns = integer(data.get("columns"));
        int rows = integer(data.get("rows"));
        if (columns < 1 || rows < 1 || (long)columns * rows > MAX_CELLS)
            throw bad("invalid space map cell count");
        int count = columns * rows;
        String encoded = string(data.get("terrainFlagsU32Le"));
        if (encoded.length() != ((count * 4 + 2) / 3) * 4) throw bad("invalid space map grid byte count");
        byte[] cells = Base64.getDecoder().decode(encoded);
        if (cells.length != count * 4) throw bad("invalid space map grid byte count");
        int[] flags = new int[count];
        ByteBuffer.wrap(cells).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(flags);
        return new MapSpaceDocument(document.id(), number64(data.get("floorY")),
                number64(data.get("terrainHalfX")), number64(data.get("terrainHalfZ")),
                number64(data.get("playHalfX")), number64(data.get("playHalfZ")),
                number64(data.get("cellSize")), columns, rows, flags);
    }

    public static Placement decodePlacement(HostDataDocument document) {
        if (!PLACEMENT.equals(document.profile())) throw bad("expected space map placement");
        var data = document.data();
        fields(data, "dimension", "space", "origin", "unitsPerBlock");
        var origin = array(data.get("origin"));
        if (origin.size() != 3) throw bad("space map origin must have three coordinates");
        return new Placement(new ContentId(string(data.get("dimension"))), new ContentId(string(data.get("space"))),
                List.of(number64(origin.get(0)), number64(origin.get(1)), number64(origin.get(2))),
                number64(data.get("unitsPerBlock")));
    }

    private static boolean positive(double value) { return Double.isFinite(value) && value > 0; }
}
