package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import dev.capsulearena.client.camera.SourceSpecialCameraScriptVm;

/** Exact CLOSURE->SETGLOBAL ordinary programs. Presence is not a factory gate. */
public final class SourceRangedScriptPrograms {
    private static final Library LIBRARY=load();
    private SourceRangedScriptPrograms() {}
    public static Map<String,Program> all() {return LIBRARY.programs();}
    public static Program get(String function) {return LIBRARY.programs().get(function);}
    public static List<Slot> slots() {return LIBRARY.slots();}
    private static Library load() {
        String path=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/ranged_script_programs.json");
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if(stream==null)return new Library(1,"",0,List.of(),Map.of(),Map.of(),List.of(),0,0);
            Library data=new Gson().fromJson(new InputStreamReader(stream,StandardCharsets.UTF_8),Library.class);
            if(data.schemaVersion()!=1 || data.slots().size()!=data.slotCount()
                    || !data.conflictingPrograms().isEmpty()
                    || !data.missingPrograms().isEmpty()
                    || !dev.capsulearena.content.RuntimeTableIdentity.wellFormed(data.sourceExeSha256()))
                throw new IllegalStateException("ordinary Lua corpus drift");
            for(var p:data.programs().values())if(p.parameterCount()!=1 || p.maxStackSize()<1
                    || p.codeWords().isEmpty() || p.constants()==null || p.calls()==null
                    || p.prototypeSha256()==null || p.prototypeSha256().length()!=64)
                throw new IllegalStateException("invalid ranged Lua program");
            for(var slot:data.slots())if(!data.programs().containsKey(slot.function()))
                throw new IllegalStateException("missing literal ranged Lua slot "+slot);
            return data;
        }catch(Exception e){throw new IllegalStateException("ranged Lua source unavailable",e);}
    }
    public record Library(int schemaVersion,String sourceExeSha256,int slotCount,List<Slot> slots,
                          Map<String,Program> programs,Map<String,JsonElement> conflictingPrograms,List<String> missingPrograms,
                          int overlaySlotCount,int overlayProgramCount) {}
    public record Slot(String unit,int slot,int weapon,String function) {}
    public record Call(String api,String dispatch,List<JsonElement> arguments,boolean allArgumentsLiteral,int pc) {}
    public record Program(String scriptFile,String prototypeSha256,List<JsonElement> constants,
                          List<Long> codeWords,int parameterCount,int maxStackSize,List<Call> calls,
                          List<String> opcodes,List<String> scriptFiles) {
        public SourceSpecialCameraScriptVm.BytecodeProgram bytecode() {
            return new SourceSpecialCameraScriptVm.BytecodeProgram(constants,codeWords,parameterCount,maxStackSize);
        }
        /** Keep specialized native sinks explicitly distinct. */
        public boolean directFactoryOnly() {
            return calls.stream().noneMatch(c->c.api().equals("RangedMultiAttackProc") || c.api().equals("CreateFang"));
        }
        /** CFang has an independently attributed factory; never borrow Multi. */
        public boolean fangFactoryOnly() {
            return calls.stream().anyMatch(c->c.api().equals("CreateFang"))
                    && calls.stream().noneMatch(c->java.util.Set.of("RangedAttackProc","MissileAttackProc","RangedMultiAttackProc").contains(c.api()));
        }
        public boolean multiFactoryOnly() {
            return calls.stream().anyMatch(c->c.api().equals("RangedMultiAttackProc"))
                    &&calls.stream().noneMatch(c->java.util.Set.of("RangedAttackProc","MissileAttackProc","CreateFang").contains(c.api()));
        }
        /** Multi beside the primary/missile factories, no CFang. Each call is attributed to the
         * weapon current when it is made (ChangeWeapon), so the sinks never borrow each other. */
        public boolean mixedFactory() {
            return calls.stream().anyMatch(c->c.api().equals("RangedMultiAttackProc"))
                    &&calls.stream().anyMatch(c->c.api().equals("RangedAttackProc")||c.api().equals("MissileAttackProc"))
                    &&calls.stream().noneMatch(c->c.api().equals("CreateFang"));
        }
        /** Every node the program names is a literal and the set fits the member transport. A
         * program computing its node names needs a scene binding not recovered yet, so it stays
         * outside dispatch rather than failing when its nodes are sampled. */
        public boolean literalNodeBank() {
            var nodes=literalNodes();
            return nodes!=null&&nodes.size()<=SourceWeaponMemberSnapshot.MAX_MEMBERS;
        }
        /** The factory routes the ordinary dispatch runs, with a node bank it can sample. */
        public boolean dispatchable() {
            return (directFactoryOnly()||fangFactoryOnly()||multiFactoryOnly()||mixedFactory())&&literalNodeBank();
        }
        /** Sampling candidates only. Static calls must never become runtime shots. */
        public List<String> namedNodes() {
            var names=literalNodes();
            if(names==null)throw new IllegalStateException("nonliteral script node requires a separate scene binding");
            return names;
        }
        private List<String> literalNodes() {
            var names=new java.util.LinkedHashSet<String>();
            for(var call:calls) {
                int argument=switch(call.api()) {
                    case "RangedAttackProc","MissileAttackProc","RangedMultiAttackProc" -> 1;
                    case "GetNodePos","GetNodeDir","GetNodeUp","CreateFang" -> 0;
                    default -> -1;
                };
                if(argument<0)continue;
                if(call.arguments()==null || argument>=call.arguments().size()
                        || call.arguments().get(argument)==null || !call.arguments().get(argument).isJsonPrimitive()
                        || !call.arguments().get(argument).getAsJsonPrimitive().isString())
                    return null;
                names.add(call.arguments().get(argument).getAsString());
            }
            return List.copyOf(names);
        }
    }
}
