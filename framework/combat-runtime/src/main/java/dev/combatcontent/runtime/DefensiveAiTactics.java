package dev.combatcontent.runtime;

import java.util.*;

/** Threat geometry only. The host rechecks live action ownership before applying a turn or route. */
public final class DefensiveAiTactics {
    public record Vector(float x,float y,float z){
        public Vector subtract(Vector other){return new Vector(x-other.x,y-other.y,z-other.z);}
        public Vector add(Vector other){return new Vector(x+other.x,y+other.y,z+other.z);}
        public Vector scale(float amount){return new Vector(x*amount,y*amount,z*amount);}
        public double dot(Vector other){return (double)x*other.x+(double)y*other.y+(double)z*other.z;}
        public double length(){return Math.sqrt(dot(this));}
        public boolean finite(){return Float.isFinite(x)&&Float.isFinite(y)&&Float.isFinite(z);}
        public Vector horizontal(){var flat=new Vector(x,0,z);double n=flat.length();return n>1e-9&&Double.isFinite(n)?flat.scale((float)(1/n)):new Vector(0,0,0);}
    }
    public record Threat(Vector point,float weight){}
    public record Facing(Vector direction,double rearRisk,boolean valid,double rearExposure){}
    public record Position(Vector destination,Facing facing,boolean relocate){}
    public record Shield(boolean intact,int coverageMask,int hitType){}
    private DefensiveAiTactics(){}
    private static double bearing(Vector v){return Math.atan2(v.x(),v.z());}
    private static Vector heading(double angle){return new Vector((float)Math.sin(angle),0,(float)Math.cos(angle));}
    private static double wrap(double angle){
        if(!Double.isFinite(angle))return 0;
        angle=(angle+Math.PI)%(2*Math.PI);if(angle<0)angle+=2*Math.PI;return angle-Math.PI;
    }
    public static float turnDegrees(Vector forward,Vector desired,double rate,double elapsedMs){
        if(!forward.finite()||!desired.finite()||forward.horizontal().length()<.5||desired.horizontal().length()<.5
                ||!Double.isFinite(rate)||!Double.isFinite(elapsedMs)||rate<=0||elapsedMs<=0)return 0;
        double delta=wrap(bearing(desired)-bearing(forward))*180/Math.PI;
        double limit=Math.min(15,rate*Math.min(elapsedMs,50)/1000);
        return (float)Math.max(-limit,Math.min(limit,delta));
    }
    public static Facing facing(Vector position,Vector current,List<Threat> threats){
        Facing best=new Facing(current.horizontal(),0,false,0);
        if(!position.finite()||threats.isEmpty()||threats.size()>128)return best;
        var prepared=new ArrayList<Threat>();
        for(var threat:threats){
            if(!threat.point().finite()||!Float.isFinite(threat.weight())||threat.weight()<=0)continue;
            var direction=threat.point().subtract(position).horizontal();
            if(direction.length()>=.5)prepared.add(new Threat(direction,threat.weight()));
        }
        if(prepared.isEmpty())return best;
        var candidates=new ArrayList<Double>();candidates.add(bearing(current));
        for(int i=0;i<144;i++)candidates.add(i*(2*Math.PI/144));
        for(var threat:threats){
            if(!threat.point().finite())continue;
            var direction=threat.point().subtract(position).horizontal();if(direction.length()<.5)continue;
            candidates.add(bearing(direction)-Math.PI/2);candidates.add(bearing(direction)+Math.PI/2);
        }
        double bestScore=1e30,bestRear=1e30;
        for(double angle:candidates){
            var direction=heading(angle);double worst=0,total=0,rear=0;
            for(var threat:prepared){
                double dot=direction.dot(threat.point());if(dot<-.00001)rear=Math.max(rear,-dot);
                double risk=(1-dot)*threat.weight();worst=Math.max(worst,risk);total+=risk;
            }
            double score=worst+total/(prepared.size()*100.0)+Math.abs(wrap(angle-bearing(current)))*.0001;
            if(rear<bestRear-.000001||(Math.abs(rear-bestRear)<=.000001&&score<bestScore)){
                bestRear=rear;bestScore=score;best=new Facing(direction,worst,true,rear);
            }
        }
        return best;
    }
    public static Position position(Vector position,Vector forward,List<Threat> threats,float step){
        var best=new Position(position,facing(position,forward,threats),false);
        if(!best.facing().valid()||!Float.isFinite(step)||step<=0)return best;
        for(int i=0;i<12;i++){
            var candidate=position.add(heading(i*2*Math.PI/12).scale(step));var face=facing(candidate,forward,threats);
            boolean rearBetter=face.rearExposure()<best.facing().rearExposure()-.01;
            boolean sameRear=face.rearExposure()<=best.facing().rearExposure()+.00001;
            if(!face.valid()||(!rearBetter&&(!sameRear||face.rearRisk()>best.facing().rearRisk()-.08)))continue;
            boolean tooClose=false;
            for(var threat:threats){
                if(!threat.point().finite())continue;
                double prior=threat.point().subtract(position).length(),next=threat.point().subtract(candidate).length();
                if(next<180&&next<prior)tooClose=true;
            }
            if(!tooClose)best=new Position(candidate,face,true);
        }
        return best;
    }
    /** Route alternatives after the best defensive destination cannot be reached. */
    public static List<Vector> routeAlternatives(Vector position,Vector anchor,float radius,Facing prior,
            List<Threat> threats,Vector rejected) {
        record Option(Vector point,Facing facing) {}
        if(!position.finite()||!anchor.finite()||!Float.isFinite(radius)||radius<=0||!prior.valid())
            return List.of();
        var options=new ArrayList<Option>();
        for(int i=0;i<12;i++){
            var point=clampToEpisode(position.add(heading(i*2*Math.PI/12).scale(240)),anchor,radius);
            if(point.subtract(position).length()<25||point.subtract(rejected).length()<1)continue;
            boolean tooClose=false;
            for(var threat:threats){
                if(!threat.point().finite())continue;
                double next=threat.point().subtract(point).length();
                if(next<180&&next<threat.point().subtract(position).length()){tooClose=true;break;}
            }
            if(tooClose)continue;
            var candidate=facing(point,prior.direction(),threats);
            if(!candidate.valid()||candidate.rearExposure()>prior.rearExposure()+.00001
                    ||candidate.rearExposure()>=prior.rearExposure()-.01&&candidate.rearRisk()>prior.rearRisk()-.08)
                continue;
            options.add(new Option(point,candidate));
        }
        return options.stream().sorted(Comparator.comparingDouble((Option o)->o.facing().rearExposure())
                .thenComparingDouble(o->o.facing().rearRisk())).limit(2).map(Option::point).toList();
    }

