package dev.combatcontent.protocol;

import com.google.gson.JsonElement;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Immutable scene regions, directed route costs and direct passage between regions. */
public final class NavigationMeshDocument {
    public static final String PROFILE = "combatcontent:navigation-mesh/1";
    public static final int MAX_DOCUMENT_BYTES = ProtocolJson.MAX_DOCUMENT_BYTES;
    private static final int MAX_REGIONS = 2048;

    public record Point(float x,float y,float z) {}
    public record Region(Point center,List<Point> corners,boolean enabled) {}

    private final ContentId id;
    private final List<Float> bounds;
    private final List<Region> regions;
    private final List<List<Integer>> neighbors;
    private final FloatBuffer costs;
    private final byte[] passages;
    private final List<List<Point>> firingPositions;

    private NavigationMeshDocument(ContentId id,List<Float> bounds,List<Region> regions,
                                   FloatBuffer costs,byte[] passages,List<List<Integer>> neighbors,
                                   List<List<Point>> firingPositions) {
        this.id=id;
        this.bounds=bounds;
        this.regions=List.copyOf(regions);
        this.costs=costs.asReadOnlyBuffer();
        this.passages=passages;
        this.neighbors=neighbors;
        this.firingPositions=firingPositions;
    }

    public ContentId id() { return id; }
    public List<Float> bounds() { return bounds; }
    public List<Region> regions() { return regions; }
    public List<Integer> neighbors(int region) { return neighbors.get(region); }
    public float cost(int from,int to) { return costs.get(pair(from,to)); }
    public boolean hasFiringPositions() { return !firingPositions.isEmpty(); }
    public List<Point> firingPositionsFor(int target) { return firingPositions.get(target); }

    public boolean clearPassage(int from,int to) {
        int index=pair(from,to);
        return (passages[index/8] & (1 << (index%8))) != 0;
    }

    private int pair(int from,int to) {
        int size=regions.size();
        if (from<0 || to<0 || from>=size || to>=size) throw bad("navigation region out of range");
        return from*size+to;
    }

    public static NavigationMeshDocument decode(HostDataDocument document) {
        if (!PROFILE.equals(document.profile())) throw bad("unsupported navigation mesh profile");
        var data=document.data();
        var names=new HashSet<>(Set.of("bounds","regions","pathCosts","clearPaths"));
        if (data.has("neighbors")) names.add("neighbors");
        if (data.has("firingPositions")) names.add("firingPositions");
        fields(data,names.toArray(String[]::new));
        var bounds=vector(data.get("bounds"),6);
        for (int i=0;i<3;i++) if (bounds.get(i)>bounds.get(i+3)) throw bad("invalid navigation bounds");
        var rows=array(data.get("regions"));
        if (rows.isEmpty() || rows.size()>MAX_REGIONS) throw bad("navigation region count");
        var regions=new ArrayList<Region>(rows.size());
        for (var element : rows) {
            var row=object(element);
            fields(row,"center","corners","enabled");
            var points=array(row.get("corners"));
            if (points.size()!=3 && points.size()!=4) throw bad("navigation region requires three or four corners");
            var corners=new ArrayList<Point>(points.size());
            for (var p : points) corners.add(point(p));
            regions.add(new Region(point(row.get("center")),List.copyOf(corners),bool(row.get("enabled"))));
        }
        int pairs=rows.size()*rows.size();
        var costBytes=matrix(data.get("pathCosts"),pairs*Float.BYTES);
        var costs=ByteBuffer.wrap(costBytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
        for (int i=0;i<pairs;i++) {
            float cost=costs.get(i);
            if (!Float.isFinite(cost) || (cost<0 && cost!=-1)) throw bad("invalid navigation path cost");
        }
        var clear=matrix(data.get("clearPaths"),(pairs+7)/8);
        int trailing=pairs%8;
        if (trailing!=0 && ((clear[clear.length-1]&0xff)>>>trailing)!=0)
            throw bad("unused navigation passage bits must be zero");
        return new NavigationMeshDocument(document.id(),bounds,regions,costs,clear,
                decodeNeighbors(data.get("neighbors"),regions.size()),
                decodeFiringPositions(data.get("firingPositions"),regions.size()));
    }

    private static List<List<Point>> decodeFiringPositions(JsonElement input,int count) {
        if (input==null) return List.of();
        var data=object(input);
        fields(data,"points","targets");
        var pointRows=array(data.get("points"));
        if (pointRows.size()>count*count) throw bad("navigation firing point count");
        var points=new ArrayList<Point>(pointRows.size());
        for (var row:pointRows) points.add(point(row));
        var targets=array(data.get("targets"));
        if (targets.size()!=count) throw bad("navigation firing position dimensions differ");
        var result=new ArrayList<List<Point>>(count);
        for (var target:targets) {
            var entries=array(target);
            if (entries.size()>count) throw bad("navigation firing position row exceeds region count");
            var candidates=new ArrayList<Point>(entries.size());
            for (var entry:entries) {
                int index=integer(entry);
                if (index<0 || index>=points.size()) throw bad("invalid navigation firing point index");
                candidates.add(points.get(index));
            }
            result.add(List.copyOf(candidates));
        }
        return List.copyOf(result);
    }

    private static List<List<Integer>> decodeNeighbors(JsonElement input,int count) {
        if (input==null) return java.util.Collections.nCopies(count,List.of());
        var rows=array(input);
        if (rows.size()!=count) throw bad("navigation neighbor dimensions differ");
        var result=new ArrayList<List<Integer>>(count);
        var membership=new ArrayList<HashSet<Integer>>(count);
        for (int i=0;i<count;i++) {
            var neighbors=new ArrayList<Integer>();
            var seen=new HashSet<Integer>();
            for (var value : array(rows.get(i))) {
                int neighbor=integer(value);
                if (neighbor==i || neighbor<0 || neighbor>=count || !seen.add(neighbor))
                    throw bad("invalid navigation neighbor");
                neighbors.add(neighbor);
            }
            result.add(List.copyOf(neighbors));
            membership.add(seen);
        }
        for (int i=0;i<count;i++) {
            for (int neighbor : result.get(i)) {
                if (!membership.get(neighbor).contains(i)) throw bad("navigation neighbor relation must be reciprocal");
            }
        }
        return List.copyOf(result);
    }

    private static Point point(JsonElement input) {
        var values=vector(input,3);
        return new Point(values.get(0),values.get(1),values.get(2));
    }

    private static byte[] matrix(JsonElement input,int expectedBytes) {
        String encoded=string(input);
        if (encoded.length()!=4*((expectedBytes+2)/3)) throw bad("navigation matrix dimensions differ");
        byte[] bytes=Base64.getDecoder().decode(encoded);
        if (bytes.length!=expectedBytes) throw bad("navigation matrix byte length differs");
        return bytes;
    }
}
