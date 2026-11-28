package dev.capsulearena.client;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceInputRoutingContractTest {
    @Test void everyCombatFixtureBranchIsAdmittedBeforeArrangement() throws Exception {
        String network = Files.readString(Path.of("src/main/java/dev/capsulearena/network/ArenaNetwork.java"));
        String handler = network.substring(network.indexOf("private static void handleBareMetalCombatFixture("));
        int admissionEnd = handler.indexOf("return;");
        String admission = handler.substring(0, admissionEnd);
        var matcher = java.util.regex.Pattern.compile("payload\\.fixture\\(\\)\\.equals\\(\"([^\"]+)\"\\)")
                .matcher(handler.substring(admissionEnd));
        while (matcher.find()) assertTrue(admission.contains(matcher.group()),
                "Fixture arrangement is unreachable: " + matcher.group(1));
        assertTrue(admission.contains("payload.fixture().equals(\"pilot_input_pair\")"));
    }
    @Test void pilotChangeResendsBothSnapshotsWithoutDroppingFreshRawScopeEdges() throws Exception {
        String client=Files.readString(Path.of("src/main/java/dev/capsulearena/client/ClientSetup.java"));
        String scope=Files.readString(Path.of("src/main/java/dev/capsulearena/client/camera/ArenaSniperKeyInput.java"));
        assertTrue(client.contains("player == pilotInputPlayer && owner == pilotInputOwner"));
        assertTrue(client.indexOf("synchronizePilotInputOwner(mc.player, currentPilotOwner)")
                < client.indexOf("if (mc.player == null) return"));
        assertTrue(client.contains("if (pilotChanged || hasCameraRay || combatControlChanged || primaryAttackHeld)"));
        assertTrue(client.contains("if (pilotChanged || lastJumpGaugeFrame == null || movementInput.jumpEdge"));
        String reset=client.split("private static void resetPilotInputHistory\\(\\)",2)[1].split("\\n    }",2)[0];
        assertFalse(reset.contains("setDown"));
        assertTrue(client.contains("ArenaSniperKeyInput.retainPendingFor(player, owner)"));
        assertTrue(scope.contains("if(pendingOwner!=owner || pendingPlayer!=player)clearPending()"));
        assertTrue(scope.contains("pendingPlayer==Minecraft.getInstance().player"));
        assertTrue(scope.contains("if(edgePlayer!=mc.player){down=false;clearPending();edgePlayer=mc.player;}"));
    }
    @Test void pilotInputFencesCoverLifecycleAndEveryCombatPacketEntryWithoutCancellingCommittedActions() throws Exception {
        String entity=Files.readString(Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        String fsm=Files.readString(Path.of("src/main/java/dev/capsulearena/combat/AttackFSM.java"));
        String network=Files.readString(Path.of("src/main/java/dev/capsulearena/network/ArenaNetwork.java"));
        for(String method:new String[]{"protected void addPassenger", "protected void removePassenger",
                "public void setOriginalCombatControlInputs(boolean guardHeld, boolean sniperHeld)",
                "public void queueOriginalPrimaryAttackPress", "public void queueOriginalSniperScopePress"}) {
            String body=entity.substring(entity.indexOf(method)).split("\\n    }",2)[0];
            assertTrue(body.contains("refreshOriginalCombatInputOwner()"),method);
        }
        assertTrue(entity.contains("if (rider == originalCombatInputRider) return"));
        assertTrue(network.contains("g.queueOriginalSniperScopePress()"));
        assertTrue(network.contains("machine.queueOriginalPrimaryAttackPress(payload.selectedSlot())"));
        String release=fsm.split("public void releasePilotInputs\\(\\)",2)[1].split("\\n    }",2)[0];
        if (release.contains("releaseUnconsumedAttackInput();")) {
            release += fsm.split("public void releaseUnconsumedAttackInput\\(\\)",2)[1]
                    .split("\\n    }",2)[0];
        }
        for(String reset:new String[]{"pendingAttackSlot = -1", "pendingWeaponSelection = -1",
                "pendingGuard = false", "pendingSniperSlot = -1", "pendingSniperPresses = 0"})assertTrue(release.contains(reset));
        for(String committed:new String[]{"projectileSpawnQueued", "cooldownTimers", "attackTimer",
                "consumeAmmo", "doEnterState"})assertFalse(release.contains(committed),committed);
        assertTrue(fsm.contains("case SNIPER_ATTACK            -> enterState(releaseScopeAfterPilotShot"));
    }
    @Test void cursorUsesValidatedDrawnMuzzleAndSharesOnlyTheCurrentFrameQuery() throws Exception {
        String cursor=Files.readString(Path.of("src/main/java/dev/capsulearena/client/hud/ArenaWeaponCursorRenderer.java"));
        String vfx=Files.readString(Path.of("src/main/java/dev/capsulearena/client/MechVfx.java"));
        assertTrue(cursor.contains("MechVfx.getWeaponSample(entity, slot)"));
        assertTrue(cursor.contains("sample.worldPosition()"));
        assertTrue(cursor.contains("getDepthFar(), drawnMuzzle)"));
        assertTrue(cursor.indexOf("observeHudPreview(entity)") > cursor.indexOf("boolean acquired = queryAcquired(entity"));
        for(String identity:new String[]{"queryFrame != frame", "queryCarrier != entity", "!entity.getUnitId().equals(queryForm)",
                "querySlot != slot", "queryWeapon != weapon", "queryMuzzle != sample"})assertTrue(cursor.contains(identity),identity);
        assertTrue(vfx.contains("sample = getWeaponSample(entity, slot)"));
        assertTrue(vfx.contains("sample.capturedTick(), 2) ? sample : null"));
    }
    @Test void renderOwnershipRequiresTheCurrentRiderAndRebasesOnPlayerReplacement() throws Exception {
        String input=Files.readString(Path.of("src/main/java/dev/capsulearena/client/camera/ArenaMouseInputController.java"));
        String ownership=input.split("public static boolean ownsOrientation",2)[1].split("public static float yaw",2)[0];
        assertTrue(ownership.contains("g!=null"));
        assertTrue(ownership.contains("ownerPlayer==player"));
        assertTrue(ownership.contains("player.getVehicle()==g"));
        assertTrue(ownership.contains("!g.isRemoved()"));
        assertTrue(input.contains("owner!=g || ownerPlayer!=mc.player"));
        assertTrue(input.contains("owner=g;ownerPlayer=mc.player;clock=SourceInputClock.State.initial()"));
        assertTrue(input.contains("owner=null;ownerPlayer=null;clock=SourceInputClock.State.initial()"));
    }
    @Test void localSourceHeadingIsResolvedOnceBeforeMeshAndAttachmentConsumers() throws Exception {
        String renderer=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        String input=Files.readString(Path.of("src/main/java/dev/capsulearena/client/camera/ArenaMouseInputController.java"));
        int resolution=renderer.indexOf("if (sourceMouseHeading) entityYaw = (float) Math.toDegrees(sourceYaw)");
        assertTrue(resolution>0);
        for(String consumer:new String[]{"extractBoosterPositions(entity, binding, scale, entityYaw",
                "extractWeaponPositions(entity, def, binding, scale, entityYaw",
                "renderPos, entityYaw, entity.getSyncedWeaponHudAmmoCurrent",
                "poseStack.mulPose(Axis.YP.rotationDegrees(-entityYaw))"})
            assertTrue(renderer.indexOf(consumer)>resolution,consumer);
        assertTrue(input.contains("ownsOrientation(g) && g.isSourceCameraInputEnabled()"));
        assertTrue(input.contains("!g.sourceMeleeOwnsFacing()"));
        assertTrue(input.contains("getActiveSpecialAttackFamily()==dev.capsulearena.combat.SpecialAttackFamily.NONE"));
        assertTrue(input.contains("getRushPhase()==dev.capsulearena.combat.RushRuntime.Phase.IDLE"));
    }
    @Test void cameraKeysUseSignedActionsWithoutInventingSourcePhysicalDefaults() throws Exception {
        String client=Files.readString(Path.of("src/main/java/dev/capsulearena/client/ClientSetup.java"));
        String consumer=Files.readString(Path.of("src/main/java/dev/capsulearena/client/camera/ArenaMouseInputController.java"));
        assertTrue(client.contains("GLFW.GLFW_KEY_UNKNOWN, \"key.categories.capsulearena\""));
        for(String direction:new String[]{"UP","DOWN","LEFT","RIGHT"})assertTrue(client.contains("event.register(CAMERA_"+direction+"_KEY)"));
        for(int action=21;action<=24;action++)assertTrue(client.contains("1 << "+action));
        assertTrue(consumer.contains("ClientSetup.cameraActionMask()"));
        assertTrue(consumer.contains("capturedMotion|=dx!=0 || dy!=0 || cameraActions!=0"));
        assertTrue(consumer.contains("cameraActions,0,0,0,0,0,0"));
    }
    @Test void sourceClicksAreRoutedBeforeVanillaAndMouseDoesNotAlsoMineOrUse() throws Exception {
        String client=Files.readString(Path.of("src/main/java/dev/capsulearena/client/ClientSetup.java"));
        String mod=Files.readString(Path.of("src/main/java/dev/capsulearena/CapsuleArena.java"));
        assertTrue(client.contains("onClientTickPre(ClientTickEvent.Pre event)"));
        assertTrue(mod.contains("ClientSetup::onClientTickPre"));
        assertTrue(mod.contains("ClientSetup::onInteractionInput"));
        assertTrue(client.contains("event.setSwingHand(false);event.setCanceled(true)"));
        assertTrue(client.contains("while(mc.options.keyPickItem.consumeClick()) PacketDistributor.sendToServer(new LockOnTogglePayload())"));
    }
    @Test void rawLeftShiftRemainsScopeAndExitHasAnExplicitDifferentBinding() throws Exception {
        String client=Files.readString(Path.of("src/main/java/dev/capsulearena/client/ClientSetup.java"));
        String test=Files.readString(Path.of("src/main/java/dev/capsulearena/test/ArenaBareMetalCombatControlTest.java"));
        assertTrue(client.contains("GLFW.GLFW_KEY_LEFT_SHIFT"));
        assertTrue(client.contains("GLFW.GLFW_KEY_RIGHT_SHIFT"));
        assertTrue(client.contains("event.getInput().shiftKeyDown = DISMOUNT_KEY.isDown()"));
        String fixture=Files.readString(Path.of("src/main/java/dev/capsulearena/test/ArenaKeyboardFixture.java"));
        String hook=Files.readString(Path.of("src/main/java/dev/capsulearena/mixin/KeyboardHandlerMixin.java"));
        assertTrue(test.contains("ArenaKeyboardFixture.scope(true)"));
        assertTrue(fixture.contains("(Object)mc.keyboardHandler).capsulearena$dispatchKey"));
        assertTrue(hook.contains("@Invoker(\"keyPress\")"));
        assertTrue(hook.contains("ArenaSniperKeyInput.key(key,scan,action)"));
        assertTrue(test.contains("raw Left Shift detached the rider instead of scoping"));
    }
    @Test void primaryAttackCarriesPressEdgeSeparatelyFromHeldSnapshot() throws Exception {
        String client=Files.readString(Path.of("src/main/java/dev/capsulearena/client/ClientSetup.java"));
        String payload=Files.readString(Path.of("src/main/java/dev/capsulearena/network/CombatControlInputPayload.java"));
        String network=Files.readString(Path.of("src/main/java/dev/capsulearena/network/ArenaNetwork.java"));
        String entity=Files.readString(Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertTrue(client.contains("primaryAttackHeld && !lastPrimaryAttackHeld"));
        assertTrue(client.contains("mc.player.getInventory().selected, machine.getWeaponSlot()"));
        int flush=client.indexOf("capsulearena$flushCarriedItem()");
        assertTrue(flush>=0 && flush<client.indexOf("new CombatControlInputPayload("));
        assertTrue(payload.contains("boolean primaryAttackPressed"));
        assertTrue(payload.contains("buffer.writeBoolean(payload.primaryAttackPressed())"));
        assertTrue(network.contains("machine.acceptPilotCombatButtons(payload.muzzleEntityId(), payload.muzzleFormId()"));
        assertTrue(network.contains("payload.primaryAttackPressed(), payload.primaryAttackSlot()"));
        assertTrue(entity.contains("originalPrimaryAttackInputHeld = matches && held"));
        assertTrue(entity.contains("if (!matches || !pressed) return"));
        assertTrue(entity.contains("attackFSM.tryAttackSelected(slot, true)"));
    }
}
