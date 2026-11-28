package dev.capsulearena.battle;

import dev.capsulearena.entity.UnitEntity;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;
import net.minecraft.world.phys.Vec3;

/** Incremental planar search over individually checked authored space edges. */
final class SpacePathSearch {
    private record Cell(int x, int z) {}
    private record Visit(Cell cell, Vec3 point, Visit parent, double cost, double estimate, long order) {}

    private static final int[][] ADJACENT = {{1,0},{0,1},{-1,0},{0,-1},{1,1},{1,-1},{-1,1},{-1,-1}};
    private static final int[][] LONG = {{2,0},{0,2},{-2,0},{0,-2},{3,0},{0,3},{-3,0},{0,-3}};

    private final Vec3 start, goal;
    private final SourceMapSpace space;
    private final Map<Cell,Double> costs = new HashMap<>();
    private final PriorityQueue<Visit> open = new PriorityQueue<>(
            Comparator.comparingDouble(Visit::estimate).thenComparingLong(Visit::order));
    private Visit result;
    private long order;

    SpacePathSearch(SourceMapSpace space, Vec3 start, Vec3 goal) {
        this.space=space;
        this.start=start;
        this.goal=new Vec3(goal.x,start.y,goal.z);
        Cell origin=new Cell(0,0);
        costs.put(origin,0.0);
        open.add(new Visit(origin,start,null,0,start.distanceTo(this.goal),order++));
    }

    boolean targets(Vec3 target) {
        var delta=goal.subtract(target);
        return delta.horizontalDistanceSqr() <= space.stepCell()*space.stepCell();
    }

    boolean pending() { return result==null && !open.isEmpty(); }

    Vec3 next(UnitEntity actor) {
        for (int step=0; step<4 && pending(); step++) {
            var parent=open.remove();
            if (parent.cost()!=costs.get(parent.cell())) continue;
            if (parent.point().distanceTo(goal)<=space.stepCell()*4
                    && space.clearAirEdge(actor,parent.point(),goal)) {
                result=new Visit(parent.cell(),goal,parent,parent.estimate(),parent.estimate(),order++);
                break;
            }
            int admitted=0;
            for (int[] offset:ADJACENT) if (expand(actor,parent,offset)) admitted++;
            if (admitted<ADJACENT.length)
                for (int[] offset:LONG) expand(actor,parent,offset);
        }
        Vec3 actual=actor.position();
        for (Visit node=result==null?open.peek():result; node!=null && node.parent()!=null; node=node.parent()) {
            Vec3 point=new Vec3(node.point().x,actual.y,node.point().z);
            if (actual.distanceToSqr(point)>.25 && space.clearAirEdge(actor,actual,point)) return point;
        }
        return null;
    }

    private boolean expand(UnitEntity actor, Visit parent, int[] offset) {
        var cell=new Cell(parent.cell().x()+offset[0],parent.cell().z()+offset[1]);
        var point=start.add(cell.x()*space.stepCell(),0,cell.z()*space.stepCell());
        if (!space.clearAirEdge(actor,parent.point(),point)) return false;
        double cost=parent.cost()+parent.point().distanceTo(point);
        Double previous=costs.get(cell);
        if (previous==null ? costs.size()<8192 : cost<previous) {
            costs.put(cell,cost);
            open.add(new Visit(cell,point,parent,cost,cost+point.distanceTo(goal),order++));
        }
        return true;
    }
}
