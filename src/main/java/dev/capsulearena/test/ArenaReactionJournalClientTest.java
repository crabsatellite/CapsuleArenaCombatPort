package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.ModEntities;
import dev.capsulearena.client.SourceReactionClientRuntime;
import dev.capsulearena.combat.*;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.*;
import static dev.capsulearena.combat.SourceReactionWireEnvelope.*;

/** Actual in-memory client/server delivery and vanilla same-dimension Respawn.
 * No renderer/audio acceptance and no complete mixed-OBS consumer is claimed. */
public final class ArenaReactionJournalClientTest {
    public static final String SCENARIO="runtime_network_reaction_journal",RESPAWN=SCENARIO+"_respawn";
    private record Actor(int id,UUID uuid){}
    private record Delivery(ReactionModelPayload payload,SourceReactionWorldRoute.Admission routeAdmission,long tick){}
    private static final List<Delivery> DELIVERIES=new ArrayList<>();
    private static final List<JsonObject> ARTIFACTS=new ArrayList<>();
    private static int stage,ticks,duplicateStart;
    private static boolean done;
    private static Actor actor;
    private static CompletableFuture<?> pending;
    private static ReactionModelPayload oldBaseline;
    private static long originalRoute,serialBeforeDuplicate;
    private static ClientLevel originalLevel;
    private static String scenario;
    private static UnitEntity modelActorBeforeRespawn;
    private static long modelOwnerBeforeRespawn,modelOwnerAfterRespawn;
    private static boolean sameClientActor;
    private static ReactionModelPayload actualClear;
    private static long serialBeforeHostClear,modelOwnerBeforeHostClear,modelOwnerAfterHostClear;
    private ArenaReactionJournalClientTest(){}
    public static boolean handles(String value){return SCENARIO.equals(value)||RESPAWN.equals(value);}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    /** Diagnostic export only. Gson's wildcard List<? extends Command>
     * adapter otherwise serializes the interface as {}, losing actual fields.
     * Serialize each immutable command by its real record class, not a DTO
     * reconstructed from the final entity scalar. No wire/game state mutation. */
    public static Gson evidenceGson(){
        var plain=new GsonBuilder().serializeNulls().create();
        return new GsonBuilder().setPrettyPrinting().serializeNulls().registerTypeAdapter(SourceReactionModelJournal.Batch.class,
                (JsonSerializer<SourceReactionModelJournal.Batch>)(batch,type,context)->{
                    var object=plain.toJsonTree(batch).getAsJsonObject();var commands=new JsonArray();
                    for(var command:batch.commands())commands.add(context.serialize(command,command.getClass()));
                    object.add("commands",commands);return object;
                }).create();
    }
    public static void resetForBatch(String value){
        cleanup();scenario=value;stage=ticks=duplicateStart=0;done=false;actor=null;pending=null;oldBaseline=null;originalLevel=null;DELIVERIES.clear();ARTIFACTS.clear();
        modelOwnerBeforeRespawn=modelOwnerAfterRespawn=0;sameClientActor=false;
        actualClear=null;serialBeforeHostClear=modelOwnerBeforeHostClear=modelOwnerAfterHostClear=0;
        ReactionModelClientBridge.install((connection,payload)->{
            var admission=SourceReactionRoutes.route(connection).admit(payload.envelope().header().worldRoute(),payload.ingress());
            SourceReactionClientRuntime.receive(connection,payload);
            if(DELIVERIES.size()>=512)throw new IllegalStateException("reaction ingress fixture exceeded bounded observations");
            DELIVERIES.add(new Delivery(payload,admission,Minecraft.getInstance().level==null?-1:Minecraft.getInstance().level.getGameTime()));
        });
    }
    public static Integer tick(){
        if(done)return 0;var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null||mc.getConnection()==null)return null;ticks++;
        try{
            require(ticks<=600,"stage timeout "+stage);
            if(pending!=null){if(!pending.isDone())return null;var value=pending.join();pending=null;if(value instanceof Actor a)actor=a;}
            var connection=mc.getConnection().getConnection();
            if(stage==0){
                originalLevel=mc.level;originalRoute=SourceReactionRoutes.route(connection).appliedRoute();require(originalRoute>0&&SourceReactionClientRuntime.boundRoute()==originalRoute,"actual Login hook did not establish applied route");
                UUID pilot=mc.player.getUUID();pending=server(()->{
                    var player=mc.getSingleplayerServer().getPlayerList().getPlayer(pilot);var g=ModEntities.UNIT_ENTITY.get().create(player.serverLevel());require(g!=null&&g.initializeDeployedForm("10001"),"source fixture model failed");
                    g.addTag(ArenaTestFixtures.TAG);g.setNoAi(true);g.setNoGravity(true);g.moveTo(player.getX()+4,player.getY(),player.getZ(),0,0);require(player.serverLevel().addFreshEntity(g),"fixture spawn failed");return new Actor(g.getId(),g.getUUID());
                });next(1);return null;
            }
            if(stage==1){
                var baseline=baseline(originalRoute);if(actor==null||baseline==null||mc.level.getEntity(actor.id())==null)return null;oldBaseline=baseline;
                var state=SourceReactionClientRuntime.inspect(actor.uuid());require(state!=null&&state.lastSerial()==0&&state.pendingWindows()==0,"tracking baseline was not zero-history");
                pending=server(()->{var g=(UnitEntity)mc.getSingleplayerServer().overworld().getEntity(actor.uuid());g.getAttackFSM().handleHit(1,Vec3.ZERO,0,WeaponHitType.UNKNOWN,99,SourceUnitHurtState.NORMAL);return true;});next(2);return null;
            }
            if(stage==2){
                var lives=DELIVERIES.stream().filter(d->d.payload().envelope() instanceof Live l&&l.header().actorUuid().equals(actor.uuid())&&!l.batch().windows().isEmpty()).toList();if(lives.size()<2)return null;
                var first=(Live)lives.getFirst().payload().envelope();var second=(Live)lives.get(1).payload().envelope();
                require(first.batch().windows().size()==2&&second.batch().windows().size()==3&&second.batch().publicationSerial()==first.batch().publicationSerial()+1,"real publisher lost or invented MODEL windows");
                require(first.batch().entries().size()==1&&first.batch().entries().getFirst().sourceStep()==1
                        &&first.batch().entries().getFirst().afterWindows()==0&&second.batch().entries().isEmpty(),
                        "actual codec delivery lost the Move entry or reissued it on continuation");
                var state=SourceReactionClientRuntime.inspect(actor.uuid());require(state!=null&&state.pendingWindows()>=5&&!state.streamFaulted()&&state.lastResult()==SourceReactionJournalCursor.Result.ACCEPTED,"actual full-window cursor ingress failed");
                require(state.pendingEntries()==1,"actual ingress must retain the unconsumed entry before its MODEL windows");
                require(state.committedFinal().generation()==0,"ingress-only service must not claim full OBS consumption");serialBeforeDuplicate=state.lastSerial();duplicateStart=DELIVERIES.size();
                UUID pilot=mc.player.getUUID();var packet=new ClientboundCustomPayloadPacket(oldBaseline);pending=server(()->{var p=mc.getSingleplayerServer().getPlayerList().getPlayer(pilot);p.connection.send(packet);p.connection.send(packet);return true;});next(3);return null;
            }
            if(stage==3){
                var copies=DELIVERIES.subList(duplicateStart,DELIVERIES.size()).stream().filter(d->d.payload().envelope().equals(oldBaseline.envelope())).toList();if(copies.size()<2)return null;
                require(copies.get(0).payload()!=copies.get(1).payload()&&copies.get(0).payload()!=oldBaseline,"same memory packet retained an old local delivery wrapper");
                require(copies.stream().allMatch(d->d.routeAdmission()==SourceReactionWorldRoute.Admission.ACCEPT),"same-route duplicate did not pass route authority");
                require(SourceReactionClientRuntime.inspect(actor.uuid()).lastSerial()>=serialBeforeDuplicate,"duplicate baseline rewound real cursor");
                if(SCENARIO.equals(scenario)){requestActualHostClear();return null;}
                modelActorBeforeRespawn=(UnitEntity)mc.level.getEntity(actor.id());
                var modelOwner=dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.inspect(modelActorBeforeRespawn);
                require(modelOwner!=null,"pre-respawn model owner unavailable");modelOwnerBeforeRespawn=modelOwner.ownerGeneration();
                UUID pilot=mc.player.getUUID();pending=server(()->{var p=mc.getSingleplayerServer().getPlayerList().getPlayer(pilot);double x=p.getX(),y=p.getY(),z=p.getZ();var replacement=mc.getSingleplayerServer().getPlayerList().respawn(p,false,Entity.RemovalReason.KILLED);
                    // Vanilla handleClientCommand assigns respawn's result to
                    // the reused listener.player. Calling only PlayerList left
                    // our fixture's inputs/tracking bound to a removed player.
                    replacement.connection.player=replacement;replacement.teleportTo(x,y,z);return true;});next(4);return null;
            }
            if(stage==4){
                long applied=SourceReactionRoutes.route(connection).appliedRoute();if(applied==originalRoute)return null;
                require(applied==originalRoute+1&&SourceReactionClientRuntime.boundRoute()==applied,"direct vanilla Respawn must advance applied route exactly once");require(mc.level==originalLevel,"same-dimension fixture unexpectedly loaded another ClientLevel");
                var before=SourceReactionClientRuntime.inspect(actor.uuid());SourceReactionClientRuntime.receive(connection,oldBaseline);require(Objects.equals(before,SourceReactionClientRuntime.inspect(actor.uuid())),"retained real pre-transition proof entered new service");
                duplicateStart=DELIVERIES.size();UUID pilot=mc.player.getUUID();var oldPacket=new ClientboundCustomPayloadPacket(oldBaseline);pending=server(()->{mc.getSingleplayerServer().getPlayerList().getPlayer(pilot).connection.send(oldPacket);return true;});next(5);return null;
            }
            if(stage==5){
                var stale=DELIVERIES.subList(duplicateStart,DELIVERIES.size()).stream().filter(d->d.payload().envelope().equals(oldBaseline.envelope())).findFirst();if(stale.isEmpty())return null;
                require(stale.get().payload().ingress().inboundRoute()==originalRoute+1&&stale.get().routeAdmission()==SourceReactionWorldRoute.Admission.WRONG_ROUTE,"old header resent through real network crossed transition fence");
                var current=baseline(originalRoute+1);if(current==null)return null;var state=SourceReactionClientRuntime.inspect(actor.uuid());if(state==null)return null;
                require(state.header().worldRoute()==originalRoute+1&&state.header().trackingEpoch()>oldBaseline.envelope().header().trackingEpoch(),"post-transition baseline did not replace old route/epoch");
                require(state.header().actorId()==actor.id()&&state.header().streamId().equals(oldBaseline.envelope().header().streamId()),"route test silently replaced the actor or producer stream");
                var actualActor=(UnitEntity)mc.level.getEntity(actor.id());
                var actualOwner=dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.inspect(actualActor);if(actualOwner==null)return null;
                sameClientActor=actualActor==modelActorBeforeRespawn;modelOwnerAfterRespawn=actualOwner.ownerGeneration();
                require(sameClientActor?modelOwnerAfterRespawn==modelOwnerBeforeRespawn:modelOwnerAfterRespawn!=modelOwnerBeforeRespawn,
                        "reaction route epoch was confused with the actual model/entity lifetime");
                serialBeforeDuplicate=state.lastSerial();pending=server(()->{var g=(UnitEntity)mc.getSingleplayerServer().overworld().getEntity(actor.uuid());g.getAttackFSM().handleHit(1,Vec3.ZERO,0,WeaponHitType.UNKNOWN,99,SourceUnitHurtState.NORMAL);return true;});next(6);return null;
            }
            if(stage==6){
                var state=SourceReactionClientRuntime.inspect(actor.uuid());if(state==null||state.lastSerial()<=serialBeforeDuplicate)return null;
                require(state.header().worldRoute()==originalRoute+1&&!state.streamFaulted()&&state.lastResult()==SourceReactionJournalCursor.Result.ACCEPTED&&state.pendingWindows()>0,"post-transition current live windows were not admitted");
                requestActualHostClear();return null;
            }
            if(stage==7){
                var delivery=DELIVERIES.subList(duplicateStart,DELIVERIES.size()).stream().filter(d->d.payload().envelope() instanceof Live l
                        &&l.header().actorUuid().equals(actor.uuid())&&!l.batch().clears().isEmpty()).findFirst();if(delivery.isEmpty())return null;
                actualClear=delivery.get().payload();var clear=((Live)actualClear.envelope()).batch();
                require(clear.complete()&&clear.publicationSerial()>serialBeforeHostClear&&clear.windows().isEmpty()&&clear.commands().size()==1
                        &&clear.clears().getFirst().sourceStep()==0&&clear.clears().getFirst().reason()==SourceReactionModelJournal.ClearReason.MC_CINEMATIC_REPLACEMENT
                        &&!clear.finalState().clockPresent(),"actual host clear codec/phase/final differs");
                var state=SourceReactionClientRuntime.inspect(actor.uuid());
                require(state!=null&&!state.streamFaulted()&&state.lastResult()==SourceReactionJournalCursor.Result.ACCEPTED&&state.pendingClears()==1
                        &&state.committedFinal().generation()<clear.finalState().generation(),"clear was skipped, duplicated or committed ahead of full timeline");
                duplicateStart=DELIVERIES.size();UUID pilot=mc.player.getUUID();var packet=new ClientboundCustomPayloadPacket(actualClear);
                pending=server(()->{var p=mc.getSingleplayerServer().getPlayerList().getPlayer(pilot);p.connection.send(packet);p.connection.send(packet);return true;});next(8);return null;
            }
            if(stage==8){
                var copies=DELIVERIES.subList(duplicateStart,DELIVERIES.size()).stream().filter(d->d.payload().envelope().equals(actualClear.envelope())).toList();if(copies.size()<2)return null;
                require(copies.get(0).payload()!=copies.get(1).payload()&&copies.stream().allMatch(d->d.payload()!=actualClear&&d.routeAdmission()==SourceReactionWorldRoute.Admission.ACCEPT),
                        "actual repeated clear did not obtain fresh local ingress proof");
                var state=SourceReactionClientRuntime.inspect(actor.uuid());
                require(state!=null&&state.pendingClears()==1&&state.lastResult()==SourceReactionJournalCursor.Result.DUPLICATE&&!state.streamFaulted(),"actual repeated clear was replayed/conflicted");
                var owner=dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.inspect((UnitEntity)mc.level.getEntity(actor.id()));if(owner==null)return null;
                modelOwnerAfterHostClear=owner.ownerGeneration();require(modelOwnerAfterHostClear==modelOwnerBeforeHostClear,"host clock clear must not destroy/replace the live model owner");
                return finish(true,"");
            }
            return null;
        }catch(Throwable failure){return finish(false,failure.toString());}
    }
    private static ReactionModelPayload baseline(long route){return actor==null?null:DELIVERIES.stream().map(Delivery::payload).filter(p->p.envelope() instanceof Baseline b&&b.header().worldRoute()==route&&b.header().actorUuid().equals(actor.uuid())).findFirst().orElse(null);}
    private static void requestActualHostClear(){
        var mc=Minecraft.getInstance();var owner=dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.inspect((UnitEntity)mc.level.getEntity(actor.id()));
        require(owner!=null,"pre-clear actual model owner missing");modelOwnerBeforeHostClear=owner.ownerGeneration();
        serialBeforeHostClear=SourceReactionClientRuntime.inspect(actor.uuid()).lastSerial();duplicateStart=DELIVERIES.size();
        pending=server(()->{var g=(UnitEntity)mc.getSingleplayerServer().overworld().getEntity(actor.uuid());
            require(g.getMovementFSM().getReactionClock()!=null,"actual host clear requires an extant reaction clock");
            g.getAttackFSM().applyExternalSpecialHurt();var batch=g.getLastSourceReactionModelBatch();
            require(batch!=null&&batch.complete()&&batch.clears().size()==1&&batch.clears().getFirst().sourceStep()==0
                    &&batch.windows().isEmpty()&&!batch.finalState().clockPresent(),"actual out-of-tick cinematic caller did not publish its clear immediately");
            return true;});next(7);
    }
    private static <T> CompletableFuture<T> server(Supplier<T> action){var f=new CompletableFuture<T>();Minecraft.getInstance().getSingleplayerServer().execute(()->{try{f.complete(action.get());}catch(Throwable failure){f.completeExceptionally(failure);}});return f;}
    private static void next(int value){stage=value;ticks=0;}
    private static void require(boolean condition,String message){if(!condition)throw new IllegalStateException(message);}
    private static Integer finish(boolean passed,String failure){
        try{
            var mc=Minecraft.getInstance();var data=new JsonObject();var gson=evidenceGson();data.addProperty("scenario",scenario);data.addProperty("passed",passed);data.addProperty("failure",failure);data.addProperty("stage",stage);data.addProperty("originalRoute",originalRoute);data.addProperty("finalRoute",SourceReactionClientRuntime.boundRoute());
            data.addProperty("sameClientLevel",mc.level==originalLevel);data.addProperty("sameClientActor",sameClientActor);data.addProperty("modelOwnerBeforeRespawn",modelOwnerBeforeRespawn);data.addProperty("modelOwnerAfterRespawn",modelOwnerAfterRespawn);
            data.addProperty("wireFormat",WIRE_FORMAT);data.add("actualClear",gson.toJsonTree(actualClear));data.addProperty("modelOwnerBeforeHostClear",modelOwnerBeforeHostClear);data.addProperty("modelOwnerAfterHostClear",modelOwnerAfterHostClear);
            data.addProperty("fullObsConsumerEnabled",false);data.addProperty("audioTimingFixed",false);data.add("actor",gson.toJsonTree(actor));data.add("deliveries",gson.toJsonTree(DELIVERIES));data.add("cursor",gson.toJsonTree(actor==null?null:SourceReactionClientRuntime.inspect(actor.uuid())));
            var root=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();var file=root.resolve(("run/"+ContentIdentity.researchPrefix()+"tests/reaction-journal-")+UUID.randomUUID()+".json");Files.createDirectories(file.getParent());Files.writeString(file,gson.toJson(data));var artifact=new JsonObject();artifact.addProperty("kind","reaction-journal-actual-network-trace");artifact.addProperty("path",root.relativize(file).toString().replace('\\','/'));artifact.addProperty("sha256",HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file))));ARTIFACTS.add(artifact);
        }catch(Exception failedArchive){passed=false;dev.capsulearena.CapsuleArena.LOGGER.error("Reaction transport evidence archive failed",failedArchive);}
        if(!passed)dev.capsulearena.CapsuleArena.LOGGER.error("Reaction journal case failed stage={} failure={}",stage,failure);cleanup();done=true;return passed?0:1;
    }
    public static void cleanup(){ReactionModelClientBridge.install(SourceReactionClientRuntime::receive);modelActorBeforeRespawn=null;}
}
