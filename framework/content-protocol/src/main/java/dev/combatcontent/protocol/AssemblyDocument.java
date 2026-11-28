package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Explicit actor/appearance/action/handler composition; loading never guesses or executes a handler. */
public record AssemblyDocument(ContentId id,ContentId actor,ContentId presentation,Locomotion locomotion,
                               String idle,String moving,String boost,String defaultWeapon,List<Weapon> weapons,CombatProfile combat,ModelEvaluation modelEvaluation) {
    public AssemblyDocument(ContentId id,ContentId actor,ContentId presentation,Locomotion locomotion,String idle,String moving,String boost,String defaultWeapon,List<Weapon> weapons,CombatProfile combat){this(id,actor,presentation,locomotion,idle,moving,boost,defaultWeapon,weapons,combat,null);}
    public AssemblyDocument(ContentId id,ContentId actor,ContentId presentation,Locomotion locomotion,String idle,String moving,String boost,String defaultWeapon,List<Weapon> weapons){this(id,actor,presentation,locomotion,idle,moving,boost,defaultWeapon,weapons,null);}
    public record ModelEvaluation(ContentId rig,int updatesPerStep,String phase,String projection) {
        public ModelEvaluation {Objects.requireNonNull(rig);if(updatesPerStep<1||updatesPerStep>16||!"post_motion_before_sampled_release".equals(phase)||!"current_control_prediction".equals(projection))throw bad("unsupported explicit model evaluation policy");}
    }
    public record Locomotion(int substeps,double retention,double coastingRetention,float backwardScale,
                             float gravity,float jumpImpulse,float width,float height,float boostEntryCost) {
        public Locomotion {
            if(substeps<1||substeps>16||!Double.isFinite(retention)||retention<0||retention>=1||!Double.isFinite(coastingRetention)||coastingRetention<0||coastingRetention>1)
                throw bad("invalid explicit locomotion response");
            for(float v:new float[]{backwardScale,gravity,jumpImpulse,width,height,boostEntryCost})if(!Float.isFinite(v)||v<0)throw bad("invalid locomotion parameter");
            if(backwardScale>1||width<=0||height<=0||width>64||height>64)throw bad("locomotion domain");
        }
    }
    public record Weapon(String role,ContentId action,String pose,List<String> nodes,String muzzle,
                         ContentId signal,ContentId handler,ContentId damageRule,ContentId projectileModel,float projectileSpeed,int lifetimeSteps,List<String> hiddenMeshes,Guidance guidance,Impact impact,WeaponFeedback feedback,List<TrailBinding> trails) {
        public Weapon(String role,ContentId action,String pose,List<String> nodes,String muzzle,ContentId signal,ContentId handler,ContentId damageRule,ContentId projectileModel,float projectileSpeed,int lifetimeSteps,List<String> hiddenMeshes,Guidance guidance,Impact impact,WeaponFeedback feedback){this(role,action,pose,nodes,muzzle,signal,handler,damageRule,projectileModel,projectileSpeed,lifetimeSteps,hiddenMeshes,guidance,impact,feedback,null);}
        public Weapon(String role,ContentId action,String pose,List<String> nodes,String muzzle,ContentId signal,ContentId handler,ContentId damageRule,ContentId projectileModel,float projectileSpeed,int lifetimeSteps,List<String> hiddenMeshes,Guidance guidance,Impact impact){this(role,action,pose,nodes,muzzle,signal,handler,damageRule,projectileModel,projectileSpeed,lifetimeSteps,hiddenMeshes,guidance,impact,null);}
        public Weapon(String role,ContentId action,String pose,List<String> nodes,String muzzle,ContentId signal,ContentId handler,ContentId damageRule,ContentId projectileModel,float projectileSpeed,int lifetimeSteps,List<String> hiddenMeshes){this(role,action,pose,nodes,muzzle,signal,handler,damageRule,projectileModel,projectileSpeed,lifetimeSteps,hiddenMeshes,null,null);}
        public Weapon(String role,ContentId action,String pose,List<String> nodes,String muzzle,ContentId signal,ContentId handler,ContentId damageRule,ContentId projectileModel,float projectileSpeed,int lifetimeSteps,List<String> hiddenMeshes,Guidance guidance){this(role,action,pose,nodes,muzzle,signal,handler,damageRule,projectileModel,projectileSpeed,lifetimeSteps,hiddenMeshes,guidance,null);}
        public Weapon {
            ModelDocument.name(role);ModelDocument.name(pose);ModelDocument.name(muzzle);Objects.requireNonNull(action);Objects.requireNonNull(signal);Objects.requireNonNull(handler);Objects.requireNonNull(damageRule);
            nodes=List.copyOf(nodes);hiddenMeshes=List.copyOf(hiddenMeshes);trails=trails==null||trails.isEmpty()?null:List.copyOf(trails);if(trails!=null&&(trails.size()>8||trails.stream().map(TrailBinding::id).distinct().count()!=trails.size()))throw bad("assembly ribbon resource budget/identity");
            if(nodes.isEmpty()||nodes.size()>4096||new HashSet<>(nodes).size()!=nodes.size()||hiddenMeshes.size()>4096||new HashSet<>(hiddenMeshes).size()!=hiddenMeshes.size())throw bad("assembly node/visibility domain");
            nodes.forEach(ModelDocument::name);hiddenMeshes.forEach(ModelDocument::name);
            if(!Float.isFinite(projectileSpeed)||projectileSpeed<0||lifetimeSteps<1||lifetimeSteps>12000)throw bad("assembly delivery domain");
        }
        /** Old API/JSON records omit absent optional metadata; consumers use this immutable list view. */
        public List<TrailBinding> trailBindings(){return trails==null?List.of():trails;}
    }
    public AssemblyDocument {
        Objects.requireNonNull(id);Objects.requireNonNull(actor);Objects.requireNonNull(presentation);Objects.requireNonNull(locomotion);
        ModelDocument.name(idle);ModelDocument.name(moving);ModelDocument.name(boost);weapons=List.copyOf(weapons);
        var roles=new HashSet<String>();for(var weapon:weapons)if(!roles.add(weapon.role()))throw bad("duplicate assembly weapon role");
        if(weapons.size()>64||defaultWeapon==null||(!weapons.isEmpty()&&!roles.contains(defaultWeapon))||(weapons.isEmpty()&&!defaultWeapon.isEmpty()))throw bad("explicit default weapon required");
    }
    public void bind(FolderPack pack) {
        bind(pack.actors(),pack.presentations(),pack.models(),pack.actions(),pack.reactions(),pack.effects(),pack.cues(),pack.modelRigs(),pack.trails());
    }
    void bind(Map<ContentId,ActorDocument> actors,Map<ContentId,PresentationDocument> presentations,Map<ContentId,ModelDocument> models,Map<ContentId,ActionDocument> actions) {
        bind(actors,presentations,models,actions,Map.of());
    }
    void bind(Map<ContentId,ActorDocument> actors,Map<ContentId,PresentationDocument> presentations,Map<ContentId,ModelDocument> models,Map<ContentId,ActionDocument> actions,Map<ContentId,ReactionDocument> reactions) {
        bind(actors,presentations,models,actions,reactions,Map.of());
    }
    void bind(Map<ContentId,ActorDocument> actors,Map<ContentId,PresentationDocument> presentations,Map<ContentId,ModelDocument> models,Map<ContentId,ActionDocument> actions,Map<ContentId,ReactionDocument> reactions,Map<ContentId,ModelEffectDocument> effects) {
        bind(actors,presentations,models,actions,reactions,effects,Map.of());
    }
    void bind(Map<ContentId,ActorDocument> actors,Map<ContentId,PresentationDocument> presentations,Map<ContentId,ModelDocument> models,Map<ContentId,ActionDocument> actions,Map<ContentId,ReactionDocument> reactions,Map<ContentId,ModelEffectDocument> effects,Map<ContentId,FeedbackCueDocument> cues) {
        bind(actors,presentations,models,actions,reactions,effects,cues,Map.of());
    }
    void bind(Map<ContentId,ActorDocument> actors,Map<ContentId,PresentationDocument> presentations,Map<ContentId,ModelDocument> models,Map<ContentId,ActionDocument> actions,Map<ContentId,ReactionDocument> reactions,Map<ContentId,ModelEffectDocument> effects,Map<ContentId,FeedbackCueDocument> cues,Map<ContentId,ModelRigDocument> modelRigs) {
        bind(actors,presentations,models,actions,reactions,effects,cues,modelRigs,Map.of());
    }
    void bind(Map<ContentId,ActorDocument> actors,Map<ContentId,PresentationDocument> presentations,Map<ContentId,ModelDocument> models,Map<ContentId,ActionDocument> actions,Map<ContentId,ReactionDocument> reactions,Map<ContentId,ModelEffectDocument> effects,Map<ContentId,FeedbackCueDocument> cues,Map<ContentId,ModelRigDocument> modelRigs,Map<ContentId,TrailDocument> trails) {
        var body=actors.get(actor);var appearance=presentations.get(presentation);
        if(body==null||appearance==null)throw bad("assembly actor/presentation absent");
        appearance.action(idle);appearance.action(moving);appearance.action(boost);
        var model=models.get(appearance.model());var nodes=new HashSet<String>();model.nodes().forEach(n->nodes.add(n.id()));var meshes=new HashSet<String>();model.meshes().forEach(m->meshes.add(m.id()));
        if(modelEvaluation!=null){var rig=modelRigs.get(modelEvaluation.rig());if(rig==null||!rig.model().equals(model.id()))throw bad("assembly model rig absent or different geometry");rig.bind(model);}
        var roles=new HashSet<String>();for(var weapon:weapons){
            roles.add(weapon.role());if(!body.weapons().containsKey(weapon.role())||!actions.containsKey(weapon.action()))throw bad("assembly weapon/action reference absent");
            if(weapon.projectileModel()!=null&&!models.containsKey(weapon.projectileModel()))throw bad("assembly projectile model absent");
            if(weapon.feedback()!=null){var declared=new ArrayList<>(weapon.feedback().release());declared.addAll(weapon.feedback().admittedImpact());for(var effect:declared)if(!effects.containsKey(effect)&&!cues.containsKey(effect))throw bad("weapon feedback cue/effect absent");}
            appearance.action(weapon.pose());if(!nodes.containsAll(weapon.nodes())||!meshes.containsAll(weapon.hiddenMeshes())||!appearance.sockets().containsKey(weapon.muzzle()))throw bad("assembly pose/visibility/socket unbound");
            for(var trail:weapon.trailBindings())if(!trails.containsKey(trail.trail())||!appearance.sockets().containsKey(trail.socket()))throw bad("assembly ribbon/socket absent");
        }
        if(!roles.equals(body.weapons().keySet()))throw bad("assembly named loadout differs from actor");
        if(combat!=null)combat.bind(appearance,model,reactions);
    }
    public static AssemblyDocument decode(byte[] bytes) {
        var r=parse(bytes);int version=integer(r.get("version"));if(version>=6)fields(r,"format","version","id","actor","presentation","locomotion","idle","moving","boost","defaultWeapon","weapons","combat","modelEvaluation");else if(version>=3)fields(r,"format","version","id","actor","presentation","locomotion","idle","moving","boost","defaultWeapon","weapons","combat");else fields(r,"format","version","id","actor","presentation","locomotion","idle","moving","boost","defaultWeapon","weapons");
        if(!string(r.get("format")).equals("combat-assembly")||(version<1||version>10))throw bad("unsupported assembly format/version");
        var m=object(r.get("locomotion"));fields(m,"substeps","retention","coastingRetention","backwardScale","gravity","jumpImpulse","width","height","boostEntryCost");
        var motion=new Locomotion(integer(m.get("substeps")),number64(m.get("retention")),number64(m.get("coastingRetention")),number(m.get("backwardScale")),number(m.get("gravity")),number(m.get("jumpImpulse")),number(m.get("width")),number(m.get("height")),number(m.get("boostEntryCost")));
        var weapons=new ArrayList<Weapon>();for(var entry:array(r.get("weapons"))){
            var w=object(entry);if(version==1)fields(w,"role","action","pose","nodes","muzzle","signal","handler","damageRule","projectileModel","projectileSpeed","lifetimeSteps","hiddenMeshes");else if(version==2)fields(w,"role","action","pose","nodes","muzzle","signal","handler","damageRule","projectileModel","projectileSpeed","lifetimeSteps","hiddenMeshes","guidance");else if(version<5)fields(w,"role","action","pose","nodes","muzzle","signal","handler","damageRule","projectileModel","projectileSpeed","lifetimeSteps","hiddenMeshes","guidance","impact");else if(version<7)fields(w,"role","action","pose","nodes","muzzle","signal","handler","damageRule","projectileModel","projectileSpeed","lifetimeSteps","hiddenMeshes","guidance","impact","feedback");else fields(w,"role","action","pose","nodes","muzzle","signal","handler","damageRule","projectileModel","projectileSpeed","lifetimeSteps","hiddenMeshes","guidance","impact","feedback","trails");
            var nodes=new ArrayList<String>();array(w.get("nodes")).forEach(n->nodes.add(string(n)));var hidden=new ArrayList<String>();array(w.get("hiddenMeshes")).forEach(n->hidden.add(string(n)));
            var bindings=new ArrayList<TrailBinding>();if(version>=7){var rows=array(w.get("trails"));if(rows.size()>8)throw bad("ribbon resource budget");for(var value:rows)bindings.add(TrailBinding.decode(object(value)));}
            weapons.add(new Weapon(string(w.get("role")),new ContentId(string(w.get("action"))),string(w.get("pose")),nodes,string(w.get("muzzle")),new ContentId(string(w.get("signal"))),new ContentId(string(w.get("handler"))),new ContentId(string(w.get("damageRule"))),w.get("projectileModel").isJsonNull()?null:new ContentId(string(w.get("projectileModel"))),number(w.get("projectileSpeed")),integer(w.get("lifetimeSteps")),hidden,version==1||w.get("guidance").isJsonNull()?null:Guidance.decode(object(w.get("guidance"))),version<3||w.get("impact").isJsonNull()?null:Impact.decode(object(w.get("impact"))),version<5||w.get("feedback").isJsonNull()?null:WeaponFeedback.decode(object(w.get("feedback"))),bindings));
        }
        ModelEvaluation evaluation=null;if(version>=6&&!r.get("modelEvaluation").isJsonNull()){var v=object(r.get("modelEvaluation"));fields(v,"rig","updatesPerStep","phase","projection");evaluation=new ModelEvaluation(new ContentId(string(v.get("rig"))),integer(v.get("updatesPerStep")),string(v.get("phase")),string(v.get("projection")));}
        return new AssemblyDocument(new ContentId(string(r.get("id"))),new ContentId(string(r.get("actor"))),new ContentId(string(r.get("presentation"))),motion,string(r.get("idle")),string(r.get("moving")),string(r.get("boost")),string(r.get("defaultWeapon")),weapons,version<3||r.get("combat").isJsonNull()?null:CombatProfile.decode(object(r.get("combat")),version),evaluation);
    }
    public byte[] encode() {
        int version=combat!=null&&combat.shield()!=null?10:combat!=null&&combat.guard()!=null?(combat.guard().hasCompositeDirections()?9:8):weapons.stream().anyMatch(w->!w.trailBindings().isEmpty())?7:modelEvaluation!=null?6:weapons.stream().anyMatch(w->w.feedback()!=null)?5:combat!=null&&combat.reactions().values().stream().anyMatch(b->b.retention()!=null)?4:combat!=null||weapons.stream().anyMatch(w->w.impact()!=null)?3:weapons.stream().anyMatch(w->w.guidance()!=null)?2:1;var r=new JsonObject();r.addProperty("format","combat-assembly");r.addProperty("version",version);r.addProperty("id",id.value());r.addProperty("actor",actor.value());r.addProperty("presentation",presentation.value());
        var m=new JsonObject();m.addProperty("substeps",locomotion.substeps());m.addProperty("retention",locomotion.retention());m.addProperty("coastingRetention",locomotion.coastingRetention());m.addProperty("backwardScale",locomotion.backwardScale());
        m.addProperty("gravity",locomotion.gravity());m.addProperty("jumpImpulse",locomotion.jumpImpulse());m.addProperty("width",locomotion.width());m.addProperty("height",locomotion.height());m.addProperty("boostEntryCost",locomotion.boostEntryCost());r.add("locomotion",m);
        r.addProperty("idle",idle);r.addProperty("moving",moving);r.addProperty("boost",boost);r.addProperty("defaultWeapon",defaultWeapon);var rows=new JsonArray();var gson=new Gson();if(version>=6){if(modelEvaluation==null)r.add("modelEvaluation",JsonNull.INSTANCE);else{var e=new JsonObject();e.addProperty("rig",modelEvaluation.rig().value());e.addProperty("updatesPerStep",modelEvaluation.updatesPerStep());e.addProperty("phase",modelEvaluation.phase());e.addProperty("projection",modelEvaluation.projection());r.add("modelEvaluation",e);}}
        for(var w:weapons){var row=new JsonObject();row.addProperty("role",w.role());row.addProperty("action",w.action().value());row.addProperty("pose",w.pose());row.add("nodes",gson.toJsonTree(w.nodes()));row.addProperty("muzzle",w.muzzle());row.addProperty("signal",w.signal().value());row.addProperty("handler",w.handler().value());row.addProperty("damageRule",w.damageRule().value());row.add("projectileModel",w.projectileModel()==null?JsonNull.INSTANCE:new JsonPrimitive(w.projectileModel().value()));row.addProperty("projectileSpeed",w.projectileSpeed());row.addProperty("lifetimeSteps",w.lifetimeSteps());row.add("hiddenMeshes",gson.toJsonTree(w.hiddenMeshes()));if(version>=2)row.add("guidance",w.guidance()==null?JsonNull.INSTANCE:w.guidance().encode());if(version>=3)row.add("impact",w.impact()==null?JsonNull.INSTANCE:w.impact().encode());if(version>=5)row.add("feedback",w.feedback()==null?JsonNull.INSTANCE:w.feedback().encode());if(version>=7){var trails=new JsonArray();for(var trail:w.trailBindings())trails.add(trail.encode());row.add("trails",trails);}rows.add(row);}r.add("weapons",rows);if(version>=3)r.add("combat",combat==null?JsonNull.INSTANCE:combat.encode(version));return ProtocolJson.encode(r);
    }
}
