package dev.capsulearena.combat;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Plain-JVM characterization of the actual reaction APIs, not a copied oracle
 * or another test per source record. Per-profile hashes include every result. */
public final class SourceReactionApiProbe {
    private static long samples,receipts;
    private static void sample(DataOutputStream out,SourceReactionTimeline.Sample s)throws IOException{
        samples++;out.writeInt(s.stage().ordinal());out.writeInt(s.updates());out.writeInt(Float.floatToRawIntBits(s.frame()));out.writeInt(Float.floatToRawIntBits(s.rate()));out.writeInt(s.holdUpdates());out.writeInt(s.resumeUpdate());out.writeInt(s.tailUpdates());out.writeInt(s.opacityCounter());out.writeBoolean(s.movementLocked());out.writeInt(Float.floatToRawIntBits(s.opacity368(true)));out.writeInt(Float.floatToRawIntBits(s.opacity368(false)));
    }
    private static void receipt(DataOutputStream out,SourceReactionTimeline.ModelReceipt r,SourceReactionTimeline.Clock owner)throws IOException{
        out.writeBoolean(r!=null);if(r==null)return;receipts++;out.writeBoolean(r.owner()==owner);out.writeInt(r.update());out.writeInt(Float.floatToRawIntBits(r.previousFrame()));out.writeInt(Float.floatToRawIntBits(r.frame()));out.writeInt(Float.floatToRawIntBits(r.terminal()));out.writeInt(Float.floatToRawIntBits(r.rate()));out.writeBoolean(r.finished());out.writeInt(r.crossedControls().size());
        for(var c:r.crossedControls()){out.writeInt(c.frame());out.writeInt(c.ordinal());out.writeInt(c.type());out.writeInt(Float.floatToRawIntBits(c.value()));}
    }
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]).toRealPath(),job=root.resolve(args.length>2?args[2]:"build/framework-p04k");String phase=args[1];if(!Set.of("before","after").contains(phase))throw new IllegalArgumentException("explicit phase required");Files.createDirectories(job);
        var profiles=new TreeMap<>(SourceReactionTimeline.profiles());int supported=0,unsupported=0,scenarios=0,maxUpdates=0;
        try(var output=new DataOutputStream(Files.newOutputStream(job.resolve(phase+"-reaction-apis.bin"),StandardOpenOption.CREATE_NEW))){
            output.writeUTF("actual-reaction-apis-v1");output.writeInt(profiles.size());
            for(var entry:profiles.entrySet()){
                var p=entry.getValue();output.writeUTF(entry.getKey());output.writeBoolean(p.supportedClock());
                if(!p.supportedClock()){unsupported++;try{new SourceReactionTimeline.Clock(p,true);throw new AssertionError("unsupported reaction admitted");}catch(IllegalArgumentException expected){output.writeUTF(expected.getClass().getName());}continue;}
                supported++;
                for(boolean ko:new boolean[]{false,true})for(boolean phased:new boolean[]{false,true}){
                    scenarios++;var digest=MessageDigest.getInstance("SHA-256");var out=new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(),digest));var status=new SourceReactionTimeline.StatusClock();var clock=new SourceReactionTimeline.Clock(p,ko,status);var pending=SourceReactionTimeline.MoveRequest.NONE;
                    out.writeBoolean(clock.profile()==p);out.writeBoolean(clock.statusClock()==status);out.writeBoolean(clock.knockdown());sample(out,clock.sample());int update;
                    for(update=1;update<=2000&&clock.sample().stage()!=SourceReactionTimeline.Stage.DONE;update++){
                        if(!phased){sample(out,clock.advance(false));continue;}
                        var model=clock.advanceModelPhase();receipt(out,model,clock);status.beforeMove(ko);
                        if(pending==SourceReactionTimeline.MoveRequest.GETUP)clock.enterGetup();else if(pending==SourceReactionTimeline.MoveRequest.WAIT)clock.completeMovementOwner();
                        pending=clock.advanceMovePhase(model,update==45);out.writeInt(pending.ordinal());status.afterMove(ko);clock.finishStatusPhase();sample(out,clock.sample());
                        if(update==1){var foreign=new SourceReactionTimeline.Clock(p,ko);out.writeInt(foreign.advanceMovePhase(model,false).ordinal());sample(out,foreign.sample());}
                    }
                    if(clock.sample().stage()!=SourceReactionTimeline.Stage.DONE)throw new AssertionError("unbounded admitted source reaction "+entry.getKey());maxUpdates=Math.max(maxUpdates,update-1);
                    sample(out,clock.acceptNormalStatus());sample(out,clock.exitMovementOwner());clock.completeMovementOwner();clock.finishStatusPhase();sample(out,clock.sample());receipt(out,clock.advanceModelPhase(),clock);
                    out.flush();output.writeBoolean(ko);output.writeBoolean(phased);output.writeInt(update-1);output.write(digest.digest());
                }
            }
            for(String action:List.of("hurt_melee","knockdown","knockdown_back","knockdown_splash")){
                var p=SourceReactionTimeline.get("10001",action);if(p==null||!p.supportedClock())continue;
                for(double at:new double[]{0,.25,1,20.5,44.75,100.25,250.75})for(int resume:new int[]{-1,46}){
                    sample(output,SourceReactionTimeline.atSourceUpdates(p,true,at,resume));output.writeInt(Float.floatToRawIntBits(SourceReactionTimeline.frameAtSourceUpdates(p,true,at,resume)));
                }
                var c=new SourceReactionTimeline.Clock(p,true);var model=c.advanceModelPhase();c.advanceMovePhase(model,false,3);sample(output,c.sample());c.enterGetup();sample(output,c.sample());sample(output,c.exitMovementOwner());c.statusClock().beforeMove(true);c.statusClock().afterMove(true);sample(output,c.sample());c.statusClock().acceptNormal();c.finishStatusPhase();sample(output,c.sample());
            }
        }
        var output=job.resolve(phase+"-reaction-apis.bin");String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(output)));
        var inventory=new JsonObject();inventory.addProperty("profiles",profiles.size());inventory.addProperty("supportedProfiles",supported);inventory.addProperty("unsupportedRetained",unsupported);inventory.addProperty("actualApiScenarios",scenarios);inventory.addProperty("actualSamples",samples);inventory.addProperty("actualModelReceipts",receipts);inventory.addProperty("maximumCompletedUpdates",maxUpdates);inventory.addProperty("sha256",hash);
        Files.writeString(job.resolve(phase+"-reaction-inventory.json"),new GsonBuilder().setPrettyPrinting().create().toJson(inventory),StandardOpenOption.CREATE_NEW);System.out.println(inventory);
    }
}
