package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import dev.capsulearena.data.SourceFixedAnimationInputs;
import java.nio.file.*;
import java.util.*;

/** Test-only receipts of actual fixed consumers; not a producer, clock or pose override. */
public final class FixedAnimationInputEvidence {
    private FixedAnimationInputEvidence() { }
    public static JsonElement snapshot(){return new GsonBuilder().create().toJsonTree(SourceFixedAnimationInputs.observations());}
    public static void requireThrowAndWrite(){
        if(System.getProperty(SourceFixedAnimationInputs.DIRECTORY_PROPERTY,"").isBlank())return;
        var loads=SourceFixedAnimationInputs.observations();var ordinary=loads.stream().filter(l->l.consumer().equals("ordinary-release")).toList();
        if(ordinary.size()<3||ordinary.stream().anyMatch(l->l.provenance()==null||l.provenance().originalDecoded()||l.decoderCalls()!=0))throw new IllegalStateException("real throw factories did not consume full fixed typed inputs");
        try{
            Path root=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();Path folder=root.resolve(("run/"+ContentIdentity.researchPrefix()+"tests/fixed-animation-server-")+UUID.randomUUID());Files.createDirectories(folder);
            var receipt=new JsonObject();receipt.addProperty("passed",true);receipt.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));receipt.addProperty("ordinaryTypedLoads",ordinary.size());receipt.add("loads",snapshot());
            Files.writeString(folder.resolve("receipt.json"),new GsonBuilder().setPrettyPrinting().create().toJson(receipt)+"\n",StandardOpenOption.CREATE_NEW);
            dev.capsulearena.CapsuleArena.LOGGER.info("[fixed animation server] PASS receipt={} ordinaryTypedLoads={}",folder.resolve("receipt.json"),ordinary.size());
        }catch(java.io.IOException e){throw new IllegalStateException("fixed animation server evidence failed",e);}
    }
}
