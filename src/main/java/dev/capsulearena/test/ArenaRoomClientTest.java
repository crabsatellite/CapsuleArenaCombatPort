package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.*;
import net.minecraft.world.level.GameType;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.battle.*;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.hud.*;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.hud.SourceUiPanel;
import dev.capsulearena.network.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Registered B -> source callbacks -> real local C2S/S2C -> mount/results/replay.
 * Opponent is a SERVER-ONLY packet-sink fixture, NOT a second connected client.
 * Real framebuffer UI checks; battle visuals/multiplayer/native parity separate. */
public final class ArenaRoomClientTest implements ArenaSourceDialogScreen.FrameObserver {
    public static final String SCENARIO="runtime_input_public_room";
    public static final String LEADER_SCENARIO="runtime_input_public_leader_room";
    public static final String GRID_SCENARIO="runtime_input_public_grid_room";
    public static final String TAG_SCENARIO="runtime_input_public_tag_room";
    public static final String PERSONAL_SCENARIO="runtime_input_public_personal_room";
    public static final String AI_SCENARIO="runtime_input_public_ai_practice";
    private static int practiceDifficulty() {
        int defaultDifficulty = Boolean.getBoolean("capsulearena.tests.roomUseStockEasy") ? 0 : 1;
        return Integer.getInteger("capsulearena.tests.roomAiDifficulty", defaultDifficulty);
    }
    private static String practiceScriptPath() {
        String difficulty = switch (practiceDifficulty()) {
            case 0 -> "easy";
            case 1 -> "medium";
            case 2 -> "hard";
            default -> throw new IllegalArgumentException("Invalid client room test difficulty");
        };
        return System.getProperty("capsulearena.ai.script." + difficulty, "");
    }
    public static boolean handles(String id){return List.of(SCENARIO,LEADER_SCENARIO,GRID_SCENARIO,TAG_SCENARIO,PERSONAL_SCENARIO,AI_SCENARIO).contains(id);}
    private static int mode=1;
    private static boolean personal;
    private static String scenario=SCENARIO;
    private static final ArenaRoomClientTest OBSERVER=new ArenaRoomClientTest();
    private static final List<JsonObject> CAPTURES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static final Map<String,List<JsonObject>> CASE_ARTIFACTS=new LinkedHashMap<>();
    private static ArenaSourceDialogScreen screen;
    private static NativeImage before;
    private static Path output;
    private static int stage,ticks,failures,oldWidth,oldHeight,oldScale,loadoutStep;
    private static boolean saved,captureRequested,restoring,done;
    private static GameType oldType;
    private static net.minecraft.server.level.ServerPlayer guest;
    private static CompletableFuture<Void> setup,opponent,combat,restore;
    private static CompletableFuture<Boolean> scoreFence;
    private static double aiInitialHealth;
    private static int aiExpectedStars, aiExpectedOpponentStars;
    private static net.minecraft.world.phys.Vec3 aiInitialPosition;
    private static boolean aiContactFinished;
    private static boolean hazardBotStaged, hazardActorsReady;
    private static boolean aiMovementFinished;
    private static CompletableFuture<Void> aiItemDamage;
    private static int aiItemActor;
    private static CompletableFuture<Void> aiLoadoutSetup;
    private static int aiLoadoutActor;
    private static boolean aiLoadoutObserved;
    private static CompletableFuture<Boolean> mapWarpRequest;
    private static boolean mapWarpAccepted;
    private static ArenaRoomTransportProbe transportProbe;
    private static ArenaRoomHazardProbe hazardProbe;
    private static ArenaRoomSpaceProbe spaceProbe;
    private static CompletableFuture<Void> hazardStage;
    private static int aiDifficultyStep;
    private static JsonArray trace=new JsonArray();
    public static void resetForBatch() {
        cleanup();CAPTURES.clear();ARTIFACTS.clear();stage=ticks=failures=loadoutStep=0;guest=null;
        saved=captureRequested=restoring=done=false;oldType=null;setup=opponent=combat=restore=null;scoreFence=null;trace=new JsonArray();
        aiInitialPosition=null;aiInitialHealth=0;aiExpectedStars=aiExpectedOpponentStars=0;aiContactFinished=aiMovementFinished=false;aiDifficultyStep=0;
        hazardBotStaged=hazardActorsReady=false;
        aiItemDamage=null;aiItemActor=-1;
        aiLoadoutSetup=null;aiLoadoutActor=-1;aiLoadoutObserved=false;mapWarpRequest=null;mapWarpAccepted=false;
        scenario=System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,SCENARIO);
        personal=scenario.equals(PERSONAL_SCENARIO);
        mode=switch(scenario){case LEADER_SCENARIO->9;case GRID_SCENARIO->6;case TAG_SCENARIO->7;case AI_SCENARIO->11;default->1;};
        transportProbe=mode==11 && Boolean.getBoolean("capsulearena.tests.roomCheckMapTransport") ? new ArenaRoomTransportProbe() : null;
        hazardProbe=mode==11 && Boolean.getBoolean("capsulearena.tests.roomCheckMapHazards") ? new ArenaRoomHazardProbe() : null;
        hazardStage=null;
        spaceProbe=mode==11 && Boolean.getBoolean("capsulearena.tests.roomCheckMapSpace") ? new ArenaRoomSpaceProbe() : null;
    }
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static List<JsonObject> artifacts(String id){return CASE_ARTIFACTS.getOrDefault(id,List.of());}
    public static Integer tick() {
        var mc=Minecraft.getInstance();if(done)return failures;
        try {
            boolean checkHardItem = practiceDifficulty() == 2 && Boolean.getBoolean("capsulearena.tests.roomCheckHardItem");
            boolean checkLoadout = Boolean.getBoolean("capsulearena.tests.roomCheckAiLoadout");
            boolean checkMapWarp = Boolean.getBoolean("capsulearena.tests.roomCheckMapWarp");
            int stageTimeout = mode == 11 && stage == 9 && (practiceDifficulty() == 0 || checkHardItem || checkLoadout || checkMapWarp || transportProbe!=null || hazardProbe!=null || spaceProbe!=null) ? 600 : 180;
            if (++ticks > stageTimeout) throw new IllegalStateException("room stage timeout " + stage);
            if(!saved) {
                if(mc.screen!=null || mc.getOverlay()!=null)return null;
                saved=true;oldWidth=mc.getWindow().getScreenWidth();oldHeight=mc.getWindow().getScreenHeight();oldScale=mc.options.guiScale().get();
                output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/public-")+(personal?"personal":"raw"+mode)+"-room-"+UUID.randomUUID());Files.createDirectories(output);
                setup=server(() -> {
                    var p=pilot();
                    oldType=p.gameMode.getGameModeForPlayer();
                    p.setGameMode(GameType.CREATIVE);
                    if(transportProbe!=null)transportProbe.prepare(p);
                    if(hazardProbe!=null)hazardProbe.prepare(p);
                    if(spaceProbe!=null)spaceProbe.prepare(p);
                });return null;
            }
            if(restoring) {
                if(restore!=null && restore.isDone()){restore.join();
                    if(mc.screen==null && mc.player.getVehicle()==null && mc.getWindow().getScreenWidth()==oldWidth
                            && mc.getWindow().getScreenHeight()==oldHeight && mc.options.guiScale().get()==oldScale)return finish(true);
                }return null;
            }
            switch(stage) {
                case 0 -> {if(!setup.isDone())return null;setup.join();
                    int key=ClientSetup.ROOM_KEY.getKey().getValue();
                    ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_RELEASE);next();}
                case 1 -> {if(!(mc.screen instanceof ArenaRoomSetupScreen))return null;arrange(1280,720,2);
                    for(int i=0;i<(personal?SourceRoomRoster.supportedModes().size():SourceRoomRoster.supportedModes().indexOf(mode));i++)click("ModRightBtn");
                    record("registered-B-opened-source-room-settings; selected raw"+mode+" via original button release callbacks");next();}
                case 2 -> {if(!capture(1))return null;click("SettingOkBtn");next();}
                case 3 -> {if(!(mc.screen instanceof ArenaRoomScreen s) || s.snapshot().phase()!=0)return null;
                    if(s.snapshot().mode()!=mode || s.snapshot().roomType()!=(personal?1:2))throw new IllegalStateException("public create mode/type identity lost");
                    arrange(1280,960,3);record("actual-create-C2S-S2C-room-authority raw"+mode);next();}
                case 4 -> {if(!capture(2))return null;click("UnitChangeBtn");next();}
                case 5 -> {if(!(mc.screen instanceof ArenaRoomCatalogScreen))return null;arrange(1600,720,3);next();}
                case 6 -> {if(!capture(3))return null;click("UnitIcon0");next();}
                case 7 -> {
                    if(SourceRoomRoster.deckMode(mode)) {
                        if(ArenaRoomClient.waiting())return null;
                        if(loadoutStep==0 && mc.screen instanceof ArenaRoomScreen){key(org.lwjgl.glfw.GLFW.GLFW_KEY_2);loadoutStep++;return null;}
                        if(loadoutStep==1 && mc.screen instanceof ArenaRoomCatalogScreen s){
                            if(s.bankSlot()!=1)throw new IllegalStateException("actualKeyboard2 picked wrong bank "+s.bankSlot());
                            record("append bank intent: slot="+s.bankSlot()+" unit="+s.catalog().visibleNodes().get(1).entry().unitId());click("UnitIcon1");loadoutStep++;return null;}
                        if(loadoutStep==2 && mc.screen instanceof ArenaRoomScreen s){
                            var seat=s.snapshot().seats().stream().filter(v->v.pilot().equals(mc.player.getUUID())).findFirst().orElseThrow();
                            record("append bank reply: status="+s.snapshot().status()+" revision="+s.snapshot().revision()+" banks="+seat.banks());
                            if(s.snapshot().status()!=0 || seat.banks().size()!=2)throw new IllegalStateException("append bank first causal reply: status="+s.snapshot().status()+" banks="+seat.banks());
                            key(org.lwjgl.glfw.GLFW.GLFW_KEY_S);loadoutStep++;return null;}
                        if(loadoutStep==3 && mc.screen instanceof ArenaRoomShipScreen){arrange(1280,960,3);loadoutStep++;return null;}
                        if(loadoutStep==4){if(!capture(4))return null;click("UnitIcon0");loadoutStep++;return null;}
                        if(loadoutStep==5 && mc.screen instanceof ArenaRoomScreen s) {
                            var seat=s.snapshot().seats().stream().filter(v->v.pilot().equals(mc.player.getUUID())).findFirst().orElseThrow();
                            if(seat.banks().size()!=2 || seat.shipId()!=270001)throw new IllegalStateException("actual ordered deck/ship S2C missing: status="+s.snapshot().status()+" banks="+seat.banks()+" ship="+seat.shipId());
                            record("actualKeyboard2/S and source callbacks -> ordered two banks/selected0096 ship realC2S/S2C");
                        }else return null;
                    }
                    if(!(mc.screen instanceof ArenaRoomScreen))return null;arrange(1600,720,3);record("source-catalog-release-selected-lobby-seat-not-sandbox-spawn");next();
                }
                case 8 -> {
                    int difficultyEdges = switch (practiceDifficulty()) {
                        case 0 -> 2;
                        case 1 -> 3;
                        case 2 -> 1;
                        default -> throw new IllegalArgumentException("Invalid client room test difficulty");
                    };
                    if (mode == 11 && aiDifficultyStep < difficultyEdges) {
                        if (ArenaRoomClient.waiting() || !(mc.screen instanceof ArenaRoomScreen room)) return null;
                        int expected = switch(aiDifficultyStep) {case 0->1;case 1->2;default->0;};
                        if (room.snapshot().aiDifficulty() != expected)
                            throw new IllegalStateException("difficulty reply was not authoritative");
                        record("room AI difficulty="+room.snapshot().aiDifficulty()+" before registered D edge");
                        key(org.lwjgl.glfw.GLFW.GLFW_KEY_D);aiDifficultyStep++;return null;
                    }
                    if (mode == 11 && aiDifficultyStep == difficultyEdges) {
                        if (ArenaRoomClient.waiting() || !(mc.screen instanceof ArenaRoomScreen room)) return null;
                        if (room.snapshot().aiDifficulty() != practiceDifficulty())
                            throw new IllegalStateException("final difficulty reply missing");
                        record("confirmed raw11 difficulty "+room.snapshot().aiDifficulty());
                        aiDifficultyStep++;
                        if (screen != room) arrange(1600,720,3);
                    }
                    if(!capture(4))return null;
                    if(mode==11) {
                        if(!(mc.screen instanceof ArenaRoomScreen s) || s.snapshot().seats().size()!=1)return null;
                        record("solo raw11 source StartBtn; no guest packet sink or second process");click("StartBtn");next();break;
                    }
                    if(opponent==null) {opponent=server(() -> {
                        var p=pilot();var profile=new com.mojang.authlib.GameProfile(UUID.randomUUID(),"arena_room_fixture");
                        guest=new net.minecraft.server.level.ServerPlayer(p.getServer(),p.serverLevel(),profile,net.minecraft.server.level.ClientInformation.createDefault());
                        ArenaRoomFixturePilots.register(guest);
                        guest.setGameMode(GameType.CREATIVE);guest.moveTo(p.getX()+6,p.getY(),p.getZ(),0,0);
                        var open=act(p,null,RoomActionPayload.Action.OPEN,0,0);
                        var joined=act(guest,open,RoomActionPayload.Action.JOIN,0,personal?0:2);
                        if(joined.status()!=0)throw new IllegalStateException("fixture join "+joined.status());
                        if(SourceRoomRoster.deckMode(mode)) {
                            joined=act(guest,joined,RoomActionPayload.Action.SELECT_BANK,10005,1);
                            joined=act(guest,joined,RoomActionPayload.Action.SELECT_SHIP,270001,0);
                        }
                        var ready=act(guest,joined,RoomActionPayload.Action.READY,1,0);
                        if(ready.status()!=0)throw new IllegalStateException("fixture ready "+ready.status());
                    });return null;}
                    if(!opponent.isDone())return null;opponent.join();
                    if(!(mc.screen instanceof ArenaRoomScreen s) || s.snapshot().seats().size()!=2 || s.snapshot().seats().stream().noneMatch(RoomSnapshotPayload.Seat::ready))return null;
                    screen=s;click("StartBtn");next();
                }
                case 9 -> {
                    if(!(mc.player.getVehicle() instanceof UnitEntity) || mc.screen!=null)return null;
                    if(mode==9 && !((UnitEntity)mc.player.getVehicle()).isSourceLeader())return null;
                    if(ticks<5)return null;
                    if(mode==11) {
                        if(spaceProbe!=null && !spaceProbe.verified()){
                            if(opponent==null){opponent=server(()->spaceProbe.stageBot(pilot()));return null;}
                            if(!opponent.isDone())return null;
                            opponent.join();
                            if(!spaceProbe.observe(mc))return null;
                            aiInitialHealth=spaceProbe.initialHealth();
                            aiMovementFinished=true;
                            combat=opponent;
                            record("client observed authored terrain flags and normal airborne pursuit updates");
                            return null;
                        }
                        if(hazardProbe!=null && !hazardProbe.verified()) {
                            if (!hazardBotStaged) {
                                if (scoreFence==null) {
                                    if (!hazardProbe.captureClientPresentation(mc)) return null;
                                    scoreFence=serverReady(()->hazardProbe.stageBot(pilot()));
                                    return null;
                                }
                                if (!scoreFence.isDone()) return null;
                                hazardBotStaged=scoreFence.join();
                                scoreFence=null;
                                return null;
                            }
                            if (hazardProbe.waitingToRemoveSupport() || scoreFence!=null) {
                                if (scoreFence==null) {
                                    scoreFence=serverReady(() -> hazardProbe.removeSupportWhenGrounded(pilot()));
                                    return null;
                                }
                                if (!scoreFence.isDone()) return null;
                                scoreFence.join();
                                scoreFence=null;
                                return null;
                            }
                            if (hazardProbe.observe(mc)) {
                                hazardStage = null;
                                record("client observed the bound map hazard outcome");
                            }
                            return null;
                        }
                        if (hazardProbe != null && !hazardProbe.pilotVerified()) {
                            var unit = (UnitEntity) mc.player.getVehicle();
                            if (hazardStage == null) {
                                if (!hazardProbe.capturePilotPresentation(unit)) return null;
                                hazardStage = server(() -> hazardProbe.stagePilot(pilot()));
                                return null;
                            }
                            if (!hazardStage.isDone()) return null;
                            hazardStage.join();
                            if (hazardProbe.waitingToStageCinematicHazard()) {
                                if (hazardProbe.pilotCinematicActive(unit))
                                    hazardStage=server(() -> hazardProbe.placePilotInVolume(pilot()));
                                return null;
                            }
                            if (hazardProbe.observePilot(unit)) record("the mounted pilot received the map defeat presentation and respawned");
                            return null;
                        }
                        if(transportProbe!=null && !transportProbe.verified()){
                            if(opponent==null){opponent=server(()->transportProbe.stageOpponent(pilot()));return null;}
                            if(!opponent.isDone())return null;
                            opponent.join();
                            if(!transportProbe.observe(mc))return null;
                            aiInitialHealth=transportProbe.initialHealth();
                            aiMovementFinished=true;
                            combat=opponent;
                            record("external room bot crossed the authored launch corridor; client received intermediate positions and grounded pursuit resumed");
                            return null;
                        }
                        if (hazardProbe!=null && !hazardActorsReady) {
                            if (scoreFence==null) {
                                scoreFence=serverReady(() -> {
                                    var player=pilot();
                                    var room=(SourceAiMatchController)SourceRoomService.matchFor(player);
                                    var bot=room.practiceBots().getFirst();
                                    return player.getVehicle() instanceof UnitEntity mounted
                                            && mounted.isAlive() && !mounted.isSourceRespawning()
                                            && bot.isAlive() && !bot.isSourceRespawning();
                                });
                                return null;
                            }
                            if (!scoreFence.isDone()) return null;
                            hazardActorsReady=scoreFence.join();
                            scoreFence=null;
                            return null;
                        }
                        if(opponent==null) {
                            opponent=server(() -> {
                                var p=pilot();var ai=(SourceAiMatchController)SourceRoomService.matchFor(p);
                                var a=(UnitEntity)p.getVehicle();var b=ai.practiceBots().getFirst();
                                if(!b.isPracticeBot() || b.isVehicle() || ai.session().roomModeRaw()!=11 || !ai.acceptsCombatTarget(b,a))throw new IllegalStateException("raw11 owned bot authority missing");
                                record("room selected AI unit: "+b.getUnitId());
                                String configured=practiceScriptPath();
                                if(!configured.isBlank()){
                                    var observed=ai.observeAi(b);
                                    if(!ai.usesScriptAi()||observed==null||ai.hasAiDecisionFault(b))
                                        throw new IllegalStateException("declared external script did not own the actual room bot");
                                    record("external AI program ran in the room: "+observed.policy()+" "+observed.policySha256());
                                }
                                aiInitialHealth=a.getHealth();
                                // The stock role retains the route and aim state chosen at room spawn.
                                if (practiceDifficulty() != 0) b.teleportTo(a.getX()+80,a.getY(),a.getZ());
                                aiInitialPosition=b.position();
                            });return null;
                        }
                        if(!opponent.isDone())return null;opponent.join();
                        if(!aiMovementFinished && scoreFence==null) {
                            scoreFence=serverReady(() -> {
                                var ai=(SourceAiMatchController)SourceRoomService.matchFor(pilot());
                                var b=ai.practiceBots().getFirst();
                                var attack=b.getAttackFSM().getCurrentState();
                                boolean sourceTracking=ai.usesScriptAi() && attack==dev.capsulearena.combat.AttackState.MELEE_TRACKING
                                        && b.getAttackFSM().getMeleeTargetId()==pilot().getVehicle().getId();
                                return b.position().distanceToSqr(aiInitialPosition)>1
                                        && (b.getMovementInputSnapshot().isMoving() || sourceTracking);
                            });return null;
                        }
                        if(!aiMovementFinished) {
                            if(!scoreFence.isDone())return null;
                            if(!scoreFence.join()){scoreFence=null;return null;}
                        }
                        if(combat==null) {
                            combat=server(() -> {var a=(UnitEntity)pilot().getVehicle();var b=((SourceAiMatchController)SourceRoomService.matchFor(pilot())).practiceBots().getFirst();
                                if (practiceDifficulty() != 0) {
                                    b.teleportTo(a.getX()+12,a.getY(),a.getZ());
                                    b.getMovementFSM().zeroVelocity();
                                    b.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                                }
                                b.getAttackFSM().getGuardSystem().restoreCapacity(0);
                            });aiMovementFinished=true;scoreFence=null;record("owned raw11 bot naturally integrated per-form source movement; no manual FSM ticks");return null;
                        }
                        if(!combat.isDone())return null;combat.join();
                        if(!aiContactFinished) {
                            if(scoreFence==null){scoreFence=serverReady(() -> {var a=(UnitEntity)pilot().getVehicle();var ai=(SourceAiMatchController)SourceRoomService.matchFor(pilot());var b=ai.practiceBots().getFirst();
                                if(ai.usesScriptAi() && ai.hasAiDecisionFault(b)) throw new IllegalStateException("external AI faulted during the live room");
                                return a.getHealth()<aiInitialHealth && a.getLastHitWeaponId()>0 && b.getWeaponSoundSequence()>0;});return null;}
                            if(!scoreFence.isDone())return null;if(!scoreFence.join()){scoreFence=null;return null;}
                            if(checkLoadout && !aiLoadoutObserved) {
                                if(aiLoadoutSetup==null) {
                                    aiLoadoutSetup=server(()->{
                                        var room=(SourceAiMatchController)SourceRoomService.matchFor(pilot());
                                        var bot=room.practiceBots().getFirst();
                                        aiLoadoutActor=bot.getId();
                                        var view=room.observeAiLoadout(bot);
                                        int level=practiceDifficulty()==2?13:12;
                                        if(view==null || view.level()!=level)
                                            throw new IllegalStateException("exported room loadout level missing");
                                        if(practiceDifficulty()==2) {
                                            if(view.part()!=75002 || view.minimumSp()!=20_000)
                                                throw new IllegalStateException("exported Hard weapon-role preset differs");
                                            bot.setHealth(bot.getMaxHealth()*.4f);
                                            bot.setSourceSpForTest(19_999);
                                            if(bot.getSourceEquipmentSkillId()!=0)
                                                throw new IllegalStateException("Hard part applied before its SP boundary");
                                            bot.setSourceSpForTest(20_000);
                                        } else if(view.part()!=0 || view.admittedPart()!=0) {
                                            throw new IllegalStateException("Medium must use the no-part loadout");
                                        }
                                    });
                                    return null;
                                }
                                if(!aiLoadoutSetup.isDone())return null;
                                aiLoadoutSetup.join();
                                if(!(mc.level.getEntity(aiLoadoutActor) instanceof UnitEntity equippedBot))return null;
                                if(practiceDifficulty()==2 && (equippedBot.getSourceSp()<20_000
                                        || equippedBot.getSourceEquipmentSkillId()!=75002 || equippedBot.getSourceBoostMaximum()<=150))return null;
                                if(practiceDifficulty()==1 && equippedBot.getSourceEquipmentSkillId()!=0)
                                    throw new IllegalStateException("Medium client received an unexpected equipped part");
                                aiLoadoutObserved=true;
                                record(practiceDifficulty()==2
                                        ?"Hard imported level 13; source HP and SP admitted the part and client received its boost effect"
                                        :"Medium imported level 12; client received the bot without an optional part");
                            }
                            if(checkHardItem) {
                                if(aiItemDamage==null) {
                                    aiItemDamage=server(()->{
                                        var pilot=pilot();
                                        var attacker=(UnitEntity)pilot.getVehicle();
                                        var ai=(SourceAiMatchController)SourceRoomService.matchFor(pilot);
                                        var bot=ai.practiceBots().getFirst();
                                        aiItemActor=bot.getId();
                                        float before=bot.getHealth();
                                        attacker.applySourceProjectileHit(bot,41001);
                                        if(bot.getHealth()>=before)throw new IllegalStateException("Hard item test did not deliver melee HP damage");
                                        record("confirmed melee HP loss for the Hard item probe");
                                    });
                                    return null;
                                }
                                if(!aiItemDamage.isDone())return null;
                                aiItemDamage.join();
                                if(!(mc.level.getEntity(aiItemActor) instanceof UnitEntity itemBot)
                                        || itemBot.getSourceCombatItemApplicationSequence()<1)return null;
                                if(itemBot.getSourceCombatItemId()!=51002 || itemBot.getSourceCombatItemRemain()!=1
                                        || itemBot.getLastSourceCombatItemTargetId()!=itemBot.getId()
                                        || itemBot.getLastSourceCombatItemWarpSlot()<0)
                                    throw new IllegalStateException("unexpected Hard item replication");
                                record("Hard normal damage receiver triggered a self-warp; client received consumed inventory and warp slot");
                            }
                            record("natural MC bot source AttackFSM/contact/HP/audio cue observed; not injected damage");
                            combat=server(() -> {
                                var a=(UnitEntity)pilot().getVehicle();
                                var ai=(SourceAiMatchController)SourceRoomService.matchFor(pilot());
                                var b=ai.practiceBots().getFirst();
                                aiExpectedStars=ai.session().teamStars(1)
                                        +dev.capsulearena.battle.SourceRoomUnitBanks.bank(b.getUnitId()).starByteRaw();
                                b.setHealth(.04f);a.applySourceProjectileHit(b,41002);if(b.isAlive())throw new IllegalStateException("fixture accepted source hit missing");
                            });aiContactFinished=true;scoreFence=null;return null;
                        }
                        if(scoreFence==null){scoreFence=serverReady(() -> ((SourceAiMatchSession)SourceRoomService.matchFor(pilot()).session()).teamStars(1)==aiExpectedStars);return null;}
                        if(!scoreFence.isDone())return null;if(!scoreFence.join()){scoreFence=null;return null;}
                        if(((UnitEntity)mc.player.getVehicle()).getLastHitWeaponId()<=0) return null;
                        if(checkMapWarp) {
                            if(!mapWarpAccepted) {
                                if(mapWarpRequest==null) {
                                    mapWarpRequest=serverReady(()->{
                                        var p=pilot();
                                        var actor=(UnitEntity)p.getVehicle();
                                        if(actor.getAttackFSM().getCurrentState()!=dev.capsulearena.combat.AttackState.IDLE
                                                || actor.isSourceReactionMovementLocked())return false;
                                        var placement=SourceRoomService.matchFor(p).mapStartsFor(actor);
                                        if(placement==null)throw new IllegalStateException("public room did not bind the imported map");
                                        var point=placement.destination(5).position();
                                        p.serverLevel().getChunkAt(net.minecraft.core.BlockPos.containing(point));
                                        dev.capsulearena.combat.SourceCombatItemWarpRuntime.seedSessionForTest(p.getUUID(),1);
                                        if(!actor.setSourceCombatItem(51002,1) || !actor.tryUseSourceCombatItem())
                                            throw new IllegalStateException("mounted pilot item request refused in neutral");
                                        return true;
                                    });
                                    return null;
                                }
                                if(!mapWarpRequest.isDone())return null;
                                mapWarpAccepted=mapWarpRequest.join();
                                mapWarpRequest=null;
                                if(!mapWarpAccepted)return null;
                            }
                            double expectedX=36.271795654296875,expectedZ=-5.087750625610352;
                            var moved=(UnitEntity)mc.player.getVehicle();
                            if(moved.getLastSourceCombatItemWarpSlot()!=5 || moved.getSourceCombatItemRemain()!=0
                                    || Math.hypot(moved.getX()-expectedX,moved.getZ()-expectedZ)>.3
                                    || Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot()-90.94737f))>1
                                    || Math.abs(net.minecraft.util.Mth.wrapDegrees(moved.getYRot()-90.94737f))>1)return null;
                            var view=dev.capsulearena.client.camera.ArenaCameraController.lastViewObservation();
                            if(view==null || !view.ownerUuid().equals(moved.getUUID().toString())
                                    || Math.abs(net.minecraft.util.Mth.wrapDegrees((float)Math.toDegrees(view.sourceYaw())-90.94737f))>1)return null;
                            record("public room original map slot 5 moved the rider and reset mounted camera yaw");
                        }
                        record("actual S2C local mounted actor reports natural bot hit; raw11 signed team-star post-world fence "+aiExpectedStars);
                        combat=server(() -> {
                            var session=(SourceAiMatchSession)SourceRoomService.matchFor(pilot()).session();
                            aiExpectedOpponentStars=session.teamStars(2);
                            session.tick(session.deadlineTick()+20);
                        });
                        record("actual-public-start-and-replicated-pilot-mount raw11; explicit-clock-advance");next();break;
                    }
                    if(combat==null){combat=server(() -> {
                        var p=pilot();var a=(UnitEntity)p.getVehicle();var b=(UnitEntity)guest.getVehicle();
                        if(a==null || b==null || !a.isSourceMatchCombatActive())throw new IllegalStateException("public mount/activation missing");
                        if(personal && (!(SourceRoomService.matchFor(p) instanceof SourcePersonalMatchController)
                                || a.isAlliedTo(b) || a.getSourceMatchTeamRaw()!=0 || b.getSourceMatchTeamRaw()!=0))throw new IllegalStateException("personal factory/FFA alias");
                        a.setNoGravity(true);b.setNoGravity(true);
                        if(mode==9 && (!(SourceRoomService.matchFor(p).session() instanceof SourceLeaderMatchSession)
                                || !a.isSourceLeader() || !b.isSourceLeader()))throw new IllegalStateException("natural public raw9 marks missing");
                        if(mode==6 && (!(SourceRoomService.matchFor(p) instanceof SourceGridMatchController grid) || grid.session().stock(p.getUUID()).banks().size()!=2)
                                || mode==7 && (!(SourceRoomService.matchFor(p) instanceof SourceTagMatchController tag) || tag.session().stock(p.getUUID()).banks().size()!=2))throw new IllegalStateException("public mode/deck factory alias");
                        b.getAttackFSM().getGuardSystem().restoreCapacity(0);b.setHealth(.04f);a.applySourceProjectileHit(b,41002);
                        if(b.isAlive() || b.getLastHitWeaponId()!=41002)throw new IllegalStateException("source beam fixture contact missing");
                    });return null;}
                    if(!combat.isDone())return null;combat.join();
                    if(scoreFence==null){scoreFence=serverReady(() -> {var session=SourceRoomService.matchFor(pilot()).session();
                        int stars=personal?((SourcePersonalMatchSession)session).score(pilot().getUUID()).starsRaw()
                                :switch(mode){case 9->((SourceLeaderMatchSession)session).teamStars(1);case 6->((SourceGridMatchSession)session).teamCreditedStars(1);case 7->((SourceTagMatchSession)session).teamCreditedStars(1);default->((SourceTimeMatchSession)session).teamStars(1);};
                        // execute() may drain both callbacks inside one server
                        // tick. Await the real post-world death consumer before
                        // reading score; never manufacture it by ticking kernel.
                        return stars==(mode==9?15:3);
                    });return null;}
                    if(!scoreFence.isDone())return null;if(!scoreFence.join()){scoreFence=null;return null;}
                    combat=server(() -> {var session=SourceRoomService.matchFor(pilot()).session();session.tick(session.deadlineTick()+20);});
                    if(personal)record("personal type1 distinct-pilot-enemies, actual contact creator score observed at post-world fence");
                    record("natural post-world source-score fence before result clock advance");record("actual-public-start-and-replicated-pilot-mount raw"+mode+"; server-only-opponent-source-hit; "+(mode==9?"natural3s marks and15stars; ":"")+"explicit-clock-advance");next();
                }
                case 10 -> {if(!combat.isDone())return null;combat.join();
                    if(!(mc.screen instanceof ArenaRoomScreen s) || s.snapshot().phase()!=3)return null;
                    if(personal) {
                        var own=s.snapshot().seats().stream().filter(v->v.pilot().equals(mc.player.getUUID())).findFirst().orElseThrow();
                        var other=s.snapshot().seats().stream().filter(v->!v.pilot().equals(mc.player.getUUID())).findFirst().orElseThrow();
                        if(s.snapshot().roomType()!=1 || s.snapshot().winner()!=0 || own.stars()!=3 || own.kills()!=1 || own.deaths()!=0 || own.rank()!=1
                                || other.deaths()!=1 || other.rank()!=2 || other.stars()!=0 || s.snapshot().stars1()!=0 || s.snapshot().stars2()!=0)throw new IllegalStateException("personal creator/rank results mismatch");
                        record("personal creator3stars/1kill and victim1death -> ranks1/2 S2C; no fabricated team winner");
                    } else {
                        int expectedWinner=1;
                        if (mode==11) {
                            int comparison=Integer.compare(aiExpectedStars,aiExpectedOpponentStars);
                            expectedWinner=comparison>0 ? 1 : comparison<0 ? 2 : 0;
                            if (s.snapshot().stars2()!=aiExpectedOpponentStars)
                                throw new IllegalStateException("AI opponent result score mismatch");
                        }
                        if (s.snapshot().mode()!=mode || s.snapshot().winner()!=expectedWinner
                                || s.snapshot().stars1()!=expectedResultStock())
                            throw new IllegalStateException("result authority/score mismatch");
                    }
                    arrange(1600,720,3);next();}
                case 11 -> {
                    if(mc.screen!=screen)throw new IllegalStateException("periodic result snapshot recreated identical source canvas");
                    if(ticks==1)press("StartBtn");
                    if(!"StartBtn".equals(screen.panel().pressed()))throw new IllegalStateException("periodic snapshot lost held source button");
                    // Cross at least one periodic20-tick S2C refresh with the
                    // original button physically held in the Screen callback.
                    if(ticks<25 || !capture(5))return null;
                    record("periodic20-tick result S2C retained actual Screen, pressed source StartBtn and framebuffer observer");
                    release("StartBtn");next();}
                case 12 -> {if(!(mc.screen instanceof ArenaRoomScreen s) || s.snapshot().phase()!=0 || mc.player.getVehicle()!=null)return null;
                    arrange(1280,720,2);record("source-results-replay-C2S-cleared-owned-round");next();}
                case 13 -> {if(!capture(6))return null;screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE,0,0);next();}
                case 14 -> {if(mc.screen!=null || ArenaRoomClient.waiting())return null;record("explicit-public-leave-ack");cleanup();}
            }
            return null;
        }catch(Throwable t){failures++;record("failure: "+t);CapsuleArena.LOGGER.error("[ArenaRoomClientTest] stage={}",stage,t);if(restoring)return finish(false);cleanup();return null;}
    }
    private static boolean capture(int count) {
        if(CAPTURES.size()<count){if(ticks>=4)captureRequested=true;return false;}
        if(!CAPTURES.get(count-1).get("passed").getAsBoolean())throw new IllegalStateException("room framebuffer failed "+count);return true;
    }
    private static int expectedResultStock(){
        if(mode==11)return aiExpectedStars;
        if(mode==7){var p=Minecraft.getInstance().player.getUUID();var seat=ArenaRoomClient.current().seats().stream().filter(s->s.pilot().equals(p)).findFirst().orElseThrow();
            int stars=0;for(int id:seat.banks())stars=(stars+SourceRoomUnitBanks.bank(Integer.toString(id)).starByteRaw())&255;return stars;}
        return mode==9?15:mode==6?80:3;
    }
    private static void key(int code){ArenaKeyboardFixture.key(code,org.lwjgl.glfw.GLFW.GLFW_PRESS);ArenaKeyboardFixture.key(code,org.lwjgl.glfw.GLFW.GLFW_RELEASE);}
    private static CompletableFuture<Void> server(Runnable action) {
        var f=new CompletableFuture<Void>();Minecraft.getInstance().getSingleplayerServer().execute(() -> {try{action.run();f.complete(null);}catch(Throwable t){f.completeExceptionally(t);}});return f;
    }
    private static CompletableFuture<Boolean> serverReady(java.util.function.BooleanSupplier action) {
        var f=new CompletableFuture<Boolean>();Minecraft.getInstance().getSingleplayerServer().execute(()->{try{f.complete(action.getAsBoolean());}catch(Throwable t){f.completeExceptionally(t);}});return f;
    }
    private static net.minecraft.server.level.ServerPlayer pilot() {
        var mc=Minecraft.getInstance();return mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
    }
    private static RoomSnapshotPayload act(net.minecraft.server.level.ServerPlayer p,RoomSnapshotPayload s,RoomActionPayload.Action a,int v,int team) {
        p.tickCount+=3;return SourceRoomService.handle(p,new RoomActionPayload(UUID.randomUUID(),s==null?RoomActionPayload.NONE:s.room(),s==null?0:s.revision(),a,v,team));
    }
    private static void next(){stage++;ticks=0;captureRequested=false;}
    private static void arrange(int w,int h,int scale) {
        var mc=Minecraft.getInstance();screen=(ArenaSourceDialogScreen)mc.screen;mc.options.guiScale().set(scale);mc.getWindow().setWindowed(w,h);mc.resizeDisplay();screen.setFrameObserver(OBSERVER);
    }
    private static void click(String name) {
        press(name);release(name);
    }
    private static double[] buttonCenter(String name) {
        var mc=Minecraft.getInstance();screen=(ArenaSourceDialogScreen)mc.screen;var w=screen.panel().dialog().widget(name);var r=screen.panel().dialog().root();
        var v=SourceUiPanel.fit(mc.getWindow().getWidth()/mc.getWindow().getGuiScale(),mc.getWindow().getHeight()/mc.getWindow().getGuiScale());
        double x=(v.x()+(r.x()+w.x()+w.width()/2.0)*v.scale())*mc.getWindow().getGuiScaledWidth()/v.width();
        double y=(v.y()+(r.y()+w.y()+w.height()/2.0)*v.scale())*mc.getWindow().getGuiScaledHeight()/v.height();
        return new double[]{x,y};
    }
    private static void press(String name) {
        var at=buttonCenter(name);screen.mouseMoved(at[0],at[1]);
        if(!screen.mouseClicked(at[0],at[1],0))throw new IllegalStateException("source room press not consumed "+name);
    }
    private static void release(String name) {
        var at=buttonCenter(name);
        if(!screen.mouseReleased(at[0],at[1],0))throw new IllegalStateException("source room release not consumed "+name);
    }
    @Override public void beforeDraw(ArenaSourceDialogScreen s) {
        if(captureRequested && s==screen && before==null)before=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
    }
    @Override public void afterDraw(ArenaSourceDialogScreen s) {
        if(before==null || s!=screen)return;captureRequested=false;var start=before;before=null;
        try(start;var after=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            var result=ArenaSourceUiClientTest.compareFramebuffers(start,after,s);result.addProperty("stage",stage);
            result.addProperty("sourceDialog",s.panel().dialog().id());Path a=output.resolve(CAPTURES.size()+"-before.png"),b=output.resolve(CAPTURES.size()+"-after.png");
            start.writeToFile(a);after.writeToFile(b);result.add("before",artifact(a));result.add("after",artifact(b));CAPTURES.add(result);
            CapsuleArena.LOGGER.info("[ArenaRoomClientTest] stage={} framebuffer passed={}",stage,result.get("passed"));
        }catch(Throwable t){var failure=new JsonObject();failure.addProperty("passed",false);failure.addProperty("error",t.toString());CAPTURES.add(failure);}
    }
    public static void cleanup() {
        var mc=Minecraft.getInstance();if(mc.screen instanceof ArenaRoomScreen || mc.screen instanceof ArenaRoomSetupScreen || mc.screen instanceof ArenaRoomCatalogScreen || mc.screen instanceof ArenaRoomShipScreen)mc.setScreen(null);
        if(screen!=null)screen.setFrameObserver(null);if(before!=null){before.close();before=null;}captureRequested=false;ArenaRoomClient.reset();
        if(saved && !restoring) {
            restoring=true;ticks=0;mc.options.guiScale().set(oldScale);mc.getWindow().setWindowed(oldWidth,oldHeight);mc.resizeDisplay();
            var fixture=transportProbe;
            var hazard=hazardProbe;
            var space=spaceProbe;
            restore=server(() -> {var p=pilot();SourceRoomService.forget(p);
                if(guest!=null){SourceRoomService.forget(guest);guest.stopRiding();ArenaRoomFixturePilots.unregister(guest);guest=null;}
                if(fixture!=null)fixture.restore(p);
                if(hazard!=null)hazard.restore(p);
                if(space!=null)space.restore(p);
                if(oldType!=null)p.setGameMode(oldType);
            });
        }
    }
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath();}
    private static void record(String text){trace.add(text);}
    private static JsonObject artifact(Path path)throws Exception {
        var a=new JsonObject();a.addProperty("path",root().relativize(path).toString().replace('\\','/'));
        a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));return a;
    }
    private static JsonObject runtimeArtifact(String path)throws Exception {
        var a=new JsonObject();a.addProperty("resource",path);
        try(var input=dev.capsulearena.content.PrivateContentStreams.open(path)){
            if(input==null)throw new java.io.IOException("Missing active room resource "+path);
            a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.readAllBytes())));
        }
        return a;
    }

    private static void recordRuntimeContent(JsonArray inputs,JsonObject receipt)throws Exception {
        String engine="assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/";
        for(String path:List.of("units/10001.json","room-adapter.json","source-ui.json","catalog-ui.json"))
            inputs.add(runtimeArtifact(engine+path));
        if(mode==11 && !practiceScriptPath().isBlank()) {
            receipt.addProperty("practiceAiDifficulty",practiceDifficulty());
            Path pack=Path.of(practiceScriptPath()).resolve("pack.json").toRealPath();
            var selected=new JsonObject();selected.addProperty("file",pack.toString());
            selected.addProperty("sha256",dev.combatcontent.protocol.FolderPack.sha256(Files.readAllBytes(pack)));
            receipt.add("scriptPack",selected);
        }
        var packs=dev.capsulearena.content.ContentPacks.get();
        List<Path> folders;
        if(packs!=null) {
            receipt.addProperty("contentManifestFingerprint",packs.manifestFingerprint());
            folders=packs.resources();
        } else {
            Path original=dev.capsulearena.content.OriginalContentRoot.get();
            folders=List.of(original==null?root().resolve("content/original"):original);
        }
        String textures="assets/"+ContentIdentity.namespace()+"/textures/"+ContentIdentity.root()+"/";
        var textureNames=new java.util.TreeSet<String>();
        for(var folder:folders)for(String dir:List.of("room-ui","catalog-ui","source-ui")) {
            var selected=folder.resolve(textures+dir);
            if(!Files.isDirectory(selected))continue;
            try(var files=Files.list(selected)){
                for(var file:files.filter(Files::isRegularFile).toList())
                    textureNames.add(textures+dir+"/"+file.getFileName());
            }
        }
        if(textureNames.isEmpty())throw new java.io.IOException("Room receipt observed no active UI texture files");
        for(String name:textureNames)inputs.add(runtimeArtifact(name));
    }
    private static int finish(boolean clean) {
        done=true;if(!clean)failures++;
        try {
            var r=new JsonObject();r.addProperty("schemaVersion",1);r.addProperty("scenario",scenario);r.addProperty("roomModeRaw",mode);r.addProperty("roomTypeRaw",personal?1:2);r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            r.addProperty("inputScope","actual-KeyboardHandler-B-and-source-Screen-callbacks-real-local-C2S-S2C-no-hardware");
            r.addProperty("opponentScope",mode==11?"owned-MC-practice-bot-natural-source-FSM-not-native-NPC-AI-or-connected-client":"server-only-packet-sink-fixture-not-connected-client-or-multiplayer-proof");
            r.addProperty("clockScope","authoritative-kernel-deadline-advance-not-natural-180s-client-duration");
            r.addProperty("claimStatus","MC-raw"+mode+"-room-local-input-UI-mount-result-replay-only");r.addProperty("originalParityPassed",false);r.addProperty("allModesPlaytestPassed",false);
            r.addProperty("captureCount",CAPTURES.size());r.addProperty("cleanupPassed",clean);
            r.addProperty("passed",failures==0 && clean && CAPTURES.size()==6 && stage==14);r.add("trace",trace);
            if(transportProbe!=null)r.add("mapTransport",transportProbe.evidence());
            if(hazardProbe!=null)r.add("mapHazard",hazardProbe.evidence());
            if(spaceProbe!=null)r.add("mapSpace",spaceProbe.evidence());
            var captures=new JsonArray();CAPTURES.forEach(captures::add);r.add("captures",captures);
            var inputs=new JsonArray();
            if(transportProbe!=null)inputs.add(artifact(root().resolve("src/main/java/dev/capsulearena/test/ArenaRoomTransportProbe.java")));
            if(hazardProbe!=null)inputs.add(artifact(root().resolve("src/main/java/dev/capsulearena/test/ArenaRoomHazardProbe.java")));
            if(spaceProbe!=null)inputs.add(artifact(root().resolve("src/main/java/dev/capsulearena/test/ArenaRoomSpaceProbe.java")));
            for(String dir:List.of("src/main/java/dev/capsulearena/battle","src/main/java/dev/capsulearena/network","src/main/java/dev/capsulearena/client/hud"))
                try(var files=Files.list(root().resolve(dir))){for(var path:files.filter(p -> p.toString().endsWith(".java")).sorted().toList())inputs.add(artifact(path));}
            for(String p:List.of("src/main/java/dev/capsulearena/test/ArenaRoomClientTest.java","src/main/java/dev/capsulearena/test/ArenaSourceUiClientTest.java",
                    "src/main/java/dev/capsulearena/test/ArenaBareMetalBatchSession.java","src/main/java/dev/capsulearena/client/ClientSetup.java",
                    "src/main/java/dev/capsulearena/test/ArenaRoomFixturePilots.java","src/main/java/dev/capsulearena/mixin/PlayerListTestAccessor.java",
                    "src/main/resources/capsulearena.mixins.json","src/main/java/dev/capsulearena/data/UnitRegistry.java",
                    "src/main/java/dev/capsulearena/hud/SourceUnitCatalog.java","src/main/java/dev/capsulearena/hud/SourceCatalogPanel.java",
                    "src/main/java/dev/capsulearena/hud/SourceRoomPanel.java","src/main/java/dev/capsulearena/hud/SourceUiLibrary.java","src/main/java/dev/capsulearena/hud/SourceUiPanel.java",
                    "src/main/java/dev/capsulearena/entity/UnitEntity.java"))inputs.add(artifact(root().resolve(p)));
            recordRuntimeContent(inputs,r);
            r.add("inputs",inputs);Path sealed=output.resolve("receipt.json");Files.writeString(sealed,new GsonBuilder().setPrettyPrinting().create().toJson(r)+"\n",StandardCharsets.UTF_8);
            ARTIFACTS.add(artifact(sealed));r.add("sealedReceipt",artifact(sealed));
            Files.createDirectories(root().resolve(ContentIdentity.researchPrefix()+"map"));
            Files.writeString(root().resolve(personal?(ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"personal-room-client.json"):switch(mode){case 11->(ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"ai-room-client.json");case 9->(ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"leader-room-client.json");case 6->(ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"grid-room-client.json");case 7->(ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"tag-room-client.json");default->(ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"room-client.json");}),new GsonBuilder().setPrettyPrinting().create().toJson(r)+"\n",StandardCharsets.UTF_8);
            if(!r.get("passed").getAsBoolean() && failures==0)failures++;
        }catch(Throwable t){failures++;CapsuleArena.LOGGER.error("[ArenaRoomClientTest] sealing failed",t);}
        CASE_ARTIFACTS.put(scenario,List.copyOf(ARTIFACTS));return failures;
    }
}
