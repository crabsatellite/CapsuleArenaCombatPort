package dev.capsulearena.combat;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import dev.combatcontent.runtime.*;
import java.nio.file.*;
import java.io.*;
import java.security.*;
import java.util.*;

/** Direct legacy actor/pose/JSON capture before extending its optional state.
 * Canonicalize map order only; no reconstructed expected mechanics. */
public final class LegacyActorApiProbe {
    private static final Gson JSON=new Gson();
    private static JsonElement canonical(JsonElement value){
        if(value.isJsonObject()){var object=new JsonObject();new TreeSet<>(value.getAsJsonObject().keySet()).forEach(k->object.add(k,canonical(value.getAsJsonObject().get(k))));return object;}
        if(value.isJsonArray()){var array=new JsonArray();value.getAsJsonArray().forEach(v->array.add(canonical(v)));return array;}return value;
    }
    public static void main(String[] args)throws Exception{
        var root=Path.of(args[0]);var phase=args[1];if(!Set.of("before","after").contains(phase))throw new IllegalArgumentException("phase required");var folder=root.resolve(args.length>2?args[2]:"build/framework-p04l");boolean extended=args.length>3&&args[3].equals("reactive");Files.createDirectories(folder);var pack=FolderPack.load(root.resolve("framework/content-protocol/examples/workshop"));
        var ids=new TreeSet<ContentId>(Comparator.comparing(ContentId::value));ids.addAll(pack.assemblies().keySet());ids.addAll(pack.formSets().keySet());int samples=0,programs=0;
        try(var result=new DataOutputStream(Files.newOutputStream(folder.resolve(phase+"-legacy-actor-apis.bin"),StandardOpenOption.CREATE_NEW))){
            result.writeUTF("actual-legacy-actor-apis-v1");for(var id:ids){
                // Added authored programs have their own new-feature evidence;
                // this capture retains the five pre-existing identities only.
                if(!Set.of("example:workshop_scout","example:workshop_siege","example:workshop_guided","example:workshop_morph","example:workshop_oneway").contains(id.value())&&!(extended&&Set.of("example:workshop_reactive","example:workshop_brawler","example:workshop_reactive_forms").contains(id.value())))continue;programs++;
                var definition=pack.assemblies().containsKey(id)?ActorProgram.single(ActorAssembly.standard(pack,id)):new ActorProgram(pack,id);var actor=new ActorExecution(definition);var hash=MessageDigest.getInstance("SHA-256");var out=new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(),hash));
                for(int step=0;step<160;step++){
                    if(extended&&definition.supportsCombat()&&Set.of(6,24,53,88,131).contains(step))out.writeUTF(canonical(JSON.toJsonTree(actor.applyImpact(new Impact("flinch",1),true,()->ActorExecution.DamageResult.APPLIED))).toString());
                    if(Set.of(16,64,96,144).contains(step))out.writeBoolean(actor.requestForm("toggle",new dev.combatcontent.bridge.FormAdmissions.Vitals(80,120)));
                    var input=new ActorExecution.Input(step%8<4?1:-1,step%6<2?.5f:0,step*7,step%10<5,step%23==0,step%11<5,step%19==0?1:0);var response=actor.advance(input,step%24<8);
                    out.writeUTF(canonical(JSON.toJsonTree(response)).toString());out.writeUTF(canonical(JSON.toJsonTree(definition.appearance(actor.view(),.37))).toString());samples++;
                    if(step==47||step==110){var copy=new ActorExecution(definition);copy.restore(actor.view());actor=copy;}
                }
                actor.stop();out.writeUTF(canonical(JSON.toJsonTree(actor.view())).toString());out.flush();result.writeUTF(id.value());result.write(hash.digest());
            }
        }
        var output=folder.resolve(phase+"-legacy-actor-apis.bin");System.out.println("ACTUAL_LEGACY_ACTOR_API programs="+programs+" samples="+samples+" sha256="+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(output))));
    }
}
