package dev.combatcontent.protocol;

import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Explicit local import only: no discovery outside the selected root, downloads or scripts. */
public record FolderPack(PackManifest manifest, Map<ContentId,ModelDocument> models,
                         Map<ContentId,AnimationDocument> animations,Map<ContentId,PresentationDocument> presentations,
                         Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,Map<ContentId,ActionDocument> actions,
                         Map<ContentId,WeaponDocument> weapons,Map<ContentId,ActorDocument> actors,Map<ContentId,AssemblyDocument> assemblies,Map<ContentId,FormSetDocument> formSets,Map<ContentId,ReactionDocument> reactions,Map<ContentId,ModelEffectDocument> effects,Map<ContentId,AudioDocument> audio,Map<ContentId,FeedbackCueDocument> cues,Map<ContentId,AnimationRigDocument> rigs,Map<ContentId,ModelRigDocument> modelRigs,Map<ContentId,HudDocument> huds,Map<ContentId,TrailDocument> trails,Map<ContentId,MaterialProgramDocument> materialPrograms,Map<ContentId,SkinDocument> skins,Map<ContentId,MorphDocument> morphs,
                         Map<ContentId,UnitDocument> units,Map<ContentId,TableFragmentDocument> tableFragments,Map<ContentId,HostDataDocument> hostData,
                         Map<ContentId,MeshDataDocument> meshData,Map<ContentId,PresentationProgramDocument> presentationPrograms) {
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,Map<ContentId,ActionDocument> actions,Map<ContentId,WeaponDocument> weapons,Map<ContentId,ActorDocument> actors,Map<ContentId,AssemblyDocument> assemblies,Map<ContentId,FormSetDocument> formSets,Map<ContentId,ReactionDocument> reactions,Map<ContentId,ModelEffectDocument> effects,Map<ContentId,AudioDocument> audio,Map<ContentId,FeedbackCueDocument> cues,Map<ContentId,AnimationRigDocument> rigs,Map<ContentId,ModelRigDocument> modelRigs,Map<ContentId,HudDocument> huds,Map<ContentId,TrailDocument> trails,Map<ContentId,MaterialProgramDocument> materialPrograms,Map<ContentId,SkinDocument> skins,Map<ContentId,MorphDocument> morphs,Map<ContentId,UnitDocument> units,Map<ContentId,TableFragmentDocument> tableFragments,Map<ContentId,HostDataDocument> hostData){this(manifest,models,animations,presentations,poses,textures,actions,weapons,actors,assemblies,formSets,reactions,effects,audio,cues,rigs,modelRigs,huds,trails,materialPrograms,skins,morphs,units,tableFragments,hostData,Map.of(),Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,Map<ContentId,ActionDocument> actions,Map<ContentId,WeaponDocument> weapons,Map<ContentId,ActorDocument> actors,Map<ContentId,AssemblyDocument> assemblies,Map<ContentId,FormSetDocument> formSets,Map<ContentId,ReactionDocument> reactions,Map<ContentId,ModelEffectDocument> effects,Map<ContentId,AudioDocument> audio,Map<ContentId,FeedbackCueDocument> cues,Map<ContentId,AnimationRigDocument> rigs,Map<ContentId,ModelRigDocument> modelRigs,Map<ContentId,HudDocument> huds,Map<ContentId,TrailDocument> trails,Map<ContentId,MaterialProgramDocument> materialPrograms,Map<ContentId,SkinDocument> skins,Map<ContentId,MorphDocument> morphs,Map<ContentId,UnitDocument> units,Map<ContentId,TableFragmentDocument> tableFragments){this(manifest,models,animations,presentations,poses,textures,actions,weapons,actors,assemblies,formSets,reactions,effects,audio,cues,rigs,modelRigs,huds,trails,materialPrograms,skins,morphs,units,tableFragments,Map.of(),Map.of(),Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,Map<ContentId,ActionDocument> actions,Map<ContentId,WeaponDocument> weapons,Map<ContentId,ActorDocument> actors,Map<ContentId,AssemblyDocument> assemblies,Map<ContentId,FormSetDocument> formSets,Map<ContentId,ReactionDocument> reactions,Map<ContentId,ModelEffectDocument> effects,Map<ContentId,AudioDocument> audio,Map<ContentId,FeedbackCueDocument> cues,Map<ContentId,AnimationRigDocument> rigs,Map<ContentId,ModelRigDocument> modelRigs,Map<ContentId,HudDocument> huds,Map<ContentId,TrailDocument> trails,Map<ContentId,MaterialProgramDocument> materialPrograms,Map<ContentId,SkinDocument> skins,Map<ContentId,MorphDocument> morphs){this(manifest,models,animations,presentations,poses,textures,actions,weapons,actors,assemblies,formSets,reactions,effects,audio,cues,rigs,modelRigs,huds,trails,materialPrograms,skins,morphs,Map.of(),Map.of(),Map.of(),Map.of(),Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,Map<ContentId,ActionDocument> actions,Map<ContentId,WeaponDocument> weapons,Map<ContentId,ActorDocument> actors,Map<ContentId,AssemblyDocument> assemblies,Map<ContentId,FormSetDocument> formSets,Map<ContentId,ReactionDocument> reactions,Map<ContentId,ModelEffectDocument> effects,Map<ContentId,AudioDocument> audio,Map<ContentId,FeedbackCueDocument> cues,Map<ContentId,AnimationRigDocument> rigs,Map<ContentId,ModelRigDocument> modelRigs,Map<ContentId,HudDocument> huds){this(manifest,models,animations,presentations,poses,textures,actions,weapons,actors,assemblies,formSets,reactions,effects,audio,cues,rigs,modelRigs,huds,Map.of(),Map.of(),Map.of(),Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,Map<ContentId,ActionDocument> actions,Map<ContentId,WeaponDocument> weapons,Map<ContentId,ActorDocument> actors,Map<ContentId,AssemblyDocument> assemblies,Map<ContentId,FormSetDocument> formSets,Map<ContentId,ReactionDocument> reactions,Map<ContentId,ModelEffectDocument> effects,Map<ContentId,AudioDocument> audio,Map<ContentId,FeedbackCueDocument> cues,Map<ContentId,AnimationRigDocument> rigs,Map<ContentId,ModelRigDocument> modelRigs){this(manifest,models,animations,presentations,poses,textures,actions,weapons,actors,assemblies,formSets,reactions,effects,audio,cues,rigs,modelRigs,Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,Map<ContentId,ActionDocument> actions,Map<ContentId,WeaponDocument> weapons,Map<ContentId,ActorDocument> actors,Map<ContentId,AssemblyDocument> assemblies,Map<ContentId,FormSetDocument> formSets,Map<ContentId,ReactionDocument> reactions,Map<ContentId,ModelEffectDocument> effects,Map<ContentId,AudioDocument> audio,Map<ContentId,FeedbackCueDocument> cues,Map<ContentId,AnimationRigDocument> rigs){this(manifest,models,animations,presentations,poses,textures,actions,weapons,actors,assemblies,formSets,reactions,effects,audio,cues,rigs,Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,Map<ContentId,ActionDocument> actions,Map<ContentId,WeaponDocument> weapons,Map<ContentId,ActorDocument> actors,Map<ContentId,AssemblyDocument> assemblies,Map<ContentId,FormSetDocument> formSets,Map<ContentId,ReactionDocument> reactions,Map<ContentId,ModelEffectDocument> effects,Map<ContentId,AudioDocument> audio,Map<ContentId,FeedbackCueDocument> cues){this(manifest,models,animations,presentations,poses,textures,actions,weapons,actors,assemblies,formSets,reactions,effects,audio,cues,Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,Map<ContentId,ActionDocument> actions,Map<ContentId,WeaponDocument> weapons,Map<ContentId,ActorDocument> actors,Map<ContentId,AssemblyDocument> assemblies,Map<ContentId,FormSetDocument> formSets,Map<ContentId,ReactionDocument> reactions,Map<ContentId,ModelEffectDocument> effects){this(manifest,models,animations,presentations,poses,textures,actions,weapons,actors,assemblies,formSets,reactions,effects,Map.of(),Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,Map<ContentId,ActionDocument> actions,Map<ContentId,WeaponDocument> weapons,Map<ContentId,ActorDocument> actors,Map<ContentId,AssemblyDocument> assemblies,Map<ContentId,FormSetDocument> formSets,Map<ContentId,ReactionDocument> reactions){this(manifest,models,animations,presentations,poses,textures,actions,weapons,actors,assemblies,formSets,reactions,Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,Map<ContentId,ActionDocument> actions,Map<ContentId,WeaponDocument> weapons,Map<ContentId,ActorDocument> actors,Map<ContentId,AssemblyDocument> assemblies,Map<ContentId,FormSetDocument> formSets){this(manifest,models,animations,presentations,poses,textures,actions,weapons,actors,assemblies,formSets,Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,Map<ContentId,PresentationDocument> presentations,
                      Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,Map<ContentId,ActionDocument> actions,Map<ContentId,WeaponDocument> weapons,Map<ContentId,ActorDocument> actors,Map<ContentId,AssemblyDocument> assemblies){this(manifest,models,animations,presentations,poses,textures,actions,weapons,actors,assemblies,Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,
                      Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,
                      Map<ContentId,ActionDocument> actions,Map<ContentId,WeaponDocument> weapons,Map<ContentId,ActorDocument> actors){this(manifest,models,animations,presentations,poses,textures,actions,weapons,actors,Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,
                      Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,
                      Map<ContentId,ActionDocument> actions,Map<ContentId,WeaponDocument> weapons){this(manifest,models,animations,presentations,poses,textures,actions,weapons,Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,
                      Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,
                      Map<ContentId,ActionDocument> actions){this(manifest,models,animations,presentations,poses,textures,actions,Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,
                      Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures){this(manifest,models,animations,presentations,poses,textures,Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models){this(manifest,models,Map.of(),Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,
                      Map<ContentId,PresentationDocument> presentations){this(manifest,models,animations,presentations,Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,
                      Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses){this(manifest,models,animations,presentations,poses,Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,Map<ContentId,ActionDocument> actions,Map<ContentId,WeaponDocument> weapons,Map<ContentId,ActorDocument> actors,Map<ContentId,AssemblyDocument> assemblies,Map<ContentId,FormSetDocument> formSets,Map<ContentId,ReactionDocument> reactions,Map<ContentId,ModelEffectDocument> effects,Map<ContentId,AudioDocument> audio,Map<ContentId,FeedbackCueDocument> cues,Map<ContentId,AnimationRigDocument> rigs,Map<ContentId,ModelRigDocument> modelRigs,Map<ContentId,HudDocument> huds,Map<ContentId,TrailDocument> trails){this(manifest,models,animations,presentations,poses,textures,actions,weapons,actors,assemblies,formSets,reactions,effects,audio,cues,rigs,modelRigs,huds,trails,Map.of(),Map.of(),Map.of());}
    public FolderPack(PackManifest manifest,Map<ContentId,ModelDocument> models,Map<ContentId,AnimationDocument> animations,Map<ContentId,PresentationDocument> presentations,Map<ContentId,PoseDocument> poses,Map<ContentId,TextureDocument> textures,Map<ContentId,ActionDocument> actions,Map<ContentId,WeaponDocument> weapons,Map<ContentId,ActorDocument> actors,Map<ContentId,AssemblyDocument> assemblies,Map<ContentId,FormSetDocument> formSets,Map<ContentId,ReactionDocument> reactions,Map<ContentId,ModelEffectDocument> effects,Map<ContentId,AudioDocument> audio,Map<ContentId,FeedbackCueDocument> cues,Map<ContentId,AnimationRigDocument> rigs,Map<ContentId,ModelRigDocument> modelRigs,Map<ContentId,HudDocument> huds,Map<ContentId,TrailDocument> trails,Map<ContentId,MaterialProgramDocument> materialPrograms){this(manifest,models,animations,presentations,poses,textures,actions,weapons,actors,assemblies,formSets,reactions,effects,audio,cues,rigs,modelRigs,huds,trails,materialPrograms,Map.of(),Map.of());}
    public FolderPack {
        Objects.requireNonNull(manifest); models = Map.copyOf(models);animations=Map.copyOf(animations);presentations=Map.copyOf(presentations);
        poses=Map.copyOf(poses);textures=Map.copyOf(textures);actions=Map.copyOf(actions);weapons=Map.copyOf(weapons);actors=Map.copyOf(actors);assemblies=Map.copyOf(assemblies);formSets=Map.copyOf(formSets);reactions=Map.copyOf(reactions);effects=Map.copyOf(effects);audio=Map.copyOf(audio);cues=Map.copyOf(cues);rigs=Map.copyOf(rigs);modelRigs=Map.copyOf(modelRigs);huds=Map.copyOf(huds);trails=Map.copyOf(trails);materialPrograms=Map.copyOf(materialPrograms);skins=Map.copyOf(skins);morphs=Map.copyOf(morphs);units=Map.copyOf(units);tableFragments=Map.copyOf(tableFragments);hostData=Map.copyOf(hostData);meshData=Map.copyOf(meshData);presentationPrograms=Map.copyOf(presentationPrograms);if(!Collections.disjoint(models.keySet(),rigs.keySet()))throw ProtocolJson.bad("ambiguous model/rig identity");
        if (models.size()+animations.size()+presentations.size()+poses.size()+textures.size()+actions.size()+weapons.size()+actors.size()+assemblies.size()+formSets.size()+reactions.size()+effects.size()+audio.size()+cues.size()+rigs.size()+modelRigs.size()+huds.size()+trails.size()+materialPrograms.size()+skins.size()+morphs.size()+units.size()+tableFragments.size()+hostData.size()+meshData.size()+presentationPrograms.size() != manifest.entries().size()) throw ProtocolJson.bad("pack membership differs");
        for (var entry : manifest.entries()){
            ContentId id=switch(entry.kind()){
                case "model" -> models.containsKey(entry.id())?models.get(entry.id()).id():null;
                case "model_rig" -> modelRigs.containsKey(entry.id())?modelRigs.get(entry.id()).id():null;
                case "animation" -> animations.containsKey(entry.id())?animations.get(entry.id()).id():null;
                case "animation_rig" -> rigs.containsKey(entry.id())?rigs.get(entry.id()).id():null;
                case "presentation" -> presentations.containsKey(entry.id())?presentations.get(entry.id()).id():null;
                case "hud" -> huds.containsKey(entry.id())?huds.get(entry.id()).id():null;
                case "ribbon_trail" -> trails.containsKey(entry.id())?trails.get(entry.id()).id():null;
                case "material_program" -> materialPrograms.containsKey(entry.id())?materialPrograms.get(entry.id()).id():null;
                case "skin" -> skins.containsKey(entry.id())?skins.get(entry.id()).id():null;
                case "morph" -> morphs.containsKey(entry.id())?morphs.get(entry.id()).id():null;
                case "pose" -> poses.containsKey(entry.id())?poses.get(entry.id()).id():null;
                case "texture" -> textures.containsKey(entry.id())?textures.get(entry.id()).id():null;
                case "action" -> actions.containsKey(entry.id())?actions.get(entry.id()).id():null;
                case "weapon" -> weapons.containsKey(entry.id())?weapons.get(entry.id()).id():null;
                case "actor" -> actors.containsKey(entry.id())?actors.get(entry.id()).id():null;
                case "assembly" -> assemblies.containsKey(entry.id())?assemblies.get(entry.id()).id():null;
                case "form_set" -> formSets.containsKey(entry.id())?formSets.get(entry.id()).id():null;
                case "reaction" -> reactions.containsKey(entry.id())?reactions.get(entry.id()).id():null;
                case "model_effect" -> effects.containsKey(entry.id())?effects.get(entry.id()).id():null;
                case "audio" -> audio.containsKey(entry.id())?audio.get(entry.id()).id():null;
                case "feedback_cue" -> cues.containsKey(entry.id())?cues.get(entry.id()).id():null;
                case "unit" -> units.containsKey(entry.id())?units.get(entry.id()).id():null;
                case "table_fragment" -> tableFragments.containsKey(entry.id())?tableFragments.get(entry.id()).id():null;
                case "host_data","media_index" -> hostData.containsKey(entry.id())?hostData.get(entry.id()).id():null;
                case "mesh_data" -> meshData.containsKey(entry.id())?meshData.get(entry.id()).id():null;
                case "presentation_program" -> presentationPrograms.containsKey(entry.id())?presentationPrograms.get(entry.id()).id():null;
                default -> null;
            };
            if(!entry.id().equals(id))throw ProtocolJson.bad("pack member identity differs");
        }
        for(var actor:actors.values())for(var reference:actor.weapons().values())
            if(!weapons.containsKey(reference))throw ProtocolJson.bad("actor weapon absent: "+reference);
        for(var animation:animations.values()){
            var model=models.get(animation.model());if(model!=null)animation.bind(model);else{var rig=rigs.get(animation.model());if(rig==null)throw ProtocolJson.bad("animation model/rig absent");rig.bind(animation);}
        }
        for(var rig:rigs.values())rig.bind(animations.get(rig.animation()));
        for(var presentation:presentations.values()){
            var model=models.get(presentation.model());if(model==null)throw ProtocolJson.bad("presentation model absent");presentation.bind(model,animations,materialPrograms,textures,skins,morphs);
            if(presentation.hud()!=null){var hud=huds.get(presentation.hud());if(hud==null)throw ProtocolJson.bad("presentation HUD absent");if(hud.world()!=null&&!presentation.sockets().containsKey(hud.world().socket()))throw ProtocolJson.bad("presentation world HUD socket absent");}
        }
        for(var hud:huds.values())hud.bind(textures);
        for(var trail:trails.values())trail.bind(textures);
        for(var program:materialPrograms.values()){var model=models.get(program.model());if(model==null)throw ProtocolJson.bad("material program model absent");program.bind(model,textures);}
        for(var skin:skins.values()){var model=models.get(skin.model());if(model==null)throw ProtocolJson.bad("skin model absent");skin.bind(model);}
        for(var morph:morphs.values()){var model=models.get(morph.model());if(model==null)throw ProtocolJson.bad("morph model absent");morph.bind(model);}
        for(var pose:poses.values()){
            var model=models.get(pose.model());if(model==null)throw ProtocolJson.bad("pose model absent");pose.bind(model);
        }
        for(var model:models.values())for(var material:model.materials())
            if(material.texture()!=null&&!textures.containsKey(material.texture()))throw ProtocolJson.bad("model texture absent: "+material.texture());
        for(var effect:effects.values())effect.bind(presentations,animations,textures);
        for(var cue:cues.values())cue.bind(effects,audio);
        for(var rig:modelRigs.values()){var model=models.get(rig.model());if(model==null)throw ProtocolJson.bad("model rig geometry absent");rig.bind(model);}
        for(var assembly:assemblies.values())assembly.bind(actors,presentations,models,actions,reactions,effects,cues,modelRigs,trails);
        for(var form:formSets.values())form.bind(assemblies,presentations,actions);
        for(var reaction:reactions.values())reaction.bind(actions);
    }
    public static FolderPack load(Path selectedDirectory) throws IOException {
        return PackInput.directory(selectedDirectory).load();
    }
    @FunctionalInterface private interface MemberReader {byte[] read(PackManifest.Entry entry,int limit)throws IOException;}
    /** Explicit in-memory/classpath transport. Clone each selected member once before hash/parse. */
    public static FolderPack load(byte[] manifestBytes,Map<String,byte[]> selectedMembers)throws IOException {
        return PackInput.selected(manifestBytes,selectedMembers).load();
    }
    public static FolderPack load(PackInput input)throws IOException{return read(input.manifest(),(entry,limit)->input.read(entry));}
    private static FolderPack read(PackManifest manifest,MemberReader reader)throws IOException {
        var models = new LinkedHashMap<ContentId,ModelDocument>();
        var animations=new LinkedHashMap<ContentId,AnimationDocument>();var presentations=new LinkedHashMap<ContentId,PresentationDocument>();long total = 0;
        var poses=new LinkedHashMap<ContentId,PoseDocument>();
        var units=new LinkedHashMap<ContentId,UnitDocument>();var tableFragments=new LinkedHashMap<ContentId,TableFragmentDocument>();var hostData=new LinkedHashMap<ContentId,HostDataDocument>();var meshData=new LinkedHashMap<ContentId,MeshDataDocument>();var presentationPrograms=new LinkedHashMap<ContentId,PresentationProgramDocument>();
        var textures=new LinkedHashMap<ContentId,TextureDocument>();
        var actions=new LinkedHashMap<ContentId,ActionDocument>();
        var weapons=new LinkedHashMap<ContentId,WeaponDocument>();
        var actors=new LinkedHashMap<ContentId,ActorDocument>();
        var assemblies=new LinkedHashMap<ContentId,AssemblyDocument>();
        var formSets=new LinkedHashMap<ContentId,FormSetDocument>();
        var reactions=new LinkedHashMap<ContentId,ReactionDocument>();
        var effects=new LinkedHashMap<ContentId,ModelEffectDocument>();
        var audio=new LinkedHashMap<ContentId,AudioDocument>();var cues=new LinkedHashMap<ContentId,FeedbackCueDocument>();var rigs=new LinkedHashMap<ContentId,AnimationRigDocument>();var modelRigs=new LinkedHashMap<ContentId,ModelRigDocument>();var huds=new LinkedHashMap<ContentId,HudDocument>();var trails=new LinkedHashMap<ContentId,TrailDocument>();var materialPrograms=new LinkedHashMap<ContentId,MaterialProgramDocument>();var skins=new LinkedHashMap<ContentId,SkinDocument>();var morphs=new LinkedHashMap<ContentId,MorphDocument>();
        for (var entry : manifest.entries()) {
            byte[] bytes = reader.read(entry,entry.kind().equals("texture")?TextureDocument.MAX_BYTES:entry.kind().equals("audio")?AudioDocument.MAX_BYTES:entry.kind().equals("mesh_data")?MeshDataDocument.MAX_BYTES:ProtocolJson.MAX_DOCUMENT_BYTES);
            total += bytes.length;
            if (total > 64L * 1024 * 1024) throw new IOException("pack byte budget exceeded");
            if (!sha256(bytes).equals(entry.sha256())) throw new IOException("pack member digest differs: " + entry.path());
            ContentId id;
            switch(entry.kind()){
                case "model" -> {
                    var model=ModelCodec.decode(bytes);id=model.id();
                    models.put(id,model);
                }
                case "animation" -> {var clip=AnimationDocument.decode(bytes);id=clip.id();animations.put(id,clip);}
                case "animation_rig" -> {var rig=AnimationRigDocument.decode(bytes);id=rig.id();rigs.put(id,rig);}
                case "model_rig" -> {var rig=ModelRigDocument.decode(bytes);id=rig.id();modelRigs.put(id,rig);}
                case "presentation" -> {var binding=PresentationDocument.decode(bytes);id=binding.id();presentations.put(id,binding);}
                case "hud" -> {var hud=HudDocument.decode(bytes);id=hud.id();huds.put(id,hud);}
                case "ribbon_trail" -> {var trail=TrailDocument.decode(bytes);id=trail.id();trails.put(id,trail);}
                case "material_program" -> {var program=MaterialProgramDocument.decode(bytes);id=program.id();materialPrograms.put(id,program);}
                case "skin" -> {var skin=SkinDocument.decode(bytes);id=skin.id();skins.put(id,skin);}
                case "morph" -> {var morph=MorphDocument.decode(bytes);id=morph.id();morphs.put(id,morph);}
                case "pose" -> {var pose=PoseDocument.decode(bytes);id=pose.id();poses.put(id,pose);}
                case "texture" -> {var texture=TextureDocument.decode(bytes);id=texture.id();textures.put(id,texture);}
                case "action" -> {var action=ActionDocument.decode(bytes);id=action.id();actions.put(id,action);}
                case "weapon" -> {var weapon=WeaponDocument.decode(bytes);id=weapon.id();weapons.put(id,weapon);}
                case "actor" -> {var actor=ActorDocument.decode(bytes);id=actor.id();actors.put(id,actor);}
                case "assembly" -> {var assembly=AssemblyDocument.decode(bytes);id=assembly.id();assemblies.put(id,assembly);}
                case "form_set" -> {var form=FormSetDocument.decode(bytes);id=form.id();formSets.put(id,form);}
                case "reaction" -> {var reaction=ReactionDocument.decode(bytes);id=reaction.id();reactions.put(id,reaction);}
                case "model_effect" -> {var effect=ModelEffectDocument.decode(bytes);id=effect.id();effects.put(id,effect);}
                case "audio" -> {var asset=AudioDocument.decode(bytes);id=asset.id();audio.put(id,asset);}
                case "feedback_cue" -> {var cue=FeedbackCueDocument.decode(bytes);id=cue.id();cues.put(id,cue);}
                case "unit" -> {var unit=UnitDocument.decode(bytes);id=unit.id();units.put(id,unit);}
                case "table_fragment" -> {var fragment=TableFragmentDocument.decode(bytes);id=fragment.id();tableFragments.put(id,fragment);}
                case "host_data","media_index" -> {
                    var data=HostDataDocument.decode(bytes);
                    if (TacticalAiPolicy.PROFILE.equals(data.profile())) TacticalAiPolicy.decode(data);
                    if (ScriptAiProgram.PROFILE.equals(data.profile())) ScriptAiProgram.decode(data);
                    if (NavigationMeshDocument.PROFILE.equals(data.profile())) NavigationMeshDocument.decode(data);
                    if (MapStartPosesDocument.PROFILE.equals(data.profile())) MapStartPosesDocument.decode(data);
                    if (MapStartPlacementDocument.PROFILE.equals(data.profile())) MapStartPlacementDocument.decode(data);
                    if (MapTransportDocument.PROFILE.equals(data.profile())) MapTransportDocument.decode(data);
                    if (MapTransportDocument.PLACEMENT.equals(data.profile())) MapTransportDocument.decodePlacement(data);
                    if (MapSupportsDocument.PROFILE.equals(data.profile())) MapSupportsDocument.decode(data);
                    id=data.id();hostData.put(id,data);
                }
                case "mesh_data" -> {var mesh=MeshDataDocument.decode(bytes);id=mesh.id();meshData.put(id,mesh);}
                case "presentation_program" -> {var program=PresentationProgramDocument.decode(bytes);id=program.id();presentationPrograms.put(id,program);}
                default -> throw new IOException("unsupported pack member");
            }
            if(!entry.id().equals(id))throw new IOException("manifest/member identity differs: "+entry.path());
        }
        for(var model:models.values())for(var material:model.materials())
            if(material.texture()!=null&&!textures.containsKey(material.texture()))throw new IOException("model texture absent: "+material.texture());
        return new FolderPack(manifest,models,animations,presentations,poses,textures,actions,weapons,actors,assemblies,formSets,reactions,effects,audio,cues,rigs,modelRigs,huds,trails,materialPrograms,skins,morphs,units,tableFragments,hostData,meshData,presentationPrograms);
    }
    public static String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
}
