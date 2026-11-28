package dev.capsulearena.format;

import dev.combatcontent.protocol.*;
import java.util.*;

/** Private source binding. Geometry/material/OBS remain original inputs; only rig fields are replaced. */
public final class SourceModelRigProjection {
    private SourceModelRigProjection() { }
    private static String node(int index){return "node_"+index;}
    public static ModelRigDocument document(ZoaModFile source,ContentId id,ContentId model){
        var nodes=new ArrayList<ModelRigDocument.Node>();
        for(var n:source.getBones()){
            if(n.getIndex()!=nodes.size()||n.getLocalTM()==null)throw new IllegalArgumentException("explicit ordered source local reference required");
            nodes.add(new ModelRigDocument.Node(node(n.getIndex()),n.getParentId()<0?null:node(n.getParentId()),
                    ModelRigDocument.words(n.getLocalTM()),ModelRigDocument.words(n.getWorldTM()),ModelRigDocument.words(n.getOffsetTM()),
                    ModelRigDocument.words(n.getLocalScale()),ModelRigDocument.words(n.getLocalQuat()),ModelRigDocument.words(n.getLocalPos())));
        }return new ModelRigDocument(id,model,nodes);
    }
    public static ZoaModFile materialize(ZoaModFile source,ModelRigDocument document){
        if(source.getObjectCount()!=document.nodes().size())throw new IllegalArgumentException("source model rig node count differs");
        var bones=new ArrayList<ZoaBone>();
        for(int i=0;i<source.getObjectCount();i++){
            var old=source.getBones().get(i);var n=document.nodes().get(i);
            if(!n.id().equals(node(i))||!Objects.equals(n.parent(),old.getParentId()<0?null:node(old.getParentId())))throw new IllegalArgumentException("source model rig order/parent differs");
            same(old.getLocalTM(),n.localReference());same(old.getWorldTM(),n.modelReference());same(old.getOffsetTM(),n.inverseBindReference());same(old.getLocalScale(),n.scaleReference());same(old.getLocalQuat(),n.rotationReference());same(old.getLocalPos(),n.translationReference());
            bones.add(new ZoaBone(old.getIndex(),old.getName(),old.getParentId(),old.getObjClass(),old.isSkinned(),
                    ModelRigDocument.floats(n.translationReference()),ModelRigDocument.floats(n.rotationReference()),ModelRigDocument.floats(n.scaleReference()),
                    ModelRigDocument.floats(n.localReference()),ModelRigDocument.floats(n.modelReference()),ModelRigDocument.floats(n.inverseBindReference()),old.getMesh(),old.getSourceProperties(),old.getSourceTextureFactor(),old.getSourceNodeType(),old.getSourceBounds()));
        }
        return new ZoaModFile(source.getFilename(),source.getMaterials(),List.copyOf(bones),source.getBoneCount(),source.getMeshCount(),source.getKudizOffset());
    }
    private static void same(float[] original,List<String> input){if(original==null||!ModelRigDocument.words(original).equals(input))throw new IllegalArgumentException("external model rig reference words differ");}
}
