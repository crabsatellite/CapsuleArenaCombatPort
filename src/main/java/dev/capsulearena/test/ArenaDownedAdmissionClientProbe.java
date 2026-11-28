package dev.capsulearena.test;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import dev.capsulearena.ModEntities;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;

/** Test-only setup and passive pre/post observations for the existing real-key
 * recovery scene. Never writes the victim's HP, status, input or reaction clock. */
final class ArenaDownedAdmissionClientProbe {
    private record Snapshot(int raw,float hp,float shield,int stun,long request,String stage,
                            int since,int watchdog,long tick,int epoch,int hitSequence,String action,String attackState,int statusRaw) {}
    private static final class Actors {
        UnitEntity owner,caster;
        boolean invulnerable;
        GameType mode;
    }
    private final MinecraftServer server;
    private final UUID ownerId,victimId,playerId;
    private final GameType originalClientMode;
    private final Consumer<String> failure;
    private final List<JsonObject> contacts=new CopyOnWriteArrayList<>();
    private final Set<UUID> impactIds=new HashSet<>(); // server-thread only
    private final CompletableFuture<Void> inputReady=new CompletableFuture<>();
    private volatile CompletableFuture<Void> mapSetup,casterStop,cleanup;
    private volatile Snapshot baseline;
    private volatile Snapshot firstResumedAfter,firstResumedPose;
    private volatile JsonObject firstResumedContact;
    private volatile boolean normalSeen,resumed,closed;
    private volatile boolean stateOwned,serverRestored,clientRestored;
    private volatile int rejectedMelee,rejectedMap;
    private long ownerWordsBefore;
    private long lastMeleeClick = Long.MIN_VALUE;
    private Actors actors;
    private Snapshot ownerBefore,casterBefore;
    private final Consumer<EntityTickEvent.Pre> before=this::before;
    private final Consumer<EntityTickEvent.Post> after=this::after;

    ArenaDownedAdmissionClientProbe(MinecraftServer server,UUID ownerId,UUID victimId,UUID playerId,Consumer<String> failure){
        this.server=server;this.ownerId=ownerId;this.victimId=victimId;this.playerId=playerId;this.failure=failure;
        var mc=Minecraft.getInstance();
        originalClientMode=mc.player!=null&&mc.player.getUUID().equals(playerId)&&mc.gameMode!=null?mc.gameMode.getPlayerMode():null;
        NeoForge.EVENT_BUS.addListener(before);NeoForge.EVENT_BUS.addListener(after);
        server.execute(()->{
            try{
                var player=server.getPlayerList().getPlayer(playerId);
                var owner=server.overworld().getEntity(ownerId);
                if(player==null||!(owner instanceof UnitEntity g))throw new IllegalStateException("input pair disappeared");
                actors=new Actors();actors.owner=g;actors.invulnerable=g.isInvulnerable();actors.mode=player.gameMode.getGameModeForPlayer();
                if(originalClientMode==null||actors.mode!=originalClientMode)throw new IllegalStateException("original client/server player mode disagrees");
                stateOwned=true;
                // Isolate the real input driver from the added map caster's crossfire.
                g.setInvulnerable(true);player.setGameMode(GameType.SURVIVAL);inputReady.complete(null);
            }catch(Throwable error){inputReady.completeExceptionally(error);failure.accept("protection input setup: "+error);}
        });
    }

