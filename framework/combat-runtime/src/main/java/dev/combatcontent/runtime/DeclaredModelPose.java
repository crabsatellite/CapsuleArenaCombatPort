package dev.combatcontent.runtime;

import dev.combatcontent.kernel.ModelPoseHistory;
import dev.combatcontent.kernel.OrderedModelTransforms;
import dev.combatcontent.protocol.*;
import java.util.*;
import java.nio.ByteBuffer;

/** Finite affine backend for an explicitly ordered rig. Caller commits model updates; reads own no clock. */
public final class DeclaredModelPose {
    private final ModelRigDocument rig;
    private final List<String> names;
    private final int[] parents;
    private final ModelPoseHistory state = new ModelPoseHistory();
    private Snapshot cachedSnapshot;
    public record Snapshot(String rig,long revision,String words) {
        public Snapshot{new ContentId(rig);if(revision<1||words==null||words.length()>600000)throw new IllegalArgumentException("bounded model checkpoint required");}
    }

    public DeclaredModelPose(ModelRigDocument rig) {
        this.rig = Objects.requireNonNull(rig);
        names = rig.nodes().stream().map(ModelRigDocument.Node::id).toList();
        var indices = new HashMap<String,Integer>();
        for (int i = 0; i < names.size(); i++) indices.put(names.get(i), i);
        parents = new int[names.size()];
        float[][] world = new float[names.size()][], sqt = new float[names.size()][];
        for (int i = 0; i < names.size(); i++) {
            var node = rig.nodes().get(i);
            parents[i] = node.parent() == null ? -1 : indices.get(node.parent());
            world[i] = ModelRigDocument.floats(node.modelReference());
            affine(world[i]);
            float[] scale = ModelRigDocument.floats(node.scaleReference());
            float[] rotation = ModelRigDocument.floats(node.rotationReference());
            float[] translation = ModelRigDocument.floats(node.translationReference());
            sqt[i] = new float[10];
            System.arraycopy(scale, 0, sqt[i], 0, 3);
            System.arraycopy(rotation, 0, sqt[i], 3, 4);
            System.arraycopy(translation, 0, sqt[i], 7, 3);
            finite(sqt[i]);
        }
        state.seed(world, sqt);
    }

    public long revision() { return state.revisions(); }
    public float[][] copyWorld() { return state.copyWorld(); }
    public float[][] copySqt() { return state.copySqt(); }

