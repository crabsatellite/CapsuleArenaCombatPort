package dev.combatcontent.protocol;

import java.util.*;

/** Explicit local-affine or held-interval raw32 SQT track. Coordinates belong to its bound model. */
public record IntervalPoseTrack(String node, String mode, List<Float> matrix,
                                List<Span> scale, List<Span> rotation, List<Span> translation) {
    public record Span(int start, int end, List<Float> values) {
        public Span {
            values = List.copyOf(values);
            if (start < 0 || end < start || end > 10_000_000 || values.isEmpty()
                    || values.stream().anyMatch(v -> v == null || !Float.isFinite(v)))
                throw ProtocolJson.bad("finite bounded interval values required");
        }
        float[] array() { float[] result = new float[values.size()]; for (int i=0;i<result.length;i++) result[i]=values.get(i); return result; }
    }
    private static final IntervalSampling.Access<Span> ACCESS = new IntervalSampling.Access<>(Span::start, Span::end, Span::array);
    public IntervalPoseTrack {
        ModelDocument.name(node); matrix = List.copyOf(matrix); scale=List.copyOf(scale);rotation=List.copyOf(rotation);translation=List.copyOf(translation);
        if (mode.equals("affine") || mode.equals("affine_degenerate")) {
            matrix = mode.equals("affine") ? ModelDocument.matrix(matrix) : ModelDocument.affine(matrix);
            if (!scale.isEmpty() || !rotation.isEmpty() || !translation.isEmpty()) throw ProtocolJson.bad("affine track cannot also own curves");
        } else if (mode.equals("raw32_sqt") || mode.equals("raw32_sqt_degenerate")) {
            if (!matrix.isEmpty() || rotation.isEmpty()) throw ProtocolJson.bad("explicit raw SQT rotation required; no implicit affine conversion");
            validate(scale,3);validate(rotation,4);validate(translation,3);
            for(var span:rotation){double norm=0;for(float v:span.values())norm+=(double)v*v;if(Math.abs(norm-1)>.001)throw ProtocolJson.bad("bounded near-unit raw quaternion required; coefficients remain unchanged");}
            if(mode.equals("raw32_sqt") && needsDegenerateScale(scale))throw ProtocolJson.bad("raw scale crosses zero");
        } else throw ProtocolJson.bad("unsupported interval pose mode");
    }
    public boolean rawSqt(){return mode.equals("raw32_sqt") || mode.equals("raw32_sqt_degenerate");}
    public boolean permitsDegenerate(){return mode.equals("affine_degenerate") || mode.equals("raw32_sqt_degenerate");}
    private static boolean needsDegenerateScale(List<Span> scale){
        Span previous=null;for(var span:scale){for(int axis=0;axis<3;axis++)if(span.values().get(axis)==0
                ||previous!=null&&Math.signum(span.values().get(axis))!=Math.signum(previous.values().get(axis)))return true;previous=span;}return false;
    }
    /** Exporters choose an explicit profile; older serialized profiles never change meaning. */
    public static IntervalPoseTrack affine(String node,List<Float> matrix){
        var validated=ModelDocument.affine(matrix);
        return new IntervalPoseTrack(node,ModelDocument.determinant(validated)==0?"affine_degenerate":"affine",validated,List.of(),List.of(),List.of());
    }
    public static IntervalPoseTrack rawSqt(String node,List<Span> scale,List<Span> rotation,List<Span> translation){
        return new IntervalPoseTrack(node,needsDegenerateScale(scale)?"raw32_sqt_degenerate":"raw32_sqt",List.of(),scale,rotation,translation);
    }
    private static void validate(List<Span> values,int width) {
        if (values.size()>2000) throw ProtocolJson.bad("interval count budget");
        int previous=-1;for(var span:values){if(span.values().size()!=width||span.end()<previous)throw ProtocolJson.bad("interval width or end order");previous=span.end();}
    }
    public int keyCount(){return scale.size()+rotation.size()+translation.size();}
    public List<Float> sample(double time) {
        if (!Double.isFinite(time)||time<0)throw ProtocolJson.bad("finite interval sample time required");
        if(!rawSqt())return matrix;
        var sqt=sampleSqt(time);float[] s=new float[3],q=new float[4],p=new float[3];for(int i=0;i<3;i++){s[i]=sqt.get(i);p[i]=sqt.get(i+7);}for(int i=0;i<4;i++)q[i]=sqt.get(i+3);
        float[] out=new float[16];Float32PoseMath.composeRaw(s,q,p,out);var result=new ArrayList<Float>(16);for(float v:out)result.add(v);
        return permitsDegenerate()?ModelDocument.affine(result):ModelDocument.matrix(result);
    }
    /** Exact sampled coefficients; affine-only tracks do not invent a decomposition. */
    public List<Float> sampleSqt(double time) {
        if(!rawSqt()||!Double.isFinite(time)||time<0)throw ProtocolJson.bad("raw SQT track and finite time required");
        float at=(float)time;
        var s=IntervalSampling.sample(scale,ACCESS,at,3,new float[]{1,1,1},IntervalSampling.Interpolation.LINEAR32);
        var q=IntervalSampling.sample(rotation,ACCESS,at,4,new float[]{0,0,0,1},IntervalSampling.Interpolation.SPHERICAL_RAW32);
        var p=IntervalSampling.sample(translation,ACCESS,at,3,new float[]{0,0,0},IntervalSampling.Interpolation.LINEAR32);
        var result=new ArrayList<Float>(10);for(float v:s)result.add(v);for(float v:q)result.add(v);for(float v:p)result.add(v);return List.copyOf(result);
    }
}
