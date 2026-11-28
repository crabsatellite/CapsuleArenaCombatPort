package dev.combatcontent.runtime;

import com.google.gson.JsonObject;
import dev.combatcontent.protocol.*;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ScriptAiSessionTest {
    private static ScriptAiProgram program(String source){
        byte[] bytes=source.getBytes(StandardCharsets.UTF_8);
        return new ScriptAiProgram(new ContentId("fixture:script-ai"),"lua-5.0.3","Think",
                Map.of("Clock","clock-ms"),Map.of("Attack","attack-held"),new JsonObject(),
                List.of(new ScriptAiProgram.Script(new ContentId("fixture:decision"),FolderPack.sha256(bytes),Base64.getEncoder().encodeToString(bytes))));
    }
    @Test void importedProgramExecutesWithPersistentMemoryAndDeclaredHostCalls(){
        var programme=program("local memory={};function Think(actor) local id=actor.id;memory[id]=(memory[id] or 0)+1;"
                +"actor:Attack(memory[id]>1);return {count=memory[id],clock=Clock()} end");
        var decoded=ScriptAiProgram.decode(HostDataDocument.decode(programme.document().encode()));
        var calls=new ArrayList<List<Object>>();
        try(var session=new ScriptAiSession(decoded,Set.of("clock-ms","attack-held"),(name,args)->{
            if(name.equals("clock-ms"))return 150;
            calls.add(args);return null;
        })){
            assertEquals(1d,((Map<?,?>)session.update("1:1",Map.of("id",1))).get("count"));
            assertEquals(2d,((Map<?,?>)session.update("1:1",Map.of("id",1))).get("count"));
            assertEquals(1d,((Map<?,?>)session.update("2:1",Map.of("id",2))).get("count"));
            assertEquals(List.of(false,true,false),calls.stream().map(c->c.get(1)).toList());
            assertEquals(1d,((Map<?,?>)calls.getFirst().getFirst()).get("id"));
        }
    }
    @Test void actorTablesKeepIdentityAndPrivateScriptStateUntilExplicitRetirement(){
        var programme=program("local prior=nil;function Think(actor) local same=prior==actor;prior=actor;"
                +"actor.owned=(actor.owned or 0)+1;return {same=same,owned=actor.owned,stale=actor.stale} end");
        try(var session=new ScriptAiSession(programme,Set.of("clock-ms","attack-held"),(n,a)->null)){
            session.update("life-1",Map.of("id",1,"stale",true));
            var retained=(Map<?,?>)session.update("life-1",Map.of("id",1));
            assertEquals(true,retained.get("same"));assertEquals(2d,retained.get("owned"));assertFalse(retained.containsKey("stale"));
            session.release("life-1");
            var fresh=(Map<?,?>)session.update("life-1",Map.of("id",1));
            assertEquals(false,fresh.get("same"));assertEquals(1d,fresh.get("owned"));
        }
    }
    @Test void incompleteBindingsHashesAndEntrypointsRejectBeforeGameplay(){
        var program=program("function Think(actor) actor:Attack(true) end");
        assertThrows(IllegalArgumentException.class,()->new ScriptAiSession(program,Set.of("clock-ms"),(n,a)->null));
        assertThrows(IllegalArgumentException.class,()->new ScriptAiProgram.Script(new ContentId("fixture:bad"),"0".repeat(64),"eA=="));
        assertThrows(IllegalStateException.class,()->new ScriptAiSession(program("function Other() end"),Set.of("clock-ms","attack-held"),(n,a)->null));
    }
}
