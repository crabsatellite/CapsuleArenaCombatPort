package dev.capsulearena.tools.convert;

import dev.combatcontent.protocol.*;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.*;
import java.util.*;

final class MapStartPackImporter {
    static int run(String[] args, PrintStream out) throws IOException {
        if (args.length != 4)
            throw new IllegalArgumentException("--map-start-pack <prepared-documents> <NEW-output> <pack-id> <license>");
        Path input = Path.of(args[0]).toRealPath();
        Path output = Path.of(args[1]).toAbsolutePath().normalize();
        if (output.startsWith(input) || Files.exists(output, LinkOption.NOFOLLOW_LINKS))
            throw new FileAlreadyExistsException(output.toString());
        List<Path> files;
        try (var directory = Files.list(input)) {
            files = directory.sorted().limit(257).toList();
        }
        if (files.isEmpty() || files.size() > 256) throw new IllegalArgumentException("map document count");
        var contents = new LinkedHashMap<String, byte[]>();
        var entries = new ArrayList<PackManifest.Entry>();
        var poses = new HashSet<ContentId>();
        var transports = new HashSet<ContentId>();
        var hazards = new HashSet<ContentId>();
        var spaces = new HashSet<ContentId>();
        var supportDimensions = new HashSet<ContentId>();
        var spaceReferences = new ArrayList<MapSpaceDocument.Placement>();
        var hazardReferences = new ArrayList<MapHazardsDocument.Placement>();
        var references = new ArrayList<MapStartPlacementDocument>();
        var transportReferences = new ArrayList<MapTransportDocument.Placement>();
        int totalBytes = 0;
        for (Path file : files) {
            String name = file.getFileName().toString();
            if (!name.matches("[a-z0-9_.-]+\\.json") || name.equals("pack.json")
                    || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                throw new IOException("expected portable map documents");
            byte[] bytes;
            try (var stream = Files.newInputStream(file)) {
                bytes = stream.readNBytes(HostDataDocument.MAX_DATA_BYTES + 1);
            }
            totalBytes += bytes.length;
            if (totalBytes > HostDataDocument.MAX_DATA_BYTES) throw new IOException("map documents exceed byte budget");
            var document = HostDataDocument.decode(bytes);
            switch (document.profile()) {
                case MapStartPosesDocument.PROFILE -> poses.add(MapStartPosesDocument.decode(document).id());
                case MapStartPlacementDocument.PROFILE -> references.add(MapStartPlacementDocument.decode(document));
                case MapTransportDocument.PROFILE -> transports.add(MapTransportDocument.decode(document).id());
                case MapTransportDocument.PLACEMENT -> transportReferences.add(MapTransportDocument.decodePlacement(document));
                case MapHazardsDocument.PROFILE -> hazards.add(MapHazardsDocument.decode(document).id());
                case MapHazardsDocument.PLACEMENT -> hazardReferences.add(MapHazardsDocument.decodePlacement(document));
                case MapSpaceDocument.PROFILE -> spaces.add(MapSpaceDocument.decode(document).id());
                case MapSpaceDocument.PLACEMENT -> spaceReferences.add(MapSpaceDocument.decodePlacement(document));
                case MapSupportsDocument.PROFILE -> {
                    if (!supportDimensions.add(MapSupportsDocument.decode(document).dimension()))
                        throw new IllegalArgumentException("ambiguous map support bindings");
                }
                default -> throw new IllegalArgumentException("unsupported map document");
            }
            contents.put(name, bytes);
            entries.add(new PackManifest.Entry(document.id(), "host_data", name, FolderPack.sha256(bytes)));
        }
        if ((poses.isEmpty() && transports.isEmpty() && hazards.isEmpty() && spaces.isEmpty() && supportDimensions.isEmpty()) || references.stream().anyMatch(ref -> !poses.contains(ref.poses()))
                || references.stream().map(MapStartPlacementDocument::dimension).distinct().count() != references.size())
            throw new IllegalArgumentException("unresolved or ambiguous map start placements");
        if (transportReferences.stream().anyMatch(ref -> !transports.contains(ref.transports()))
                || transportReferences.stream().map(MapTransportDocument.Placement::dimension).distinct().count() != transportReferences.size())
            throw new IllegalArgumentException("unresolved or ambiguous map transport placements");
        if (hazardReferences.stream().anyMatch(ref -> !hazards.contains(ref.hazards()))
                || hazardReferences.stream().map(MapHazardsDocument.Placement::dimension).distinct().count() != hazardReferences.size())
            throw new IllegalArgumentException("unresolved or ambiguous map hazard placements");
        if (spaceReferences.stream().anyMatch(ref -> !spaces.contains(ref.space()))
                || spaceReferences.stream().map(MapSpaceDocument.Placement::dimension).distinct().count() != spaceReferences.size())
            throw new IllegalArgumentException("unresolved or ambiguous space map placements");
        var manifest = new PackManifest(new ContentId(args[2]), args[3], entries);
        Files.createDirectory(output);
        for (var member : contents.entrySet()) {
            Files.write(output.resolve(member.getKey()), member.getValue(), StandardOpenOption.CREATE_NEW);
        }
        Files.write(output.resolve("pack.json"), manifest.encode(), StandardOpenOption.CREATE_NEW);
        FolderPack.load(output);
        out.println("MAP START PACK VERIFIED maps=" + poses.size() + " placements=" + references.size()
                + " transportMaps=" + transports.size() + " transportPlacements=" + transportReferences.size()
                + " hazardMaps=" + hazards.size() + " hazardPlacements=" + hazardReferences.size()
                + " spaceMaps=" + spaces.size() + " spacePlacements=" + spaceReferences.size()
                + " supportMaps=" + supportDimensions.size());
        return 0;
    }
}
