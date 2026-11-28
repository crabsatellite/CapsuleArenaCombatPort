package dev.combatcontent.runtime;

import dev.combatcontent.protocol.NavigationMeshDocument;
import dev.combatcontent.protocol.NavigationMeshDocument.Point;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/** Selects an authored firing position from the scene's ordered proposals and directed costs. */
public final class FiringPositionNavigation {
    private record Candidate(Point point,int region) {}

    private final NavigationMeshDocument mesh;
    private final Map<Point,Integer> proposalRegions=new HashMap<>();

    public FiringPositionNavigation(NavigationMeshDocument mesh) {
        if (!mesh.hasFiringPositions()) throw new IllegalArgumentException("Navigation mesh has no firing positions");
        this.mesh=mesh;
    }

    public Point select(Point actor,Point target,float maxRange) {
        int actorRegion=regionAt(actor), targetRegion=regionAt(target);
        if (actorRegion<0 || targetRegion<0) return target;

        // Equal costs keep the first proposal in the source matrix's region order.
        var ranked=new TreeMap<Float,Candidate>();
        for (Point point:mesh.firingPositionsFor(targetRegion)) {
            int region=proposalRegions.computeIfAbsent(point,this::regionAt);
            if (region<0) continue;
            float cost=mesh.cost(actorRegion,region);
            if (cost>=0) ranked.putIfAbsent(cost==0?0f:cost,new Candidate(point,region));
        }
        if (ranked.isEmpty()) return target;

        float radius=maxRange==0?1_000_000:maxRange;
        for (var candidate:ranked.values()) {
            if (candidate.region()!=actorRegion && mesh.cost(targetRegion,candidate.region())>=0
                    && distance(target,candidate.point())<radius && distance(actor,candidate.point())>10) {
                return candidate.point();
            }
        }
        return mesh.regions().get(targetRegion).center();
    }

    private int regionAt(Point position) {
        return RetreatNavigation.regionAt(mesh,position.x(),position.z());
    }

    private static float distance(Point first,Point second) {
        float x=first.x()-second.x(), y=first.y()-second.y(), z=first.z()-second.z();
        return (float)Math.sqrt((float)((double)x*x+(double)y*y+(double)z*z));
    }
}
