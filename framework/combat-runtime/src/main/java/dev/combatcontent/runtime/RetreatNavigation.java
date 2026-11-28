package dev.combatcontent.runtime;

import dev.combatcontent.protocol.NavigationMeshDocument;
import dev.combatcontent.protocol.NavigationMeshDocument.Point;
import java.util.List;
import java.util.TreeMap;
import java.util.function.IntUnaryOperator;

/** Resolves the stage's direct-passage and path-cost data into ordered retreat choices. */
public final class RetreatNavigation {
    private RetreatNavigation() {}

    public static int regionAt(NavigationMeshDocument mesh,double x,double z) {
        var regions=mesh.regions();
        for (int i=0;i<regions.size();i++) {
            var c=regions.get(i).corners();
            if (contains(x,z,c.get(0),c.get(1),c.get(2))
                    || c.size()==4 && contains(x,z,c.get(1),c.get(2),c.get(3))) return i;
        }
        return -1;
    }

    public static List<Integer> rankedDestinations(NavigationMeshDocument mesh,int actor,int opponent) {
        if (actor<0 || opponent<0) return List.of();
        var regions=mesh.regions();
        var ranked=new TreeMap<Float,Integer>();
        boolean hasLowDestination=false;
        for (int i=0;i<regions.size();i++) {
            var candidate=regions.get(i);
            if (i==opponent || !candidate.enabled() || !mesh.clearPassage(i,actor)) continue;
            float cost=mesh.cost(opponent,i);
            if (cost<0) continue;
            float height=candidate.center().y();
            float score=cost+height;
            ranked.putIfAbsent(score==0?0f:score,i);
            hasLowDestination|=height<20;
        }
        boolean lowOnly=hasLowDestination;
        return ranked.values().stream().filter(i->!lowOnly || regions.get(i).center().y()<20).limit(3).toList();
    }

    /** With no ranked destination the source qualifies a neighbor and returns the actor's region center. */
    public static boolean qualifyStandstill(NavigationMeshDocument mesh,int actor,IntUnaryOperator random) {
        var neighbors=mesh.neighbors(actor);
        var regions=mesh.regions();
        float height=regions.get(actor).center().y();
        if (neighbors.stream().noneMatch(i->eligibleNeighbor(regions.get(i),height))) return false;
        // A malformed or hostile random stream must not be able to stall a match.
        for (int attempt=0;attempt<32_768;attempt++) {
            int neighbor=neighbors.get(random.applyAsInt(neighbors.size()));
            if (eligibleNeighbor(regions.get(neighbor),height)) {
                random.applyAsInt(1);
                return true;
            }
        }
        return false;
    }

    private static boolean eligibleNeighbor(NavigationMeshDocument.Region neighbor,float height) {
        return neighbor.enabled() && neighbor.center().y()-height<=700;
    }

    private static boolean contains(double x,double z,Point a,Point b,Point c) {
        double area=edge(c.x(),c.z(),a,b);
        if (area==0) return false;
        double first=edge(x,z,a,b);
        double second=edge(x,z,b,c);
        double third=edge(x,z,c,a);
        return area>0 ? first>=0 && second>=0 && third>=0 : first<=0 && second<=0 && third<=0;
    }

    private static double edge(double x,double z,Point a,Point b) {
        return ((double)b.x()-a.x())*(z-a.z()) - ((double)b.z()-a.z())*(x-a.x());
    }
}
