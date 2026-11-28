package dev.capsulearena.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import dev.capsulearena.animation.obs.ObsAnimationData;

/** Capture-only seam. Exact current draws can supply evidence for a pending
 * MODEL window; mismatches are never reconstructed from newer scalars. This
 * does not authorize OBS playback, drain a cursor, or fence the legacy path. */
public final class SourceReactionRenderCapture {
    private SourceReactionRenderCapture(){}
    public enum Match { EXACT_SAMPLE, OTHER_FORM, OTHER_PROFILE, OTHER_PRESENTATION,
        OTHER_CONTACT, OTHER_UPDATE, OTHER_FRAME, OTHER_PREVIOUS_FRAME, OTHER_RATE, OTHER_TERMINAL }
    public record Sample(String unit,SourceReactionModelJournal.ProfileId profile,int presentationSequence,
            OrdinaryContactKey contact,double sourceUpdates,int previousFrameBits,int frameBits,int terminalBits,int rateBits){}
    public static Match match(SourceReactionJournalCursor.Head head,Sample sample){
        Objects.requireNonNull(head);Objects.requireNonNull(sample);var w=head.window();
        if(!w.unitAtAdmission().equals(sample.unit()))return Match.OTHER_FORM;
        if(!w.profile().equals(sample.profile()))return Match.OTHER_PROFILE;
        if(w.presentationSequence()!=sample.presentationSequence())return Match.OTHER_PRESENTATION;
        if(!Objects.equals(w.contact(),sample.contact()))return Match.OTHER_CONTACT;
        // Repeated HELD frames are not interchangeable updates. In particular,
        // do not round a fractional/newer draw back onto the pending prefix.
        if(sample.sourceUpdates()!=w.modelUpdate())return Match.OTHER_UPDATE;
        if(w.frameBits()!=sample.frameBits())return Match.OTHER_FRAME;
        if(w.previousFrameBits()!=sample.previousFrameBits())return Match.OTHER_PREVIOUS_FRAME;
        if(w.rateBits()!=sample.rateBits())return Match.OTHER_RATE;
        if(w.terminalBits()!=sample.terminalBits())return Match.OTHER_TERMINAL;
        return Match.EXACT_SAMPLE;
    }
    public record Node(String name,int parent){}
    /** Raw-bit copies, including the actual preceding per-model node history.
     * Empty history means absent at load, not fabricated identity matrices. */
    public record Pose(List<Node> nodes,List<List<Integer>> world,List<List<Integer>> sqt,
            List<List<Integer>> previousWorld,List<List<Integer>> previousSqt,List<Integer> root,
            long historyRevisions,boolean transition,int transitionWeightBits,boolean partition){
        public Pose {
            nodes=List.copyOf(nodes);world=deep(world);sqt=deep(sqt);
            previousWorld=deep(previousWorld);previousSqt=deep(previousSqt);root=List.copyOf(root);
            if(world.size()!=nodes.size()||sqt.size()!=nodes.size()||root.size()!=16||historyRevisions<0
                    ||previousWorld.isEmpty()!=previousSqt.isEmpty()
                    ||!previousWorld.isEmpty()&&previousWorld.size()!=nodes.size()
                    ||!previousSqt.isEmpty()&&previousSqt.size()!=nodes.size())throw new IllegalArgumentException("incomplete actual node snapshot");
            width(world,16);width(sqt,10);width(previousWorld,16);width(previousSqt,10);
        }
        private static List<List<Integer>> deep(List<List<Integer>> value){return value.stream().map(List::copyOf).toList();}
        private static void width(List<List<Integer>> value,int n){for(var row:value)if(row.size()!=n)throw new IllegalArgumentException("node layout differs");}
    }
    public static List<Integer> bits(float[] values){
        var result=new ArrayList<Integer>(values.length);for(float value:values)result.add(Float.floatToRawIntBits(value));return List.copyOf(result);
    }
    public static List<List<Integer>> bits(float[][] values){
        if(values==null)return List.of();var result=new ArrayList<List<Integer>>(values.length);
        for(var value:values)result.add(bits(value));return List.copyOf(result);
    }
    /** All eight authored float words are copied: AnimEventDef.extraFloats is
     * publicly mutable, so keeping FrameEvent/event references is not a freeze. */
    public record Row(int frame,int frameOrdinal,int actionOrdinal,int type,int resourceIndex,
            List<Integer> parameterBits,List<Integer> extraBits,int reserved,String bone){
        public Row {
            parameterBits=List.copyOf(parameterBits);extraBits=List.copyOf(extraBits);
            if(parameterBits.size()!=4||extraBits.size()!=4)throw new IllegalArgumentException("all eight raw float words required");
        }
    }
    public static List<Row> rows(SourceReactionModelJournal.Window window,ObsAnimationData action){
        var selected=action.queryFrameEvents(Float.intBitsToFloat(window.previousFrameBits()),
                Float.intBitsToFloat(window.frameBits()),Float.intBitsToFloat(window.terminalBits()));
        var result=freezeSelectedRows(action,selected);
        var controls=result.stream().filter(r->r.resourceIndex()==-1&&(r.type()==12||r.type()==15||r.type()==16
                ||r.type()==17||r.type()==18||r.type()==27)).map(r->new SourceReactionModelJournal.ControlBits(
                        r.frame(),r.actionOrdinal(),r.type(),r.parameterBits().getFirst())).toList();
        if(!controls.equals(window.crossedControls()))throw new IllegalArgumentException("actual OBS controls differ from MODEL producer");
        return result;
    }
    /** Freeze rows ALREADY selected by the actual dispatcher. Never issue a
     * second query and call that proof of the first dispatcher's selection. */
    public static List<Row> freezeSelectedRows(ObsAnimationData action,List<ObsAnimationData.FrameEvent> selected){
        var ordinals=new java.util.HashMap<Integer,Integer>();int ordinal=0;
        for(var group:action.getEvents().entrySet()){ordinals.put(group.getKey(),ordinal);ordinal+=group.getValue().size();}
        var result=new ArrayList<Row>();int lastOrdinal=-1;
        for(var row:selected){
            var group=action.getEvents().get(row.sourceFrame());
            if(group==null||row.ordinal()<0||row.ordinal()>=group.size()||group.get(row.ordinal())!=row.event())
                throw new IllegalArgumentException("selected row does not belong to actual action owner");
            int actionOrdinal=ordinals.get(row.sourceFrame())+row.ordinal();
            if(actionOrdinal<=lastOrdinal)throw new IllegalArgumentException("selected row order/multiplicity differs");
            lastOrdinal=actionOrdinal;var e=row.event();result.add(new Row(row.sourceFrame(),row.ordinal(),
                actionOrdinal,e.rawEventType,e.resourceIndex,
                bits(new float[]{e.paramX,e.paramY,e.paramZ,e.paramW}),bits(e.extraFloats),e.reserved,e.boneName));}
        return List.copyOf(result);
    }
}