    /** Complete candidate validation precedes publication; stale/repeated commits cannot advance history. */
    public long advance(long expectedRevision, Object playback, Map<String,float[]> locals, Map<String,float[]> localSqt) {
        if (expectedRevision != state.revisions()) throw new IllegalStateException("stale model update revision");
        if(expectedRevision==Long.MAX_VALUE)throw new IllegalStateException("model revision exhausted");
        Objects.requireNonNull(playback);
        var domain = Set.copyOf(names);
        if (!locals.keySet().equals(domain) || !localSqt.keySet().equals(domain))
            throw new IllegalArgumentException("complete model-local candidate required");
        float[][] matrices = new float[names.size()][], sqt = new float[names.size()][];
        for (int i = 0; i < names.size(); i++) {
            matrices[i] = Objects.requireNonNull(locals.get(names.get(i))).clone();
            sqt[i] = Objects.requireNonNull(localSqt.get(names.get(i))).clone();
            affine(matrices[i]);
            if (sqt[i].length != 10) throw new IllegalArgumentException("complete local S/Q/T required");
            finite(sqt[i]);
        }
        var world = OrderedModelTransforms.evaluate(parents, matrices, state.copyWorld());
        for (float[] matrix : world) affine(matrix);
        state.capture(world, sqt, playback);
        cachedSnapshot=null;
        return state.revisions();
    }
    public Snapshot snapshot() {
        if(cachedSnapshot==null){var data=ByteBuffer.allocate(12+104*names.size());data.putInt(0x43435048).putInt(1).putInt(names.size());var world=state.copyWorld();var sqt=state.copySqt();
            for(int i=0;i<names.size();i++){for(float v:world[i])data.putInt(Float.floatToRawIntBits(v));for(float v:sqt[i])data.putInt(Float.floatToRawIntBits(v));}
            cachedSnapshot=new Snapshot(rig.id().value(),state.revisions(),Base64.getEncoder().encodeToString(data.array()));}
        return cachedSnapshot;
    }
    public void restore(Snapshot saved) {
        Objects.requireNonNull(saved);if(!rig.id().value().equals(saved.rig()))throw new IllegalArgumentException("model checkpoint rig differs");
        byte[] bytes=Base64.getDecoder().decode(saved.words());if(bytes.length!=12+104*names.size())throw new IllegalArgumentException("model checkpoint extent differs");var data=ByteBuffer.wrap(bytes);
        if(data.getInt()!=0x43435048||data.getInt()!=1||data.getInt()!=names.size())throw new IllegalArgumentException("model checkpoint format/domain differs");
        float[][] world=new float[names.size()][16],sqt=new float[names.size()][10];for(int i=0;i<names.size();i++){for(int j=0;j<16;j++)world[i][j]=Float.intBitsToFloat(data.getInt());for(int j=0;j<10;j++)sqt[i][j]=Float.intBitsToFloat(data.getInt());affine(world[i]);finite(sqt[i]);}
        if(saved.revision()==1&&!saved.words().equals(new DeclaredModelPose(rig).snapshot().words()))throw new IllegalArgumentException("load checkpoint differs from rig references");
        state.restorePaired(saved.revision(),saved.revision()==1?ModelPoseHistory.Origin.LOAD_REFERENCE:ModelPoseHistory.Origin.EVALUATION,world,sqt);cachedSnapshot=saved;
    }
    public long advance(long expectedRevision,Object playback,PoseSampler.LocalPose sample) {
        var locals=new LinkedHashMap<String,float[]>();var sqt=new LinkedHashMap<String,float[]>();var current=state.copySqt();
        for(int i=0;i<names.size();i++){var name=names.get(i);var matrix=sample.nodes().get(name);if(matrix==null)throw new IllegalArgumentException("local model node absent");float[] m=new float[16];for(int j=0;j<16;j++)m[j]=matrix.get(j);locals.put(name,m);
            var values=sample.sqt().get(name);float[] s=new float[10];if(values!=null){for(int j=0;j<10;j++)s[j]=values.get(j);}else if(sample.affineOnly().contains(name)){s=current[i];}else {var n=rig.nodes().get(i);System.arraycopy(ModelRigDocument.floats(n.scaleReference()),0,s,0,3);System.arraycopy(ModelRigDocument.floats(n.rotationReference()),0,s,3,4);System.arraycopy(ModelRigDocument.floats(n.translationReference()),0,s,7,3);}sqt.put(name,s);}
        return advance(expectedRevision,playback,locals,sqt);
    }

    /** Same immutable world is supplied to meshes and sockets; no additional parent propagation. */
    public PoseSampler.Pose pose(ModelDocument model) {
        rig.bind(model);
        float[][] matrices = state.copyWorld();
        var world = new LinkedHashMap<String,List<Float>>();
        var indexed = new HashMap<String,float[]>();
        for (int i = 0; i < names.size(); i++) {
            indexed.put(names.get(i), matrices[i]);
            world.put(names.get(i), values(matrices[i]));
        }
        var sockets = new LinkedHashMap<String,List<Float>>();
        for (var socket : model.sockets()) {
            float[] local = new float[16], result = new float[16];
            for (int i = 0; i < 16; i++) local[i] = socket.localMatrix().get(i);
            OrderedModelTransforms.multiply(local, indexed.get(socket.node()), result);
            affine(result); sockets.put(socket.id(), values(result));
        }
        return new PoseSampler.Pose(world, sockets);
    }

    private static List<Float> values(float[] matrix) {
        var result = new ArrayList<Float>(matrix.length);
        for (float value : matrix) result.add(value);
        return List.copyOf(result);
    }
    private static void finite(float[] values) {
        for (float value : values) if (!Float.isFinite(value))
            throw new IllegalArgumentException("finite declared-pose operand required");
    }
    private static void affine(float[] matrix) {
        if (matrix.length != 16) throw new IllegalArgumentException("complete declared-pose matrix required");
        finite(matrix);
        if (matrix[3] != 0 || matrix[7] != 0 || matrix[11] != 0 || matrix[15] != 1)
            throw new IllegalArgumentException("affine declared-pose matrix required");
    }
}
