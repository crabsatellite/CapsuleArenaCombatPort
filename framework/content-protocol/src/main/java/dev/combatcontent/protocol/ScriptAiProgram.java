package dev.combatcontent.protocol;

import com.google.gson.JsonObject;
import java.util.*;
import java.util.regex.Pattern;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** External script, ABI names and constants. The host owns every admitted game action. */
public record ScriptAiProgram(ContentId id, String vm, String entrypoint,
        Map<String,String> callbacks, Map<String,String> actorMethods,
        JsonObject globals, List<Script> scripts, List<ActorProfile> actorProfiles) {
    public static final String PROFILE="combatcontent:script-ai/1";
    private static final Pattern NAME=Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,127}");
    private static final Pattern ABI=Pattern.compile("[a-z][a-z0-9._/-]{0,127}");
    private static final Set<String> PROFILE_CALLS = Set.of(
            "actor.getrangedattacklength", "actor.getmeleeattacklength", "actor.checkinattacklength");
    private static final String SUCCESSION_CALL = "actor.setsuccessionattackflg";
    public static final String SCENE_TARGET_SEARCH = "scene.searchlockplayer";

    /** Attack pause bases in ordered source updates, after the source profile's mode selection. */
    public record AttackCadence(int successionPauseUpdates,int pulsePauseUpdates) {
        public AttackCadence {
            if (successionPauseUpdates<0 || pulsePauseUpdates<0 || pulsePauseUpdates>Integer.MAX_VALUE-9)
                throw bad("invalid AI actor attack cadence");
        }
    }

    /** Authored target ray and body rotation rules for an unpiloted actor. */
    public record NpcTargetAim(int rayMode,int maximumTurnDegrees,float turnIncreaseDegrees,
                               List<Integer> fixedHeadingWeapons) {
        public NpcTargetAim {
            if (rayMode<0 || rayMode>3) throw bad("invalid NPC attack ray mode");
            if (maximumTurnDegrees<0 || !Float.isFinite(turnIncreaseDegrees) || turnIncreaseDegrees<0)
                throw bad("invalid NPC target turn parameters");
            fixedHeadingWeapons=List.copyOf(fixedHeadingWeapons);
            if (fixedHeadingWeapons.stream().anyMatch(id -> id<=0)
                    || new HashSet<>(fixedHeadingWeapons).size()!=fixedHeadingWeapons.size())
                throw bad("invalid NPC fixed-heading weapon identity");
        }
    }

    /** Source-authored values on the selected actor profile, in source-world units. */
    public record ActorProfile(ContentId id, int unitId, String role,
                               float rangedAttackLength, float meleeAttackLength,AttackCadence attackCadence,
                               Integer targetScanMode,NpcTargetAim npcTargetAim) {
        public ActorProfile(ContentId id,int unitId,String role,float rangedAttackLength,float meleeAttackLength) {
            this(id,unitId,role,rangedAttackLength,meleeAttackLength,null,null,null);
        }

        public ActorProfile(ContentId id,int unitId,String role,float rangedAttackLength,float meleeAttackLength,
                            AttackCadence attackCadence) {
            this(id,unitId,role,rangedAttackLength,meleeAttackLength,attackCadence,null,null);
        }

        public ActorProfile(ContentId id,int unitId,String role,float rangedAttackLength,float meleeAttackLength,
                            AttackCadence attackCadence,Integer targetScanMode) {
            this(id,unitId,role,rangedAttackLength,meleeAttackLength,attackCadence,targetScanMode,null);
        }

        public ActorProfile {
            Objects.requireNonNull(id);
            if (unitId < 1 || unitId > 999_999_999 || role == null || !NAME.matcher(role).matches())
                throw bad("invalid AI actor profile identity");
            if (!Float.isFinite(rangedAttackLength) || rangedAttackLength < 0
                    || !Float.isFinite(meleeAttackLength) || meleeAttackLength < 0)
                throw bad("invalid AI actor profile attack lengths");
            if (targetScanMode!=null && (targetScanMode<0 || targetScanMode>2))
                throw bad("invalid AI actor profile target scan mode");
        }
    }

    public ScriptAiProgram(ContentId id, String vm, String entrypoint,
            Map<String,String> callbacks, Map<String,String> actorMethods,
            JsonObject globals, List<Script> scripts) {
        this(id, vm, entrypoint, callbacks, actorMethods, globals, scripts, List.of());
    }
    public record Script(ContentId id, String sha256, String base64) {
        public Script {
            Objects.requireNonNull(id);
            if(sha256==null||!ProtocolPatterns.SHA256.matcher(sha256).matches())throw bad("AI script hash required");
            if(base64==null||base64.length()>HostDataDocument.MAX_DATA_BYTES)throw bad("AI script byte budget");
            byte[] bytes;
            try { bytes=Base64.getDecoder().decode(base64); }
            catch(IllegalArgumentException failure){throw bad("AI script base64 differs");}
            if(!FolderPack.sha256(bytes).equals(sha256))throw bad("AI script digest differs");
        }
        public byte[] bytes(){return Base64.getDecoder().decode(base64);}
    }
    public ScriptAiProgram {
        Objects.requireNonNull(id);
        if(!"lua-5.0.3".equals(vm)||entrypoint==null||!NAME.matcher(entrypoint).matches())throw bad("unsupported AI VM or entrypoint");
        callbacks=bindings(callbacks);actorMethods=bindings(actorMethods);
        globals=Objects.requireNonNull(globals).deepCopy();
        ScriptAiDamageItems.fromGlobals(globals);
        ScriptAiLoadout.fromGlobals(globals);
        for(var key:globals.keySet())
            if(!NAME.matcher(key).matches()||callbacks.containsKey(key))throw bad("AI global identity collides");
        scripts=List.copyOf(scripts);
        if(scripts.isEmpty()||scripts.size()>256||scripts.stream().map(Script::id).distinct().count()!=scripts.size())
            throw bad("AI script membership differs");
        if(globals.toString().length()+scripts.stream().mapToLong(s->s.base64().length()).sum()>HostDataDocument.MAX_DATA_BYTES)
            throw bad("AI program byte budget");
        actorProfiles = List.copyOf(actorProfiles);
        if (actorProfiles.size() > 256
                || actorProfiles.stream().map(ActorProfile::id).distinct().count() != actorProfiles.size()
                || actorProfiles.stream().map(ActorProfile::unitId).distinct().count() != actorProfiles.size())
            throw bad("AI actor profiles require distinct identities and unit bindings");
        if (!actorProfiles.isEmpty() && (actorMethods.containsKey("profileId") || actorMethods.containsKey("role")))
            throw bad("AI actor method collides with profile attribute");
        if (actorProfiles.isEmpty() && (!Collections.disjoint(PROFILE_CALLS, actorMethods.values())
                || !Collections.disjoint(PROFILE_CALLS, callbacks.values())))
            throw bad("AI attack length callbacks require actor profiles");
        if ((actorMethods.containsValue(SUCCESSION_CALL) || callbacks.containsValue(SUCCESSION_CALL))
                && (actorProfiles.isEmpty() || actorProfiles.stream().anyMatch(p -> p.attackCadence()==null)))
            throw bad("AI succession callback requires attack cadence on every actor profile");
        if ((callbacks.containsValue(SCENE_TARGET_SEARCH) || actorMethods.containsValue(SCENE_TARGET_SEARCH))
                && (actorProfiles.isEmpty() || actorProfiles.stream().anyMatch(p -> p.targetScanMode()==null)))
            throw bad("AI scene target search requires the target scan mode on every actor profile");
    }
    private static Map<String,String> bindings(Map<String,String> bindings){
        if(bindings.size()>512)throw bad("AI binding budget");
        for(var entry:bindings.entrySet())
            if(!NAME.matcher(entry.getKey()).matches()||!ABI.matcher(entry.getValue()).matches())throw bad("AI binding identity differs");
        return Map.copyOf(bindings);
    }
    @Override public JsonObject globals(){return globals.deepCopy();}
    public Set<String> requiredHostCalls(){var set=new HashSet<>(callbacks.values());set.addAll(actorMethods.values());return Set.copyOf(set);}
    public void requireNavigationCompatibility(NavigationMeshDocument mesh) {
        if (mesh!=null && !mesh.hasFiringPositions() && requiredHostCalls().contains("actor.setmoveshotpos"))
            throw bad("AI firing-position callback requires firingPositions on the bound mesh");
    }
    public static ScriptAiProgram decode(HostDataDocument document){
        if(!PROFILE.equals(document.profile()))throw bad("unsupported script AI profile");
        var root=document.data();
        var profiles = new ArrayList<ActorProfile>();
        if (root.has("actorProfiles")) {
            fields(root,"vm","entrypoint","callbacks","actorMethods","globals","scripts","actorProfiles");
            for (var element : array(root.get("actorProfiles"))) {
                var row = object(element);
                var names=new HashSet<>(Set.of("id","unitId","role","rangedAttackLength","meleeAttackLength"));
                if (row.has("attackCadence")) names.add("attackCadence");
                if (row.has("targetScanMode")) names.add("targetScanMode");
                if (row.has("npcTargetAim")) names.add("npcTargetAim");
                fields(row,names.toArray(String[]::new));
                AttackCadence cadence=null;
                if (row.has("attackCadence")) {
                    var timing=object(row.get("attackCadence"));
                    fields(timing,"successionPauseUpdates","pulsePauseUpdates");
                    cadence=new AttackCadence(integer(timing.get("successionPauseUpdates")),
                            integer(timing.get("pulsePauseUpdates")));
                }
                Integer scan=row.has("targetScanMode")?integer(row.get("targetScanMode")):null;
                profiles.add(new ActorProfile(new ContentId(string(row.get("id"))), integer(row.get("unitId")),
                        string(row.get("role")), number(row.get("rangedAttackLength")),
                        number(row.get("meleeAttackLength")),cadence,scan,readNpcTargetAim(row)));
            }
            if (profiles.isEmpty()) throw bad("declared AI actor profile list is empty");
        } else {
            fields(root,"vm","entrypoint","callbacks","actorMethods","globals","scripts");
        }
        var scripts=new ArrayList<Script>();
        for(var element:array(root.get("scripts"))){
            var row=object(element);fields(row,"id","sha256","base64");
            scripts.add(new Script(new ContentId(string(row.get("id"))),string(row.get("sha256")),string(row.get("base64"))));
        }
        return new ScriptAiProgram(document.id(),string(root.get("vm")),string(root.get("entrypoint")),
                readBindings(object(root.get("callbacks"))),readBindings(object(root.get("actorMethods"))),
                object(root.get("globals")),scripts,profiles);
    }
    private static NpcTargetAim readNpcTargetAim(JsonObject row) {
        if (!row.has("npcTargetAim")) return null;
        var values=object(row.get("npcTargetAim"));
        fields(values,"rayMode","maximumTurnDegrees","turnIncreaseDegrees","fixedHeadingWeapons");
        var weapons=new ArrayList<Integer>();
        for (var entry:array(values.get("fixedHeadingWeapons"))) weapons.add(integer(entry));
        return new NpcTargetAim(integer(values.get("rayMode")),integer(values.get("maximumTurnDegrees")),
                number(values.get("turnIncreaseDegrees")),weapons);
    }
    private static Map<String,String> readBindings(JsonObject object){
        var result=new LinkedHashMap<String,String>();object.entrySet().forEach(e->result.put(e.getKey(),string(e.getValue())));return result;
    }
    public HostDataDocument document(){
        var root=new JsonObject();root.addProperty("vm",vm);root.addProperty("entrypoint",entrypoint);
        var cb=new JsonObject();new TreeMap<>(callbacks).forEach(cb::addProperty);root.add("callbacks",cb);
        var methods=new JsonObject();new TreeMap<>(actorMethods).forEach(methods::addProperty);root.add("actorMethods",methods);
        root.add("globals",globals());var rows=new com.google.gson.JsonArray();
        for(var script:scripts){var row=new JsonObject();row.addProperty("id",script.id().value());row.addProperty("sha256",script.sha256());row.addProperty("base64",script.base64());rows.add(row);}
        root.add("scripts",rows);
        if (!actorProfiles.isEmpty()) {
            var profiles = new com.google.gson.JsonArray();
            for (var profile : actorProfiles) {
                var row = new JsonObject();
                row.addProperty("id", profile.id().value());
                row.addProperty("unitId", profile.unitId());
                row.addProperty("role", profile.role());
                row.addProperty("rangedAttackLength", profile.rangedAttackLength());
                row.addProperty("meleeAttackLength", profile.meleeAttackLength());
                if (profile.targetScanMode()!=null) row.addProperty("targetScanMode",profile.targetScanMode());
                if (profile.attackCadence()!=null) {
                    var cadence=new JsonObject();
                    cadence.addProperty("successionPauseUpdates",profile.attackCadence().successionPauseUpdates());
                    cadence.addProperty("pulsePauseUpdates",profile.attackCadence().pulsePauseUpdates());
                    row.add("attackCadence",cadence);
                }
                if (profile.npcTargetAim()!=null) {
                    var source=profile.npcTargetAim();
                    var aim=new JsonObject();
                    var weapons=new com.google.gson.JsonArray();
                    source.fixedHeadingWeapons().forEach(weapons::add);
                    aim.addProperty("rayMode",source.rayMode());
                    aim.addProperty("maximumTurnDegrees",source.maximumTurnDegrees());
                    aim.addProperty("turnIncreaseDegrees",source.turnIncreaseDegrees());
                    aim.add("fixedHeadingWeapons",weapons);
                    row.add("npcTargetAim",aim);
                }
                profiles.add(row);
            }
            root.add("actorProfiles", profiles);
        }
        return new HostDataDocument(id,PROFILE,root);
    }
}
