package dev.combatcontent.runtime;

import com.google.gson.JsonElement;
import dev.combatcontent.protocol.FolderPack;
import dev.combatcontent.protocol.ScriptAiProgram;
import java.util.*;

/** One persistent script universe; actor identity/lifetime and host calls remain explicit. */
public final class ScriptAiSession implements AutoCloseable {
    private final Lua50Runtime lua;
    private final ScriptAiProgram program;
    private final Map<String,Object> methods;
    private boolean dispatching;

    public ScriptAiSession(ScriptAiProgram program, Set<String> supportedCalls, Lua50Runtime.Host host){
        this.program=Objects.requireNonNull(program);
        var missing=new TreeSet<>(program.requiredHostCalls());missing.removeAll(supportedCalls);
        if(!missing.isEmpty())throw new IllegalArgumentException("AI host bindings unavailable: "+missing);
        // Validate every byte before creating a VM or running any package initialization.
        for(var script:program.scripts())
            if(!FolderPack.sha256(script.bytes()).equals(script.sha256()))throw new IllegalArgumentException("AI script hash differs: "+script.id());
        lua=new Lua50Runtime(host);
        var bindings=new LinkedHashMap<String,Object>();
        program.actorMethods().forEach((name,semantic)->bindings.put(name,new Lua50Runtime.Function(semantic)));
        methods=Collections.unmodifiableMap(bindings);
        try{
            program.globals().entrySet().forEach(e->lua.global(e.getKey(),value(e.getValue())));
            program.callbacks().forEach((name,semantic)->lua.global(name,new Lua50Runtime.Function(semantic)));
            for(var script:program.scripts())lua.load(script.id().value(),script.bytes());
            lua.load("entrypoint-contract",("assert(type("+program.entrypoint()+")==\"function\",\"AI entrypoint unavailable\")")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            lua.load("actor-lifetime-bridge",("local update="+program.entrypoint()+";local actors={};"
                    +"function __combatcontent_ai_update(identity,attributes) "
                    +"local state=actors[identity];if not state then state={actor={},keys={}};actors[identity]=state end;"
                    +"for key in pairs(state.keys) do if attributes[key]==nil then state.actor[key]=nil end end;"
                    +"state.keys={};for key,value in pairs(attributes) do state.actor[key]=value;state.keys[key]=true end;"
                    +"return update(state.actor) end;"
                    +"function __combatcontent_ai_release(identity) actors[identity]=nil end")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }catch(RuntimeException|Error failure){lua.close();throw failure;}
    }
    private static Object value(JsonElement value){
        if(value.isJsonNull())return null;
        if(value.isJsonArray()){var list=new ArrayList<>();value.getAsJsonArray().forEach(e->list.add(value(e)));return list;}
        if(value.isJsonObject()){var map=new LinkedHashMap<String,Object>();value.getAsJsonObject().entrySet().forEach(e->map.put(e.getKey(),value(e.getValue())));return map;}
        var p=value.getAsJsonPrimitive();return p.isBoolean()?p.getAsBoolean():p.isNumber()?p.getAsDouble():p.getAsString();
    }
    /** Actor methods receive the immutable identity map as the Lua ':' self argument. */
    public Object update(String identity,Map<String,?> actor){
        if(identity==null||identity.isEmpty()||identity.length()>256)throw new IllegalArgumentException("AI actor lifetime identity");
        if(dispatching)throw new IllegalStateException("recursive AI dispatch");
        var table=new LinkedHashMap<String,Object>();table.putAll(actor);
        for(var method:methods.entrySet())
            if(table.putIfAbsent(method.getKey(),method.getValue())!=null)throw new IllegalArgumentException("AI actor binding collides");
        dispatching=true;
        try{return lua.invoke("__combatcontent_ai_update",List.of(identity,table));}
        finally{dispatching=false;}
    }
    public void release(String identity){lua.invoke("__combatcontent_ai_release",List.of(identity));}
    @Override public void close(){lua.close();}
}
