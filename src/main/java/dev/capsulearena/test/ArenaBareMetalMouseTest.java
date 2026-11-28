package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalTestControlPayload;
import org.lwjgl.glfw.GLFW;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Deterministic time/raw counts through actual MouseHandler, player and renderer; no OS control. */
public final class ArenaBareMetalMouseTest {
    public static final String KEYBOARD_SCENARIO="runtime_input_keyboard_camera";
    private static final JsonObject REFERENCE_ROOT=load();
    private static final JsonArray REFERENCES=REFERENCE_ROOT.getAsJsonArray("references");
    private static final JsonArray KEYBOARD_REFERENCES=REFERENCE_ROOT.getAsJsonArray("keyboardReferences");
    private static boolean keyboardOnly,keyboardPurePending,keyboardPureChecked;
    private static InputConstants.Key[] savedCameraKeys;
    private static int phase,stage,stageTicks,step,previousVehicle=-1,failures,observed;
    private static int expectedGeneration;
    private static long framesBefore,callsBefore;
    private static long headingDrawsBefore;
    private static int headingReferences;
    private static boolean optionsSaved,finished,oldSmooth,oldInvert;
    private static boolean platformRequested;
    private static double oldSensitivity,maxPositionError,maxDirectionError;
    private static LockCameraReference lockCamera;
    private static volatile double returnGroundY=Double.NaN;
    private ArenaBareMetalMouseTest() {}
    public static void resetForScenario(String scenario) {
        releaseKeys();restoreCameraBindings();
        keyboardOnly=KEYBOARD_SCENARIO.equals(scenario);
        keyboardPurePending=keyboardPureChecked=false;
        phase=stage=stageTicks=step=failures=observed=0;previousVehicle=-1;
        optionsSaved=finished=platformRequested=false;
        maxPositionError=maxDirectionError=0;returnGroundY=Double.NaN;
        headingReferences=0;
    }
    public static Integer tick() {
        Minecraft mc=Minecraft.getInstance();
        if(mc.player==null || mc.level==null || mc.getSingleplayerServer()==null)return null;
        if(++stageTicks>320)return fail("stage timeout phase="+phase+" stage="+stage);
        if(!optionsSaved) {
            oldSensitivity=mc.options.sensitivity().get();oldInvert=mc.options.invertYMouse().get();oldSmooth=mc.options.smoothCamera;optionsSaved=true;
        }
        try {
            Integer result = switch(stage) {
                case 0 -> prepare();
                case 1 -> waitForSource();
                case 2 -> waitForMode();
                case 3 -> inject();
                case 4 -> observe();
                case 5 -> exitPilot();
                case 6 -> checkOnFoot();
                case 7 -> waitForGroundReturn();
                default -> finish();
            };
            // This test runs before the camera's three source steps in ClientTick.Post.
            if (lockCamera != null && result == null) lockCamera.advance();
            return result;
        } catch(Exception e) {return fail(e.toString());}
    }
    private static Integer prepare() {
        Minecraft mc=Minecraft.getInstance();releaseKeys();
        lockCamera = null;
        platformRequested=false;
        var previous=current();previousVehicle=previous==null?-1:previous.getId();
        if(keyboardOnly && savedCameraKeys==null) {
            var keys=cameraKeys();savedCameraKeys=new InputConstants.Key[keys.length];
            int[] fixtureKeys={GLFW.GLFW_KEY_UP,GLFW.GLFW_KEY_DOWN,GLFW.GLFW_KEY_LEFT,GLFW.GLFW_KEY_RIGHT};
            for(int i=0;i<keys.length;i++) {
                savedCameraKeys[i]=keys[i].getKey();keys[i].setKey(InputConstants.Type.KEYSYM.getOrCreate(fixtureKeys[i]));
            }
            KeyMapping.resetMapping();
        }
        ArenaMouseInputController.beginDeterministicTest(selectedProfile());
        var request=new BareMetalTestControlPayload(phase==1||phase==4?"10005":"10022");
        expectedGeneration=request.generation();PacketDistributor.sendToServer(request);
        next(1);return null;
    }
    private static Integer waitForSource() {
        Minecraft mc=Minecraft.getInstance();UnitEntity g=current();
        if(g==null || g.getTestFixtureGeneration()!=expectedGeneration || !g.hasAppliedUnitDefinition() || stageTicks<20)return null;
        if(stageTicks%40==0)CapsuleArena.LOGGER.info("[ArenaBareMetalMouseTest] fixture generation={} position={} ground={} platform={}",
                g.getTestFixtureGeneration(),g.position(),g.onGround(),platformRequested);
        if(!platformRequested) {
            platformRequested=true;
            var expectedId=g.getUUID();var playerId=mc.player.getUUID();
            mc.getSingleplayerServer().execute(()->{
                var player=mc.getSingleplayerServer().getPlayerList().getPlayer(playerId);
                if(player!=null && player.getVehicle() instanceof UnitEntity server && server.getUUID().equals(expectedId)) {
                    // Native reference uses an empty scene. One support block high
                    // above terrain leaves the orbit's full pitch window unobstructed.
                    server.level().setBlock(new net.minecraft.core.BlockPos(0,63,0),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
                    server.setPos(0.5,64,0.5);server.setDeltaMovement(Vec3.ZERO);server.setOnGround(true);
                    // Local riders own prediction; an ordinary entity teleport
                    // update is insufficient. Use vanilla's vehicle correction packet.
                    player.connection.send(new net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket(server));
                }
            });
            return null;
        }
        if(Math.abs(g.getY()-64.0)>1e-5 || !g.onGround())return null;
        mc.player.setYRot(0);mc.player.setXRot(0);g.setYRot(0);g.setXRot(0);
        if(phase==1||phase==4)KeyMapping.click(mc.options.keyHotbarSlots[2].getKey());
        next(2);return null;
    }
    private static Integer waitForMode() {
        Minecraft mc=Minecraft.getInstance();UnitEntity g=current();if(g==null)return null;
        if(phase==1||phase==4) {
            if(g.getWeaponSlot()!=2)return null;
            ArenaKeyboardFixture.scope(true);
            if(g.getSyncedAttackFsmState()!=AttackState.SNIPING)return null;
        }
        if(stageTicks<20)return null;
        mc.player.setYRot(0);mc.player.setXRot(0);g.setYRot(0);g.setXRot(0);
        mc.player.yRotO = g.yRotO = 0;
        mc.player.xRotO = g.xRotO = 0;
        if (phase == 3 || phase == 4) {
            // Establish an empty, unfiltered view before issuing the lock edge.
            // This matches the native probe's starting CUnit angles.
            lockCamera = new LockCameraReference();
            mc.options.keyUse.setDown(true);
        }
        mc.options.sensitivity().set(0.0);mc.options.invertYMouse().set(true);mc.options.smoothCamera=true;
        step=0;next(3);return null;
    }
    private static Integer inject() {
        Minecraft mc=Minecraft.getInstance();JsonObject row=row();
        var beforeHeading=UnitMeshRenderer.lastRenderedHeading(current());
        headingDrawsBefore=beforeHeading==null?0:beforeHeading.drawSequence();
        if(keyboardOnly) {
            int mask=keyboardPureChecked?row.get("actionMask").getAsInt():1<<24;
            for(int i=0;i<cameraKeys().length;i++)
                ArenaKeyboardFixture.key(cameraKeys()[i].getKey().getValue(),(mask&(1<<(21+i)))!=0?GLFW.GLFW_PRESS:GLFW.GLFW_RELEASE);
            if(ClientSetup.cameraActionMask()!=mask)return fail("actual keyPress -> KeyMapping camera mask mismatch");
            if(!keyboardPureChecked) {
                ((SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(0,0,1.0f/60.0f);
                float raw=(float)(20.0/(18*30.0+150.0));
                float expected=(float)((double)raw*(double)0.6f);
                if(Float.floatToRawIntBits(ArenaMouseInputController.rates().yawRate())!=Float.floatToRawIntBits(expected)
                        || !ArenaMouseInputController.ownsOrientation(current()))return fail("zero-mouse keyboard-only input did not own actual orientation");
                keyboardPurePending=true;framesBefore=ArenaCameraController.appliedFrames();next(4);return null;
            }
        }
        if(phase==3 && step==32)mc.options.keyUse.setDown(false);
        if(step==16)mc.options.sensitivity().set(1.0);
        callsBefore=ArenaMouseInputController.consumerCalls();
        ((SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(row.get("dx").getAsInt(),row.get("dy").getAsInt(),1.0f/60.0f);
        if(ArenaMouseInputController.consumerCalls()!=callsBefore+1)return fail("actual MouseHandler consumer was not entered");
        compareBits(row,"yawRateBits",ArenaMouseInputController.rates().yawRate());
        compareBits(row,"pitchRateBits",ArenaMouseInputController.rates().pitchRate());
        if(!keyboardOnly) {
            compareBits(row,"yawBits",ArenaMouseInputController.yaw());
            compareBits(row,"pitchBits",ArenaMouseInputController.pitch());
        }
        if (lockCamera != null) lockCamera.command(row, phase == 4 || step < 32);
        framesBefore=ArenaCameraController.appliedFrames();next(4);return null;
    }
    private static Integer observe() {
        Minecraft mc=Minecraft.getInstance();UnitEntity g=current();
        if(g==null || ArenaCameraController.appliedFrames()<=framesBefore)return null;
        var camera=mc.gameRenderer.getMainCamera();JsonObject row=row();
        Vec3 expected,expectedDirection;
        if(keyboardOnly) {
            // Independent analytic orbit check, not SourceOrbitCamera.pose.
            double yaw=ArenaMouseInputController.yaw(),pitch=ArenaMouseInputController.pitch();
            // Native 00493F30 converts distance -230 with 1.08695650100708
            // and stores the product as float -250, independently of height.
            double radial=230*Math.sin(pitch)-250*Math.cos(pitch);
            double nativeX=radial*Math.sin(yaw),nativeZ=radial*Math.cos(yaw);
            double nativeY=230*Math.cos(pitch)+250*Math.sin(pitch);
            expected=g.position().add(-nativeX/40,nativeY/40,nativeZ/40);
            expectedDirection=new Vec3(nativeX,115-nativeY,-nativeZ).normalize();
        } else if (lockCamera != null) {
            var view = ArenaCameraController.lastViewObservation();
            if (view == null || !view.ownerUuid().equals(g.getStringUUID())) return null;
            var angles = lockCamera.at(view.partial());
            double yawError = Math.abs(LockCameraReference.delta(angles.yaw(), view.sourceYaw()));
            double pitchError = Math.abs(angles.pitch() - view.sourcePitch());
            if (phase == 3 && (step == 0 || step == 32 || step == 38) || phase == 4 && step == 0) {
                ArenaEvidenceCapture.still("mouse-lock-camera-" + phase + "-" + step);
                CapsuleArena.LOGGER.info("[Arena mouse lock view] case={} step={} held={} resumeUpdates={} yaw={} pitch={} yawError={} pitchError={}",
                        phase, step, lockCamera.held, lockCamera.resume, view.sourceYaw(), view.sourcePitch(), yawError, pitchError);
            }
            if (yawError > 2e-6 || pitchError > 2e-6)
                return fail("camera lock orbit diverged case="+phase+" step="+step+" yawError="+yawError+" pitchError="+pitchError);
            // Reproject the probe's 230/-230/115 native camera triple with the
            // expected filtered angles. Do not call the production pose code.
            double radial = 230 * Math.sin(angles.pitch()) - 250 * Math.cos(angles.pitch());
            double x = -radial * Math.sin(angles.yaw()), z = radial * Math.cos(angles.yaw());
            double y = 230 * Math.cos(angles.pitch()) + 250 * Math.sin(angles.pitch());
            expected = g.position().add(x / 40, y / 40, z / 40);
            expectedDirection = new Vec3(-x, 115 - y, -z).normalize();
        } else {
            JsonArray offset=row.getAsJsonArray("cameraOffset"),direction=row.getAsJsonArray("cameraDirection");
            expected=g.position().add(-offset.get(0).getAsDouble()/40.0,offset.get(1).getAsDouble()/40.0,offset.get(2).getAsDouble()/40.0);
            expectedDirection=new Vec3(-direction.get(0).getAsDouble(),direction.get(1).getAsDouble(),direction.get(2).getAsDouble());
        }
        Vec3 actualDirection=new Vec3(camera.getLookVector());
        double positionError=camera.getPosition().distanceTo(expected),directionError=actualDirection.distanceTo(expectedDirection);
        maxPositionError=Math.max(maxPositionError,positionError);maxDirectionError=Math.max(maxDirectionError,directionError);
        if(positionError>1e-5 || directionError>2e-6)return fail("actual camera mismatch phase="+phase+" step="+step+" position="+positionError+" direction="+directionError);
        if(keyboardOnly) {
            var heading=UnitMeshRenderer.lastRenderedHeading(g);
            if(heading==null || heading.drawSequence()<=headingDrawsBefore)return null;
            double headingError=Math.abs(net.minecraft.util.Mth.wrapDegrees(
                    heading.drawn()-(float)Math.toDegrees(ArenaMouseInputController.yaw())));
            if(!heading.sourceMouseOwned() || heading.sourceInputUpdate()!=ArenaMouseInputController.nativeUpdates()
                    || headingError>0.0001)return fail("actual source body/camera heading mismatch step="+step+" error="+headingError+" probe="+heading);
            CapsuleArena.LOGGER.info("[Arena source body heading] sample={} inputUpdate={} drawSequence={} sourceOwned=true headingError={}",
                    headingReferences++,heading.sourceInputUpdate(),heading.drawSequence(),headingError);
        }
        if(keyboardPurePending) {
            CapsuleArena.LOGGER.info("[Arena keyboard camera pure] mouseX=0 mouseY=0 action=24 orientationOwned=true positionError={} directionError={}",positionError,directionError);
            releaseKeys();verifySameFrameRiderIdentity(g);
            mc.player.setYRot(0);mc.player.setXRot(0);g.setYRot(0);g.setXRot(0);
            ArenaMouseInputController.beginDeterministicTest(selectedProfile());
            keyboardPurePending=false;keyboardPureChecked=true;next(3);return null;
        }
        observed++;
        if(keyboardOnly)
            CapsuleArena.LOGGER.info("[Arena keyboard camera reference] step={} actionMask={} yawRateBits={} pitchRateBits={} positionError={} directionError={}",
                    step,row.get("actionMask").getAsInt(),Integer.toHexString(Float.floatToRawIntBits(ArenaMouseInputController.rates().yawRate())),
                    Integer.toHexString(Float.floatToRawIntBits(ArenaMouseInputController.rates().pitchRate())),positionError,directionError);
        else CapsuleArena.LOGGER.info("[Arena mouse render reference] case={} step={} positionError={} directionError={}",phase,step,positionError,directionError);
        if(++step<64)next(3);
        else if(!keyboardOnly && ++phase<5)next(0);
        else {releaseKeys();KeyMapping.set(ClientSetup.DISMOUNT_KEY.getKey(),true);next(5);}
        return null;
    }
    /** Exercise the render-time gap synchronously, before another mouse/tick
     * callback can reset the owner. The temporary mount is never world-added. */
    private static void verifySameFrameRiderIdentity(UnitEntity original) {
        Minecraft mc=Minecraft.getInstance();var player=mc.player;
        var temporary=dev.capsulearena.ModEntities.UNIT_ENTITY.get().create(mc.level);
        if(temporary==null)throw new IllegalStateException("temporary mount factory unavailable");
        float beforeYaw=player.getYRot(),beforePitch=player.getXRot();
        try {
            if(!ArenaMouseInputController.ownsBodyHeading(original))
                throw new IllegalStateException("identity fixture did not retain a source heading owner");
            player.stopRiding();
            if(Float.floatToIntBits(beforeYaw)!=Float.floatToIntBits(player.getYRot())
                    || Float.floatToIntBits(beforePitch)!=Float.floatToIntBits(player.getXRot()))
                throw new IllegalStateException("detach changed pose and masked the rider identity regression");
            if(ArenaMouseInputController.ownsOrientation(original) || ArenaMouseInputController.ownsBodyHeading(original)
                    || ArenaMouseInputController.ownsOrientation(null))
                throw new IllegalStateException("detached old mount retained source orientation before the next mouse call");
            if(!player.startRiding(temporary,true))throw new IllegalStateException("temporary client mount failed");
            if(ArenaMouseInputController.ownsOrientation(original) || ArenaMouseInputController.ownsOrientation(temporary))
                throw new IllegalStateException("switch inherited old owner without new input");
            var input=(SourceMouseTestAccess)(Object)mc.mouseHandler;
            input.capsulearena$injectMouseMotion(0,0,0);
            verifyZeroMotionRebase(temporary,player.getYRot());
            input.capsulearena$injectMouseMotion(8,0,1.0f/60.0f);
            if(!ArenaMouseInputController.ownsOrientation(temporary) || ArenaMouseInputController.ownsOrientation(original))
                throw new IllegalStateException("new mount did not exclusively acquire fresh input");
            if(!player.startRiding(original,true))throw new IllegalStateException("original client mount restoration failed");
            if(ArenaMouseInputController.ownsOrientation(original) || ArenaMouseInputController.ownsOrientation(temporary))
                throw new IllegalStateException("return inherited a different mount's source heading");
            input.capsulearena$injectMouseMotion(0,0,0);
            verifyZeroMotionRebase(original,player.getYRot());
            CapsuleArena.LOGGER.info("[Arena source rider identity] detachedRejected=true switchedRejected=true switchedRebased=true returnRejected=true returnRebased=true unchangedPose=true");
        } finally {
            if(player.getVehicle()!=original && !player.startRiding(original,true))
                throw new IllegalStateException("identity fixture could not restore its original mount");
            temporary.discard();
            player.setYRot(beforeYaw);player.setXRot(beforePitch);
        }
    }
    private static void verifyZeroMotionRebase(UnitEntity mount,float playerYaw) {
        if(ArenaMouseInputController.ownsOrientation(mount)
                || !ArenaMouseInputController.rates().equals(dev.capsulearena.client.camera.SourceCameraInputKernel.State.ZERO)
                || Float.floatToIntBits(ArenaMouseInputController.yaw())!=Float.floatToIntBits((float)Math.toRadians(playerYaw)))
            throw new IllegalStateException("mount transition retained orientation/inertia instead of a zero-motion rebase");
    }
    private static Integer exitPilot() {
        if(current()!=null)return null;
        KeyMapping.set(ClientSetup.DISMOUNT_KEY.getKey(),false);next(6);return null;
    }
    private static Integer checkOnFoot() {
        Minecraft mc=Minecraft.getInstance();mc.options.smoothCamera=false;mc.options.sensitivity().set(0.25);mc.options.invertYMouse().set(false);
        mc.player.setYRot(0);mc.player.setXRot(0);
        long before=ArenaMouseInputController.nativeUpdates();
        ((SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(10,-4,1.0f/60.0f);
        double sensitivity=0.25*0.6f+0.2f;double factor=sensitivity*sensitivity*sensitivity*8.0*0.15;
        if(Math.abs(mc.player.getYRot()-10*factor)>1e-5 || Math.abs(mc.player.getXRot()+4*factor)>1e-5
                || ArenaMouseInputController.nativeUpdates()!=before)return fail("on-foot vanilla mouse behavior was not preserved");
        var playerId=mc.player.getUUID();
        mc.getSingleplayerServer().execute(()->{
            var player=mc.getSingleplayerServer().getPlayerList().getPlayer(playerId);
            if(player==null)return;
            var level=player.serverLevel();
            if(level.getBlockState(new net.minecraft.core.BlockPos(0,63,0)).is(net.minecraft.world.level.block.Blocks.STONE))
                level.setBlock(new net.minecraft.core.BlockPos(0,63,0),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),3);
            returnGroundY=level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING,2,2);
            player.connection.teleport(2.5,returnGroundY,2.5,0,0);
        });
        next(7);return null;
    }
    private static Integer waitForGroundReturn() {
        var player=Minecraft.getInstance().player;
        if(!Double.isFinite(returnGroundY) || player==null
                || player.position().distanceToSqr(new Vec3(2.5,returnGroundY,2.5))>1e-5)return null;
        next(8);return finish();
    }
    private static JsonObject row() {return (keyboardOnly?KEYBOARD_REFERENCES.get(step):REFERENCES.get(phase*64+step)).getAsJsonObject();}

    /**
     * 493F30 reads the CUnit angles, but applies the 0.1 coefficient while
     * camera lock is set or the 30-update release counter is nonzero after
     * decrement. The old native probe sets DEB/DCF for the input routine and
     * leaves the separate camera lock mode unset. Keep its exact command
     * bits and independently project the source lock window onto host draws.
     */
    private static final class LockCameraReference {
        private record Angles(double yaw, double pitch) {}
        private Angles command = new Angles(0, -0.39269909262657166);
        private final Angles[] history = {command, command, command, command};
        private boolean held, nextHeld = true;
        private int resume;

        void command(JsonObject row, boolean down) {
            command = new Angles(angle(row, "yawBits"), angle(row, "pitchBits"));
            nextHeld = down;
        }

        void advance() {
            if (held != nextHeld) resume = nextHeld ? 0 : 30;
            held = nextHeld;
            history[0] = history[3];
            for (int step = 1; step <= 3; step++) {
                if (resume > 0) resume--;
                history[step] = held || resume > 0 ? interpolate(history[step - 1], command, 0.1) : command;
            }
        }

        Angles at(float partial) {
            double source = Math.clamp(partial, 0, 1) * 3.0;
            int lower = Math.min(2, (int)source);
            return interpolate(history[lower], history[lower + 1], source - lower);
        }

        private static Angles interpolate(Angles from, Angles to, double fraction) {
            return new Angles(from.yaw() + delta(from.yaw(), to.yaw()) * fraction,
                    from.pitch() + (to.pitch() - from.pitch()) * fraction);
        }

        private static double delta(double from, double to) {
            return Math.IEEEremainder(to - from, 2 * Math.PI);
        }

        private static float angle(JsonObject row, String key) {
            return Float.intBitsToFloat(Integer.parseUnsignedInt(row.get(key).getAsString(), 16));
        }
    }
    private static SourceMouseProfile selectedProfile() {return keyboardOnly?new SourceMouseProfile(3,18,false,false):new SourceMouseProfile(10,50,phase==2,false);}
    private static KeyMapping[] cameraKeys() {return new KeyMapping[]{ClientSetup.CAMERA_UP_KEY,ClientSetup.CAMERA_DOWN_KEY,ClientSetup.CAMERA_LEFT_KEY,ClientSetup.CAMERA_RIGHT_KEY};}
    private static void restoreCameraBindings() {
        if(savedCameraKeys==null)return;
        var keys=cameraKeys();for(int i=0;i<keys.length;i++)keys[i].setKey(savedCameraKeys[i]);
        KeyMapping.resetMapping();savedCameraKeys=null;
    }
    private static void compareBits(JsonObject row,String key,float actual) {
        if(Float.floatToRawIntBits(actual)!=Integer.parseUnsignedInt(row.get(key).getAsString(),16))
            throw new IllegalStateException(key+" phase="+phase+" step="+step+" actual="+Integer.toHexString(Float.floatToRawIntBits(actual))+" expected="+row.get(key));
    }
    private static UnitEntity current() {var player=Minecraft.getInstance().player;return player!=null && player.getVehicle() instanceof UnitEntity g?g:null;}
    private static void releaseKeys() {
        for(var key:cameraKeys()) {
            if(savedCameraKeys!=null)ArenaKeyboardFixture.key(key.getKey().getValue(),GLFW.GLFW_RELEASE);
            key.setDown(false);
        }
        Minecraft.getInstance().options.keyUse.setDown(false);
        ArenaKeyboardFixture.scope(false);KeyMapping.set(ClientSetup.DISMOUNT_KEY.getKey(),false);
    }
    private static void next(int value) {stage=value;stageTicks=0;}
    private static Integer fail(String message) {failures++;CapsuleArena.LOGGER.error("[ArenaBareMetalMouseTest] {}",message);return finish();}
    private static Integer finish() {
        if(!finished) {
            finished=true;releaseKeys();Minecraft mc=Minecraft.getInstance();
            restoreCameraBindings();
            if(optionsSaved){mc.options.sensitivity().set(oldSensitivity);mc.options.invertYMouse().set(oldInvert);mc.options.smoothCamera=oldSmooth;}
            ArenaMouseInputController.endDeterministicTest();
            if(failures==0 && keyboardOnly)CapsuleArena.LOGGER.info("[ArenaBareMetalMouseTest] PASS actual keyPress -> KeyMapping -> native camera input -> renderer keyboardReferences={} pureKeyboard={} bindingsRestored=true onFootRestored=true maxPositionError={} maxDirectionError={} sourcePhysicalDefaults=open",
                    observed,keyboardPureChecked,maxPositionError,maxDirectionError);
            else if(failures==0)CapsuleArena.LOGGER.info("[ArenaBareMetalMouseTest] PASS actual MouseHandler -> native input/rotation -> renderer references={} maxPositionError={} maxDirectionError={} onFootRestored=true scope=deterministic-consumer-not-OS-device-or-pixel-parity",
                    observed,maxPositionError,maxDirectionError);
        }
        return failures;
    }
    private static JsonObject load() {
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/mouse_reference.json"))) {
            if(stream==null)throw new IllegalStateException("missing native mouse references");
            return JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
        }catch(Exception e){throw new IllegalStateException(e);}
    }
}