    boolean inputReady(){
        return inputReady.isDone()&&!inputReady.isCompletedExceptionally()
                &&Minecraft.getInstance().gameMode!=null&&Minecraft.getInstance().gameMode.getPlayerMode()==GameType.SURVIVAL;
    }
    private UnitEntity victim(){
        var value=server.overworld().getEntity(victimId);return value instanceof UnitEntity g?g:null;
    }
    private static Snapshot snapshot(UnitEntity g){
        return new Snapshot(g.getSourceServerHurtStateRaw(),g.getHealth(),g.getAttackFSM().getGuardSystem().getGuardHp(),
                g.getSourceMeleeStunAccumulatedRaw(),g.getMovementFSM().getReactionRequestVersion(),g.getSourceReactionStage().name(),
                g.getSourceServerHurtSinceSeconds(),g.getSourceServerHurtRecoverySequence(),g.level().getGameTime(),
                g.getSourceReactionSequence(),g.getHitReactionSequence(),g.getSourceReactionAction(),
                g.getSyncedAttackFsmState().name(),g.getCurrentSourceUnitStatus().getSourceRaw());
    }
    /** Called by the pre-existing passive victim observer, on its server thread. */
    void victimSnapshot(UnitEntity g){
        if(closed||!g.getUUID().equals(victimId))return;
        var sample=snapshot(g);
        observeFirstResumedPose(g,sample);
        if(baseline==null&&sample.raw()==2)baseline=sample;
        else if(baseline!=null&&!normalSeen&&sample.raw()==2){
            if(sample.hp()!=baseline.hp()||sample.shield()!=baseline.shield()||sample.stun()!=baseline.stun()
                    ||sample.request()!=baseline.request())failure.accept("protected victim changed HP/shield/stun/request");
        }else if(baseline!=null&&!resumed&&sample.raw()==1){
            if(sample.watchdog()!=baseline.watchdog()||sample.since()!=baseline.since())
                failure.accept("protection ended through watchdog/replacement rather than natural NORMAL");
            if(!normalSeen)normalSeen=true;
        }
    }
    private void observeFirstResumedPose(UnitEntity g,Snapshot sample){
        var first=firstResumedAfter;
        if(first!=null&&firstResumedPose==null&&sample.request()==first.request()&&sample.hitSequence()==first.hitSequence()
                &&g.getMovementFSM().getEnteredReactionRequestVersion()==first.request())firstResumedPose=sample;
    }
    private boolean actor(UnitEntity g){
        return g.getServer()==server&&(g.getUUID().equals(ownerId)||actors!=null&&g==actors.caster);
    }
    private void before(EntityTickEvent.Pre event){
        if(closed||event.getEntity().level().isClientSide||!(event.getEntity() instanceof UnitEntity g)||!actor(g))return;
        var target=victim();if(target==null)return;
        if(g.getUUID().equals(ownerId)){
            ownerBefore=snapshot(target);
            ownerWordsBefore=g.getSourceHitWordSequence();
        }else casterBefore=snapshot(target);
    }
    private void after(EntityTickEvent.Post event){
        if(closed||event.getEntity().level().isClientSide||!(event.getEntity() instanceof UnitEntity g)||!actor(g))return;
        try{
            var target=victim();if(target==null)return;
            boolean melee=g.getUUID().equals(ownerId);var prior=melee?ownerBefore:casterBefore;
            if(prior==null)return;
            int weapon=melee?41001:43003;
            var impacts=g.level().getEntitiesOfClass(ArenaProjectileEntity.class,target.getBoundingBox().inflate(8),
                    p->p.isImpactOnly()&&p.getOwner()==g&&p.getSourceWeaponId()==weapon&&p.getImpactTargetId()==target.getId());
            var freshImpacts=impacts.stream().filter(p->impactIds.add(p.getUUID())).map(p->p.getUUID().toString()).toList();
            long fresh=freshImpacts.size();
            if(fresh==0)return; // A pulse/action without this victim's contact is not rejection evidence.
            var now=snapshot(target);var row=new JsonObject();var gson=new Gson();
            row.addProperty("lane",melee?"physical-held-melee":"real-map-volume");row.addProperty("weapon",weapon);
            row.addProperty("freshAttributedImpacts",fresh);row.addProperty("owner",g.getUUID().toString());
            row.add("impactUuids",gson.toJsonTree(freshImpacts));
            row.addProperty("victim",victimId.toString());row.add("before",gson.toJsonTree(prior));row.add("after",gson.toJsonTree(now));
            if(melee){
                long words=g.getSourceHitWordSequence()-ownerWordsBefore;
                row.addProperty("newHitWords",words);
                if(prior.statusRaw()==2&&words!=0)failure.accept("a protected physical melee contact emitted a new hit word");
                if(prior.statusRaw()==1&&now.statusRaw()==2&&words==0)
                    failure.accept("the physical hit that caused knockdown lost its hit word");
            }
            if(contacts.size()>=256)throw new IllegalStateException("bounded contact observation overflow");
            contacts.add(row);
            if(baseline!=null&&prior.raw()==2){
                if(now.raw()!=2||now.hp()!=prior.hp()||now.shield()!=prior.shield()||now.stun()!=prior.stun()||now.request()!=prior.request())
                    failure.accept("actual protected "+(melee?"melee":"map")+" contact changed victim state");
                else if (prior.epoch()==baseline.epoch()) {
                    if(melee)rejectedMelee+=fresh;else rejectedMap+=fresh;
                }
            }else if(melee&&baseline!=null&&normalSeen&&prior.raw()==1&&firstResumedContact==null){
                // Latch exactly the first contact, even when it fails admission.
                // A later hit/recovery cycle must never turn that failure green.
                firstResumedContact=row;firstResumedAfter=now;
                if(now.hp()>=prior.hp()&&now.shield()>=prior.shield())
                    failure.accept("first physical melee contact after natural NORMAL changed neither HP nor shield");
                else {resumed=true;observeFirstResumedPose(target,now);}
            }
        }catch(Throwable error){failure.accept("protection passive contact observer: "+error);}
    }
    /** Explicit fixture action, not an observer or an implementation of admission. */
    void drive(){
        if(closed)return;
        var level = Minecraft.getInstance().level;
        if (baseline != null && !resumed && level != null) {
            long tick = level.getGameTime();
            if (lastMeleeClick == Long.MIN_VALUE || tick - lastMeleeClick >= 4) {
                // Held melee can finish one combo without starting the next
                // from Idle. Exercise a fresh press while the victim recovers.
                ArenaRuntimeTests.pressPrimaryAttack(2);
                lastMeleeClick = tick;
            }
        }
        if(baseline!=null&&mapSetup==null){
            var future=new CompletableFuture<Void>();mapSetup=future;
            server.execute(()->{
                try{
                    var target=victim();if(target==null||actors==null)throw new IllegalStateException("map pair disappeared");
                    var caster=ModEntities.UNIT_ENTITY.get().create(server.overworld());actors.caster=caster;
                    if(caster==null)throw new IllegalStateException("map caster factory missing");
                    caster.setUnitId("15001");caster.setNoGravity(true);caster.setInvulnerable(true);
                    Vec3 heading=actors.owner.getLookAngle().multiply(1,0,1).normalize();
                    Vec3 point=target.position().subtract(heading.scale(12));
                    caster.setPos(point.x,target.getY(),point.z);caster.setYRot(actors.owner.getYRot());caster.setXRot(0);
                    if(!server.overworld().addFreshEntity(caster)||!caster.setSourceSpForTest(30000))
                        throw new IllegalStateException("map caster or source SP admission failed");
                    caster.getAttackFSM().tryAttack(3);future.complete(null);
                }catch(Throwable error){future.completeExceptionally(error);failure.accept("protection map fixture: "+error);}
            });
        }
        if(resumed){
            ArenaRuntimeTests.releasePrimaryAttack();
            if(rejectedMelee==0||rejectedMap==0)failure.accept("natural protection ended without both actual protected contact controls");
            if(casterStop==null){
                var done=new CompletableFuture<Void>();casterStop=done;
                server.execute(()->{try{if(actors!=null&&actors.caster!=null)actors.caster.discard();done.complete(null);}
                    catch(Throwable error){done.completeExceptionally(error);failure.accept("map fixture stop: "+error);}});
            }
        }
    }
    boolean ready(){return resumed&&firstResumedPose!=null&&normalSeen&&rejectedMelee>0&&rejectedMap>0
            &&casterStop!=null&&casterStop.isDone()&&!casterStop.isCompletedExceptionally();}
    int protectedEpoch(){return baseline==null?-1:baseline.epoch();}
    boolean isFirstResumedFrame(JsonObject frame){
        var first=firstResumedAfter;var pose=firstResumedPose;
        return first!=null&&pose!=null&&frame.get("gameTick").getAsLong()>=first.tick()
                &&frame.get("hitSequence").getAsInt()==first.hitSequence()&&frame.get("epoch").getAsInt()==pose.epoch()
                &&frame.get("hp").getAsFloat()==first.hp()&&frame.get("shield").getAsFloat()==first.shield()
                &&frame.get("stage").getAsString().equals(pose.stage())&&frame.get("statusRaw").getAsInt()==pose.statusRaw()
                &&frame.get("action").getAsString().equals(pose.action())&&frame.get("attackState").getAsString().equals(pose.attackState());
    }
    boolean cleanupIncomplete(){return stateOwned||cleanup!=null&&(!cleanup.isDone()||cleanup.isCompletedExceptionally());}
    boolean restorationFailed(){return cleanup!=null&&cleanup.isCompletedExceptionally();}
    /** Called on the server thread, including the batch exception/reset path. */
    void restoreOwnedState(net.minecraft.server.level.ServerPlayer player){
        if(!stateOwned)return;
        if(!player.getUUID().equals(playerId)||actors==null||actors.mode==null)
            throw new IllegalStateException("player mode restore target disappeared");
        if(actors.caster!=null)actors.caster.discard();
        if(actors.owner==null||actors.owner.isRemoved())throw new IllegalStateException("input owner disappeared before restore");
        actors.owner.setInvulnerable(actors.invulnerable);player.setGameMode(actors.mode);
        if(actors.owner.isInvulnerable()!=actors.invulnerable||player.gameMode.getGameModeForPlayer()!=actors.mode)
            throw new IllegalStateException("fixture state restoration mismatch");
        serverRestored=true;
    }
    String restorationLeak(Minecraft mc){
        if(restorationFailed())return "downed admission fixture server restore failed";
        if(!stateOwned)return "";
        if(!serverRestored||cleanup==null||!cleanup.isDone())return "downed admission fixture server restore pending";
        if(mc.player==null||!mc.player.getUUID().equals(playerId)||mc.gameMode==null||mc.gameMode.getPlayerMode()!=originalClientMode)
            return "downed admission fixture retained changed client player mode";
        clientRestored=true;stateOwned=false;return "";
    }
    void close(){
        if(closed)return;closed=true;
        NeoForge.EVENT_BUS.unregister(before);NeoForge.EVENT_BUS.unregister(after);
        var done=new CompletableFuture<Void>();cleanup=done;
        server.execute(()->{
            try{
                var player=server.getPlayerList().getPlayer(playerId);
                if(stateOwned&&player==null)throw new IllegalStateException("player mode restore target disappeared");
                if(player!=null)restoreOwnedState(player);
                done.complete(null);
            }catch(Throwable error){done.completeExceptionally(error);failure.accept("protection fixture restore: "+error);}
        });
    }
    JsonObject report(){
        var row=new JsonObject();var gson=new Gson();row.add("baseline",gson.toJsonTree(baseline));
        row.addProperty("protectedMeleeContacts",rejectedMelee);row.addProperty("protectedMapContacts",rejectedMap);
        row.addProperty("naturalNormalObserved",normalSeen);row.addProperty("physicalMeleeDamagesAfterNormal",resumed);
        row.add("firstPostNormalContact",firstResumedContact);row.add("firstPostNormalPose",gson.toJsonTree(firstResumedPose));
        row.addProperty("originalClientMode",String.valueOf(originalClientMode));row.addProperty("modeOwner",playerId.toString());
        row.addProperty("fixtureServerRestoreCompleted",serverRestored);row.addProperty("fixtureClientModeEchoVerified",clientRestored);
        row.addProperty("fixtureRestoreCompleted",serverRestored&&clientRestored&&!cleanupIncomplete());
        row.add("actualContacts",gson.toJsonTree(contacts));
        row.addProperty("scope","real physical held-melee and real NPC map-volume contacts; passive pre/post snapshots and attributed impacts; no victim HP/status/clock writes");
        return row;
    }
}