    public static Vector clampToEpisode(Vector point,Vector anchor,float radius){
        var offset=point.subtract(anchor);
        double distance=Math.hypot(offset.x(),offset.z());
        if(distance<=radius)return point;
        float scale=(float)(radius/distance);
        return new Vector(anchor.x()+offset.x()*scale,point.y(),anchor.z()+offset.z()*scale);
    }
    /** Coverage bit 0..3 denotes the four imported shield faces. No active-guard input is invented. */
    public static Vector shieldFacing(Vector position,Vector current,Facing normal,List<Threat> threats,
            Vector shieldThreat,Shield shield,boolean hitKnown,int incomingHitType){
        if(!shield.intact()||(shield.hitType()!=0&&(!hitKnown||shield.hitType()!=incomingHitType)))return normal.direction();
        var toward=shieldThreat.subtract(position).horizontal();if(toward.length()<.5)return normal.direction();
        var best=normal.direction();double bestRisk=1e30;
        for(int kind=1;kind<=4;kind++){
            if((shield.coverageMask()&(1<<(kind-1)))==0)continue;
            double offset=kind==2?Math.PI:kind==3?-Math.PI/2:kind==4?Math.PI/2:0;
            var candidate=heading(bearing(toward)+offset);double worst=0;
            for(var threat:threats){
                var incoming=threat.point().subtract(position).horizontal();if(incoming.length()<.5)continue;
                double risk=(1-candidate.dot(incoming))*threat.weight();
                if(incoming.dot(toward)>.95)risk*=.1;
                worst=Math.max(worst,risk);
            }
            double cost=worst+Math.abs(wrap(bearing(candidate)-bearing(current)))*.001;
            if(cost<bestRisk){bestRisk=cost;best=candidate;}
        }
        return best;
    }
}
