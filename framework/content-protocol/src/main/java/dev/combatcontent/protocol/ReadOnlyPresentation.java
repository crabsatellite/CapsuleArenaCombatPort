package dev.combatcontent.protocol;

import java.util.*;

/** Projects an existing owner's cursor onto authored content. No clock, event dispatch or mutation. */
public final class ReadOnlyPresentation {
    private ReadOnlyPresentation(){}
    /** Owner-domain inclusive position/extent. Extent0 is a static single-frame owner. */
    public record Cursor(ContentId semantic,long epoch,double position,double extent){
        public Cursor{
            Objects.requireNonNull(semantic);
            if(epoch<0||!Double.isFinite(position)||!Double.isFinite(extent)||extent<0||position<0||position>extent)
                throw new IllegalArgumentException("bounded existing-owner cursor required");
        }
        public double phase(){return extent==0?0:position/extent;}
    }
    public record Frame(ContentId presentation,ContentId model,Cursor owner,String action,ContentId animation,
                        double tick,PoseSampler.Pose pose,Set<String> hiddenMeshes,Map<String,List<Float>> sockets){
        public Frame{
            Objects.requireNonNull(pose);hiddenMeshes=Set.copyOf(hiddenMeshes);
            var copy=new LinkedHashMap<String,List<Float>>();sockets.forEach((k,v)->copy.put(k,List.copyOf(v)));sockets=Collections.unmodifiableMap(copy);
        }
    }
    public static final class Driver {
        private final PresentationDocument binding;
        private final ModelDocument model;
        private final Map<ContentId,AnimationDocument> clips;
        private final Map<ContentId,String> mapping;
        public Driver(FolderPack pack,ContentId presentation,Map<ContentId,String> mapping){
            binding=pack.presentations().get(presentation);if(binding==null)throw new IllegalArgumentException("presentation absent: "+presentation);
            model=pack.models().get(binding.model());if(model==null)throw new IllegalArgumentException("presentation model absent");
            binding.bind(model,pack.animations(),pack.materialPrograms(),pack.textures(),pack.skins(),pack.morphs());clips=pack.animations();this.mapping=Map.copyOf(mapping);
            if(mapping.isEmpty()||mapping.size()>4096)throw new IllegalArgumentException("explicit semantic action mapping required");
            mapping.forEach((key,value)->{Objects.requireNonNull(key);binding.action(value);});
        }
        public ModelDocument model(){return model;}
        public boolean supports(ContentId semantic){return mapping.containsKey(semantic);}
        public Frame sample(Cursor cursor){
            Objects.requireNonNull(cursor);String action=mapping.get(cursor.semantic());
            if(action==null)throw new IllegalArgumentException("unmapped semantic action: "+cursor.semantic());
            var selected=binding.action(action);var clip=clips.get(selected.animation());
            // Owner decides looping, pausing, restart and terminal state. Never advance/wrap/replay here.
            double product=cursor.position()*clip.sampleDuration();
            double tick=cursor.extent()==0?0:Double.isFinite(product)?product/cursor.extent():cursor.phase()*clip.sampleDuration();
            tick=Math.min(tick,clip.sampleDuration());var pose=PoseSampler.sample(model,clip,tick);
            var sockets=new LinkedHashMap<String,List<Float>>();binding.sockets().forEach((role,id)->sockets.put(role,pose.sockets().get(id)));
            return new Frame(binding.id(),model.id(),cursor,action,clip.id(),tick,pose,Set.copyOf(selected.hiddenMeshes()),sockets);
        }
    }
}
