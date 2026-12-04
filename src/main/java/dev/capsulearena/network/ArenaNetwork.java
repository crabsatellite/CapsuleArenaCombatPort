package dev.capsulearena.network;

import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import dev.capsulearena.ModEntities;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.combat.SourceShieldHitResolver;
import dev.capsulearena.combat.WeaponHitType;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.movement.SourceCustomMovementSkillRegistry;
import dev.capsulearena.test.ArenaRuntimeTests;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Registers server-authoritative original gameplay input payloads. */
public final class ArenaNetwork {
    // New form-server/notification/jump-reset entity metadata must not be read
    // with protocol34's shifted SynchedEntityData layout.
    // Complete reaction MODEL envelope and connection-route admission require
    // the new codec/handler contract. Ingress proof itself stays off the wire.
    // Ordinary sword-light metadata is now one atomic ordinal/control view,
    // not protocol41's BOOLEAN accessor. Reject incompatible peers up front.
    // Funnel tail controls are now one atomic occurrence summary,not a lossy
    // BOOLEAN entity-data field. Reject mixed serializers before entity sync.
    // Movement input now includes a presentation-only ordinary-jump snapshot.
    // Room difficulty and directional auto-lock share this combined wire version.
    // A Feature 33 drag adds its vertical step and presentation ids to unit data,
    // and its command for the dragged pilot's client.
    // The stopped-terrain effect adds its code to unit data.
    private static final String PROTOCOL_VERSION = "59";

    private ArenaNetwork() {}

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(MapWarpPosePayload.TYPE, MapWarpPosePayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> MapWarpClientBridge.receive(payload)));
        event.registrar("1").optional().playToClient(PhaseEvadeStatePayload.TYPE, PhaseEvadeStatePayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> PhaseEvadeClientBridge.receive(payload)));

        event.registrar(PROTOCOL_VERSION).playToClient(ReactionModelPayload.TYPE,ReactionModelPayload.STREAM_CODEC,
                (payload,context)->ReactionModelClientBridge.receive(context.connection(),payload));
        event.registrar(PROTOCOL_VERSION).playToClient(
                OwnerAxisMotionPayload.TYPE, OwnerAxisMotionPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> OwnerAxisMotionClientBridge.receive(payload)));
        event.registrar(PROTOCOL_VERSION).playToClient(ActorContactTracePayload.TYPE,ActorContactTracePayload.STREAM_CODEC,
                (payload,context)->context.enqueueWork(()->ActorContactTraceClientBridge.receive(payload)));
        event.registrar(PROTOCOL_VERSION).playToClient(SkillActivationFlashPayload.TYPE,SkillActivationFlashPayload.STREAM_CODEC,
                (payload,context)->context.enqueueWork(()->SkillFlashClientBridge.receive(payload)));
        event.registrar(PROTOCOL_VERSION).playToClient(
                ContactStatusEffectPayload.TYPE, ContactStatusEffectPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> ContactStatusEffectClientBridge.receive(payload)));
        event.registrar(PROTOCOL_VERSION).playToClient(ChargeCuePayload.TYPE, ChargeCuePayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> ChargeCueClientBridge.receive(payload)));
        event.registrar(PROTOCOL_VERSION).playToClient(
                CombatItemActivationSoundPayload.TYPE, CombatItemActivationSoundPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> CombatItemSoundClientBridge.receive(payload)));
        event.registrar(PROTOCOL_VERSION).playToClient(
                HitConfirmationSoundPayload.TYPE, HitConfirmationSoundPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> HitConfirmationSoundClientBridge.receive(payload)));
        event.registrar(PROTOCOL_VERSION).playToClient(FunnelInitializationSoundPayload.TYPE,FunnelInitializationSoundPayload.STREAM_CODEC,
                (payload,context)->context.enqueueWork(()->FunnelInitializationSoundClientBridge.receive(payload)));
        event.registrar(PROTOCOL_VERSION).playToClient(AttackRefusalSoundPayload.TYPE,AttackRefusalSoundPayload.STREAM_CODEC,
                (payload,context)->context.enqueueWork(()->AttackRefusalSoundClientBridge.receive(payload)));
        event.registrar(PROTOCOL_VERSION).playToClient(HitWordPayload.TYPE,HitWordPayload.STREAM_CODEC,
                (payload,context)->context.enqueueWork(()->HitWordClientBridge.receive(payload)));
        event.registrar(PROTOCOL_VERSION).playToClient(UnitKillNoticePayload.TYPE,UnitKillNoticePayload.STREAM_CODEC,
                (payload,context)->context.enqueueWork(()->UnitKillNoticeClientBridge.receive(payload)));
        event.registrar(PROTOCOL_VERSION).playToClient(
                UnitDestructionPayload.TYPE, UnitDestructionPayload.STREAM_CODEC,
                (payload,context) -> context.enqueueWork(() -> UnitDestructionClientBridge.receive(payload)));
        event.registrar(PROTOCOL_VERSION).playToClient(
                CustomCriticalEffectPayload.TYPE, CustomCriticalEffectPayload.STREAM_CODEC,
                (payload,context) -> context.enqueueWork(() -> CustomCriticalEffectClientBridge.receive(payload)));
        event.registrar(PROTOCOL_VERSION).playToServer(GridSelectPayload.TYPE,GridSelectPayload.STREAM_CODEC,
                (payload,context)->context.enqueueWork(()->{
                    if(context.player() instanceof net.minecraft.server.level.ServerPlayer player)
                        dev.capsulearena.battle.SourceGridNetwork.handle(player,payload);
                })
        ).playToClient(GridSnapshotPayload.TYPE,GridSnapshotPayload.STREAM_CODEC,
                (payload,context)->context.enqueueWork(()->GridClientBridge.receive(payload))
        ).playToServer(TagSelectPayload.TYPE,TagSelectPayload.STREAM_CODEC,
                (payload,context)->context.enqueueWork(()->{
                    if(context.player() instanceof net.minecraft.server.level.ServerPlayer player)
                        dev.capsulearena.battle.SourceTagNetwork.handle(player,payload);
                })
        ).playToClient(TagSnapshotPayload.TYPE,TagSnapshotPayload.STREAM_CODEC,
                (payload,context)->context.enqueueWork(()->TagClientBridge.receive(payload))
        ).playToServer(RoomActionPayload.TYPE,RoomActionPayload.STREAM_CODEC,
                (payload,context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof net.minecraft.server.level.ServerPlayer player)
                        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                                dev.capsulearena.battle.SourceRoomService.handle(player,payload));
                })
        ).playToClient(RoomSnapshotPayload.TYPE,RoomSnapshotPayload.STREAM_CODEC,
                (payload,context) -> context.enqueueWork(() -> RoomClientBridge.receive(payload))
        ).playToServer(
                HangarSelectPayload.TYPE,HangarSelectPayload.STREAM_CODEC,
                (payload,context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof net.minecraft.server.level.ServerPlayer player)
                        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                                dev.capsulearena.battle.WorldMechService.holdsKit(player) || !player.isCreative()
                                        ? dev.capsulearena.battle.WorldMechService.select(player,payload)
                                        : dev.capsulearena.battle.CreativeHangarService.select(player,payload));
                })
        ).playToClient(HangarReplyPayload.TYPE,HangarReplyPayload.STREAM_CODEC,
                (payload,context) -> context.enqueueWork(() -> HangarClientBridge.receive(payload))
        ).playToServer(
                TransformRequestPayload.TYPE,
                TransformRequestPayload.STREAM_CODEC,
                ArenaNetwork::handleTransformRequest
        ).playToServer(
                BareMetalTestControlPayload.TYPE,
                BareMetalTestControlPayload.STREAM_CODEC,
                ArenaNetwork::handleBareMetalTestControl
        ).playToServer(
            BareMetalCombatFixturePayload.TYPE,
            BareMetalCombatFixturePayload.STREAM_CODEC,
            ArenaNetwork::handleBareMetalCombatFixture
        ).playToServer(
            CombatControlInputPayload.TYPE,
            CombatControlInputPayload.STREAM_CODEC,
            ArenaNetwork::handleCombatControlInput
        ).playToServer(
            SniperScopePressPayload.TYPE,SniperScopePressPayload.STREAM_CODEC,
            (payload,context)->context.enqueueWork(()->{
                if(context.player().getVehicle() instanceof UnitEntity g)
                    g.queueOriginalSniperScopePress();
            })
        ).playToServer(PilotAutoLockPayload.TYPE, PilotAutoLockPayload.STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> {
                if (context.player().getVehicle() instanceof UnitEntity machine
                        && machine.getId() == payload.actorId())
                    machine.setPilotAutoLockInput(payload.held(), payload.direction());
            })
        ).playToServer(
            MovementControlInputPayload.TYPE,
            MovementControlInputPayload.STREAM_CODEC,
            ArenaNetwork::handleMovementControlInput
        ).playToServer(
            BareMetalMovementLoadoutPayload.TYPE,
            BareMetalMovementLoadoutPayload.STREAM_CODEC,
            ArenaNetwork::handleBareMetalMovementLoadout
        ).playToServer(
            AttackRequestPayload.TYPE,
            AttackRequestPayload.STREAM_CODEC,
            ArenaNetwork::handleAttackRequest
        ).playToServer(
            CombatItemUsePayload.TYPE,
            CombatItemUsePayload.STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> {
                if (context.player().getVehicle() instanceof UnitEntity machine) {
                    var state = machine.getAttackFSM() != null
                            ? machine.getAttackFSM().getCurrentState() : null;
                    int actionTicks = machine.getSourceCombatItemActionTicks();
                    boolean accepted = machine.tryUseSourceCombatItem();
                    if (Boolean.getBoolean(ArenaRuntimeTests.ENABLED_PROP))
                        CapsuleArena.LOGGER.info("[Arena item shortcut server] entity={} tick={} selected={} weaponSlot={} stateBefore={} actionTicksBefore={} accepted={} item={} remain={} sequence={}",
                                machine.getId(), machine.tickCount, context.player().getInventory().selected,
                                machine.getWeaponSlot(), state, actionTicks, accepted,
                                machine.getSourceCombatItemId(), machine.getSourceCombatItemRemain(),
                                machine.getSourceCombatItemUseSequence());
                }
            })
        );
    }

    private static void handleBareMetalMovementLoadout(
            BareMetalMovementLoadoutPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!Boolean.getBoolean(ArenaRuntimeTests.ENABLED_PROP)
                    || !(context.player().getVehicle() instanceof UnitEntity machine)) {
                return;
            }
            try {
                if(payload.serializedSkillIds().startsWith("funnel-ready:")
                        &&dev.capsulearena.test.ArenaFunnelReadyClientTest.SCENARIO.equals(System.getProperty("capsulearena.tests.scenarios",""))) {
                    dev.capsulearena.test.ArenaFunnelReadyClientTest.arrange(machine,payload.serializedSkillIds());return;
                }
                if(payload.serializedSkillIds().startsWith("unit-skill-observe:")
                        &&dev.capsulearena.test.ArenaUnitSkillMovementClientTest.SCENARIO.equals(System.getProperty("capsulearena.tests.scenarios",""))) {
                    dev.capsulearena.test.ArenaUnitSkillMovementClientTest.acceptServerFence(machine,payload.serializedSkillIds());return;
                }
                if(payload.serializedSkillIds().startsWith("scalar-observe:")
                        &&dev.capsulearena.test.ArenaScalarItemClientTest.SCENARIO.equals(System.getProperty("capsulearena.tests.scenarios",""))) {
                    dev.capsulearena.test.ArenaScalarItemClientTest.acceptServerFence(machine,payload.serializedSkillIds());return;
                }
                if(payload.serializedSkillIds().startsWith("unit-skill-move:")
                        &&dev.capsulearena.test.ArenaUnitSkillMovementClientTest.SCENARIO.equals(System.getProperty("capsulearena.tests.scenarios",""))) {
                    var values=payload.serializedSkillIds().split(":",-1);if(values.length!=3)return;
                    machine.setHealth(machine.getMaxHealth()*Float.parseFloat(values[1])*.01f);
                    machine.setSourceSpForTest(Integer.parseInt(values[2]));return;
                }
                if(payload.serializedSkillIds().startsWith("unit-skills:")
                        &&dev.capsulearena.test.ArenaUnitSkillClientTest.SCENARIO.equals(System.getProperty("capsulearena.tests.scenarios",""))) {
                    var values=payload.serializedSkillIds().split(":",-1);
                    if(values.length!=3)return;
                    machine.setHealth(machine.getMaxHealth()*Float.parseFloat(values[1])*.01f);
                    machine.setSourceSpForTest(Integer.parseInt(values[2]));return;
                }
                if(payload.serializedSkillIds().startsWith("skill-material:")
                        &&dev.capsulearena.test.ArenaSkillMaterialClientTest.SCENARIO.equals(System.getProperty("capsulearena.tests.scenarios",""))) {
                    var values=payload.serializedSkillIds().split(":",-1);if(values.length!=3)return;
                    machine.setHealth(machine.getMaxHealth()*Float.parseFloat(values[1])*.01f);
                    machine.setSourceSpForTest(Integer.parseInt(values[2]));return;
                }
                if(payload.serializedSkillIds().startsWith("skill-attachment:")
                        &&dev.capsulearena.test.ArenaSkillAttachmentClientTest.SCENARIO.equals(System.getProperty("capsulearena.tests.scenarios",""))) {
                    var values=payload.serializedSkillIds().split(":",-1);if(values.length!=3)return;
                    machine.setHealth(machine.getMaxHealth()*Float.parseFloat(values[1])*.01f);
                    machine.setSourceSpForTest(Integer.parseInt(values[2]));return;
                }
                if(payload.serializedSkillIds().startsWith("skill-flash:")
                        &&dev.capsulearena.test.ArenaSkillFlashClientTest.SCENARIO.equals(System.getProperty("capsulearena.tests.scenarios",""))){
                    var v=payload.serializedSkillIds().split(":",-1);if(v.length!=3)return;machine.setHealth(machine.getMaxHealth()*Float.parseFloat(v[1])*.01f);machine.setSourceSpForTest(Integer.parseInt(v[2]));return;
                }
                // Explicit server-side arrange for the HUD-only render fixture.
                // This is not a combat act or a client-field shortcut.
                if (payload.serializedSkillIds().startsWith("hud-skills:")
                        && (dev.capsulearena.test.ArenaBareMetalHudRenderTest.SKILLS_SCENARIO.equals(System.getProperty("capsulearena.tests.scenarios", ""))
                        ||dev.capsulearena.test.ArenaBareMetalHudRenderTest.SKILL_PROGRESS_SCENARIO.equals(System.getProperty("capsulearena.tests.scenarios", "")))) {
                    String[] values=payload.serializedSkillIds().split(":",-1);
                    if(values.length!=4)return;
                    if(machine.setSourceEquipmentSkillId(Integer.parseInt(values[1]))) {
                        machine.setHealth(machine.getMaxHealth()*Float.parseFloat(values[2])*0.01f);
                        machine.setSourceSpForTest(Integer.parseInt(values[3]));
                    }
                    return;
                }
                if (payload.serializedSkillIds().startsWith("item:")) {
                    String[] values = payload.serializedSkillIds().split(":", -1);
                    if (values.length != 3) return;
                    machine.setSourceCombatItem(
                            Integer.parseInt(values[1]), Integer.parseInt(values[2]));
                    return;
                }
                if (payload.serializedSkillIds().startsWith("equipment:")) {
                    String[] values = payload.serializedSkillIds().split(":", -1);
                    if (values.length != 3) return;
                    int skillId = Integer.parseInt(values[1]);
                    float hpPercent = Float.parseFloat(values[2]);
                    if (machine.setSourceEquipmentSkillId(skillId)) {
                        machine.setHealth(machine.getMaxHealth()
                                * Math.clamp(hpPercent, 0.0f, 100.0f) * 0.01f);
                    }
                    return;
                }
                machine.setSourceCustomMovementLoadout(
                        SourceCustomMovementSkillRegistry.parseLoadout(
                                payload.serializedSkillIds()));
            } catch (IllegalArgumentException ignored) {
                // Test payload fails closed; the live entity keeps its prior loadout.
            }
        });
    }

    private static void handleAttackRequest(AttackRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player().getVehicle() instanceof UnitEntity machine
                    && payload.selectedSlot() >= 0
                    && payload.selectedSlot() <= dev.capsulearena.combat.SourceCombatItemRegistry.ITEM_ACTION_SLOT) {
                if (payload.selectedSlot()
                        == dev.capsulearena.combat.SourceCombatItemRegistry.ITEM_ACTION_SLOT) {
                    machine.tryUseSourceCombatItem();
                    return;
                }
                machine.queueOriginalPrimaryAttackPress(payload.selectedSlot());
                CapsuleArena.LOGGER.info(
                        "[Arena input] server attack request unit={} profile={} slot={} weapon={}",
                        machine.getUnitId(), machine.getActiveCombatProfileId(),
                        payload.selectedSlot(),
                        machine.getAttackFSM().getWeaponSlot(payload.selectedSlot()).getSourceWeaponId());
            }
        });
    }

    private static void handleMovementControlInput(MovementControlInputPayload payload,
                                                   IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player().getVehicle() instanceof UnitEntity machine) {
                machine.queueNetworkMovementControlInput(payload);
            }
        });
    }

    private static void handleCombatControlInput(CombatControlInputPayload payload,
                                                  IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player().getVehicle() instanceof UnitEntity machine
                    && machine.matchesPilotCombatFrame(payload.muzzleEntityId(), payload.muzzleFormId())) {
                machine.updateWorldCameraAimSnapshot(payload.hasCameraRay(),
                        new Vec3(payload.cameraX(), payload.cameraY(), payload.cameraZ()),
                        new Vec3(payload.cameraDirectionX(), payload.cameraDirectionY(), payload.cameraDirectionZ()),
                        payload.cameraFar(),payload.hasCameraBasis(),
                        new Vec3(payload.cameraRightX(),payload.cameraRightY(),payload.cameraRightZ()),
                        new Vec3(payload.cameraUpX(),payload.cameraUpY(),payload.cameraUpZ()),
                        payload.primaryAttackPressed());
                var muzzle=new dev.capsulearena.combat.SourceHardpointSnapshot(
                            payload.muzzleEntityId(), payload.muzzleFormId(), payload.primaryAttackSlot(),
                            payload.muzzleAmmo(), payload.muzzleOffsetX(), payload.muzzleOffsetY(),
                            payload.muzzleOffsetZ(),payload.hasMuzzleDirection(),payload.muzzleDirectionX(),
                            payload.muzzleDirectionY(),payload.muzzleDirectionZ(),payload.hasMuzzleSecondary(),
                            payload.muzzleSecondaryX(),payload.muzzleSecondaryY(),payload.muzzleSecondaryZ());
                // Frame-zero source release must see this input's pose/ray,
                machine.acceptSourceWeaponPoseTransport(payload.hasMuzzleSamples(),payload.primaryAttackSlot(),payload.muzzleEntityId(),
                        payload.muzzleFormId(),payload.muzzleAmmo(),payload.hasMuzzleOffset()?muzzle:null,payload.muzzleMembers());
                // not the previous packet's attachment before the press edge.
                machine.acceptPilotCombatButtons(payload.muzzleEntityId(), payload.muzzleFormId(),
                        payload.guardHeld(), payload.sniperHeld(), payload.primaryAttackHeld(),
                        payload.primaryAttackPressed(), payload.primaryAttackSlot());
            }
        });
    }

    private static void handleTransformRequest(TransformRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player().getVehicle() instanceof UnitEntity machine) {
                boolean accepted = machine.requestTransform();
                CapsuleArena.LOGGER.info(
                        "[Arena input] server transform request unit={} movement={} attack={} accepted={}",
                        machine.getUnitId(), machine.getMovementFSM().getCurrentState(),
                        machine.getAttackFSM().getCurrentState(), accepted);
            }
        });
    }

    private static void handleBareMetalTestControl(BareMetalTestControlPayload payload,
                                                   IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!Boolean.getBoolean(ArenaRuntimeTests.ENABLED_PROP)
                    || UnitRegistry.getUnit(payload.unitId()) == null) {
                return;
            }
            // Recover only the explicitly owned high-altitude fixture pad. A
            // killed prior client cannot leave it to obstruct the next camera
            // trace in the persistent bare-metal world.
            var fixtureLevel=context.player().level();
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++) {
                var pos=new net.minecraft.core.BlockPos(x,63,z);
                if(fixtureLevel.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.STONE))
                    fixtureLevel.setBlock(pos,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),3);
            }
            // Recover the cardinal scenario's one owned surface marker after a
            // killed/red client.  The declared bare-metal world is a flat test
            // fixture; production worlds never enter this test-only handler.
            if ("runtime_input_cardinal".equals(System.getProperty(
                    "capsulearena.tests.scenarios", ""))) {
                int centerX=context.player().blockPosition().getX();
                int centerZ=context.player().blockPosition().getZ();
                for(int x=centerX-32;x<=centerX+32;x++)for(int z=centerZ-32;z<=centerZ+32;z++){
                    int y=fixtureLevel.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z)-1;
                    var pos=new net.minecraft.core.BlockPos(x,y,z);
                    if(fixtureLevel.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.END_STONE))
                        fixtureLevel.setBlock(pos,net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState(),3);
                }
            }
            if (context.player().getVehicle() instanceof UnitEntity previous) {
                if (!dev.capsulearena.test.ArenaTestFixtures.owns(previous)) {
                    CapsuleArena.LOGGER.warn("refusing combat fixture replacement of an unowned mech {}", previous.getUUID());
                    return;
                }
                context.player().stopRiding();
            }
            // Resolve child ownership before parent removal; distant or
            // orphaned fixture projectiles retain their explicit fixture tag.
            if (!(fixtureLevel instanceof net.minecraft.server.level.ServerLevel serverLevel)) return;
            dev.capsulearena.test.ArenaTestFixtures.discardOwned(serverLevel);
            UnitEntity machine = ModEntities.UNIT_ENTITY.get().create(context.player().level());
            if (machine == null) {
                return;
            }
            machine.setPos(context.player().getX(), context.player().getY(), context.player().getZ());
            machine.setYRot(context.player().getYRot());
            machine.setUnitId(payload.unitId());
            machine.setTestFixtureGeneration(payload.generation());
            machine.addTag("arena_bare_metal_fixture");
            if (context.player().level().addFreshEntity(machine)) {
                context.player().startRiding(machine, true);
            }
        });
    }

    private static void handleBareMetalCombatFixture(BareMetalCombatFixturePayload request,
                                                      IPayloadContext context) {
        context.enqueueWork(() -> {
            // Arrange a rotated version of the SAME fixture before input. No
            // cinematic state/action/frame setter or hardware input is used.
            boolean rotated=request.fixture().equals("special_melee_yaw90")||request.fixture().equals("special_ranged_yaw90");
            // The SAME special fixture with its target unit left at 1 HP, so the special destroys it (persona HUD
            // kill notices in the built-in units scenario).
            boolean finish=request.fixture().equals("special_melee_finish")||request.fixture().equals("special_ranged_finish");
            var payload=rotated||finish?new BareMetalCombatFixturePayload(request.unitId(),
                    request.fixture().replace("_yaw90","").replace("_finish",""),request.generation()):request;
            if (!Boolean.getBoolean(ArenaRuntimeTests.ENABLED_PROP)
                    || UnitRegistry.getUnit(payload.unitId()) == null
                    || !(payload.fixture().equals("normal_melee")
                    || payload.fixture().equals("normal_melee_unit")
                    || payload.fixture().equals("same_ani_melee_unit")
                    || payload.fixture().equals("visual_melee_no_target")
                    || payload.fixture().equals("visual_deployed_transform")
                    || payload.fixture().equals("content_actor_inputs")
                    || payload.fixture().equals("visual_boost_no_target")
                    || payload.fixture().equals("normal_melee_side")
                    || payload.fixture().equals("normal_melee_back")
                    || payload.fixture().equals("normal_melee_above")
                    || payload.fixture().equals("action_carrier")
                    || payload.fixture().equals("beam_rifle")
                    || payload.fixture().equals("terrain_decal")
                    || payload.fixture().equals("contact_far")
                    || payload.fixture().equals("contact_far_special")
                    || payload.fixture().equals("source_multi_pair")
                    || payload.fixture().equals("source_multi_shield_pair")
                    || payload.fixture().equals("homing_missile")
                    || payload.fixture().equals("long_sight")
                    || payload.fixture().equals("physical_projectile")
                    || payload.fixture().equals("custom_attack")
                    || payload.fixture().equals("advanced_projectile")
                    || payload.fixture().equals("named_missile_hit")
                    || payload.fixture().equals("deployed_weapon_hit")
                    || payload.fixture().equals("named_missile_miss")
                    || payload.fixture().equals("combat_controls")
                    || payload.fixture().equals("pilot_input_pair")
                    || payload.fixture().equals("weapon_status_feature")
                    || payload.fixture().equals("weapon_action_motion")
                    || payload.fixture().equals("combat_item_flash")
                    || payload.fixture().equals("combat_item_warp")
                    || payload.fixture().equals("combat_item_feature8")
                    || payload.fixture().equals("combat_item_feature51")
                    || payload.fixture().equals("combat_item_feature51_reposition")
                    || payload.fixture().equals("hit_reaction")
                    || payload.fixture().equals("hit_reaction_large")
                    || payload.fixture().equals("hit_reaction_skill")
                    || payload.fixture().equals("hit_reaction_resistance")
                    || payload.fixture().equals("hit_reaction_equipment")
                    || payload.fixture().equals("hit_reaction_equipment_critical")
                    || payload.fixture().equals("hit_reaction_equipment_vaccine")
                    || payload.fixture().equals("hit_reaction_equipment_feature8")
                    || payload.fixture().equals("hit_reaction_equipment_feature13")
                    || payload.fixture().equals("hit_reaction_equipment_feature17")
                    || payload.fixture().equals("guard_depletion")
                    || payload.fixture().equals("guard_integer_hit")
                    || payload.fixture().equals("guard_depletion_hit")
                    || payload.fixture().equals("type3_shield")
                    || payload.fixture().equals("type3_shield_custom")
                    || payload.fixture().equals("funnel")
                    || payload.fixture().equals("active_main_funnel")
                    || payload.fixture().equals("funnel_lifecycle")
                    || payload.fixture().equals("fang_lifecycle")
                    || payload.fixture().equals("funnel_steal")
                    || payload.fixture().equals("remote_melee")
                    || payload.fixture().equals("server_rush")
                    || payload.fixture().equals("default_rush")
                    || payload.fixture().equals("special_melee")
                    || payload.fixture().equals("special_melee_empty_sp")
                    || payload.fixture().equals("special_ranged")
                    || payload.fixture().equals("special_ranged_flight")
                    || payload.fixture().equals("special_target_camera")
                    || payload.fixture().equals("special_ranged_miss")
                    || payload.fixture().equals("special_map_weapon")
                    || payload.fixture().equals("unit_sp_mode3")
                    || payload.fixture().equals("ground_fall_ledge")
                    || payload.fixture().equals("ground_fall_ledge_clear")
                    || payload.fixture().equals("fall_pillar")
                    || payload.fixture().equals("fall_pillar_clear")
                    || payload.fixture().equals("special_hurt_capture")
                    || payload.fixture().equals("special_hurt_finish")
                    || payload.fixture().equals("flight_terrain_floor")
                    || payload.fixture().equals("flight_terrain_floor_clear")
                    || payload.fixture().equals("pvp_unit"))) {
                return;
            }

            // A dedicated server's pilots face each other across the world spawn: in name order,
            // the first 12 blocks north of it facing south, the second 12 blocks south facing north.
            // Each request replaces only the requesting pilot's own fixture unit.
            if (payload.fixture().equals("pvp_unit")) {
                if (!(context.player() instanceof net.minecraft.server.level.ServerPlayer pilot)) return;
                var level = pilot.serverLevel();
                var names = level.getServer().getPlayerList().getPlayers().stream()
                        .map(online -> online.getGameProfile().getName()).sorted().toList();
                boolean first = names.indexOf(pilot.getGameProfile().getName()) == 0;
                var spawn = level.getSharedSpawnPos();
                int z = spawn.getZ() + (first ? -12 : 12);
                int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spawn.getX(), z);
                if (pilot.getVehicle() instanceof UnitEntity previous && dev.capsulearena.test.ArenaTestFixtures.owns(previous)) {
                    pilot.stopRiding();
                    dev.capsulearena.test.ArenaTestFixtures.discardOwnedUnit(level, previous);
                }
                UnitEntity machine = ModEntities.UNIT_ENTITY.get().create(level);
                if (machine == null) return;
                machine.setPos(spawn.getX() + 0.5, y, z + 0.5);
                machine.setYRot(first ? 0.0f : 180.0f);
                machine.setUnitId(payload.unitId());
                machine.setTestFixtureGeneration(payload.generation());
                machine.addTag(dev.capsulearena.test.ArenaTestFixtures.TAG);
                if (level.addFreshEntity(machine)) pilot.startRiding(machine, true);
                return;
            }

            // Flight terrain under the rider's unit: the floor around it becomes end stone (in
            // the space terrain tag); the clear puts the original blocks back.
            if (payload.fixture().equals("flight_terrain_floor")
                    || payload.fixture().equals("flight_terrain_floor_clear")) {
                if (context.player().getVehicle() instanceof UnitEntity machine) {
                    var level = machine.level();
                    if (payload.fixture().equals("flight_terrain_floor") && flightTerrainFloor.isEmpty()) {
                        var center = machine.blockPosition().below();
                        for (int x = -4; x <= 4; x++)
                            for (int z = -4; z <= 4; z++) {
                                var position = center.offset(x, 0, z);
                                flightTerrainFloor.put(position.immutable(), level.getBlockState(position));
                                level.setBlockAndUpdate(position,
                                        net.minecraft.world.level.block.Blocks.END_STONE.defaultBlockState());
                            }
                    } else if (payload.fixture().equals("flight_terrain_floor_clear")) {
                        flightTerrainFloor.forEach(level::setBlockAndUpdate);
                        flightTerrainFloor.clear();
                    }
                }
                return;
            }

            // The rider's own unit as a special's victim: the capture's victim side, then the
            // completed cinematic's knockdown, without a caster.
            if (payload.fixture().equals("special_hurt_capture")
                    || payload.fixture().equals("special_hurt_finish")) {
                if (context.player().getVehicle() instanceof UnitEntity machine
                        && "10001".equals(machine.getUnitId())) {
                    if (payload.fixture().equals("special_hurt_capture")) machine.enterSourceSpecialHurt(-1);
                    else machine.endSourceSpecialHurt(true, new Vec3(0.0, 0.0, 1.0));
                }
                return;
            }

            // A stone ledge four blocks up, in front of the rider's unit, for a fall without
            // a jump; the scenario clears it again with ground_fall_ledge_clear.
            if (payload.fixture().equals("ground_fall_ledge")
                    || payload.fixture().equals("ground_fall_ledge_clear")) {
                if (context.player().getVehicle() instanceof UnitEntity machine) {
                    boolean place = payload.fixture().equals("ground_fall_ledge");
                    if (place) groundFallLedgeOrigin = machine.blockPosition();
                    var origin = groundFallLedgeOrigin;
                    if (origin != null) {
                        var state = place ? net.minecraft.world.level.block.Blocks.STONE.defaultBlockState()
                                : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
                        for (int x = -2; x <= 2; x++)
                            for (int z = 3; z <= 10; z++)
                                machine.level().setBlockAndUpdate(origin.offset(x, 3, z), state);
                    }
                    if (!place) groundFallLedgeOrigin = null;
                }
                return;
            }

            // A stone platform high above the rider's unit, with the unit moved onto it, for a
            // long fall without a jump; the clear puts the replaced blocks back.
            if (payload.fixture().equals("fall_pillar") || payload.fixture().equals("fall_pillar_clear")) {
                if (context.player().getVehicle() instanceof UnitEntity machine) {
                    var level = machine.level();
                    if (payload.fixture().equals("fall_pillar") && fallPillar.isEmpty()) {
                        var top = machine.blockPosition().above(FALL_PILLAR_HEIGHT);
                        for (int x = -2; x <= 2; x++)
                            for (int z = -2; z <= 2; z++) {
                                var position = top.offset(x, 0, z);
                                fallPillar.put(position.immutable(), level.getBlockState(position));
                                level.setBlockAndUpdate(position,
                                        net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                            }
                        machine.setPos(top.getX() + 0.5, top.getY() + 1.0, top.getZ() + 0.5);
                        machine.setDeltaMovement(Vec3.ZERO);
                        if (context.player() instanceof net.minecraft.server.level.ServerPlayer player)
                            player.connection.send(
                                    new net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket(machine));
                    } else if (payload.fixture().equals("fall_pillar_clear")) {
                        fallPillar.forEach(level::setBlockAndUpdate);
                        fallPillar.clear();
                    }
                }
                return;
            }

            if (payload.fixture().equals("guard_integer_hit")
                    || payload.fixture().equals("guard_depletion_hit")) {
                if (context.player().getVehicle() instanceof UnitEntity machine
                        && "10001".equals(machine.getUnitId())) {
                    machine.getAttackFSM().handleHit(
                            payload.fixture().equals("guard_integer_hit")
                                    ? 4.04f : 200.0f,
                            new Vec3(0.0, 0.0, 1.0), 0.0f,
                            WeaponHitType.BEAM_ENERGY,
                            SourceShieldHitResolver.CLASS_1);
                }
                return;
            }

            if (payload.fixture().equals("combat_item_feature51_reposition")) {
                if (context.player().getVehicle() instanceof UnitEntity machine
                        && "10001".equals(machine.getUnitId())
                        && context.player().level().getEntity(
                        machine.getLockedTargetId()) instanceof UnitEntity target) {
                    target.setPos(machine.getX(), machine.getY(), machine.getZ() + 30.0);
                }
                return;
            }

            if (context.player().getVehicle() instanceof UnitEntity previous) {
                if (!dev.capsulearena.test.ArenaTestFixtures.owns(previous)) {
                    CapsuleArena.LOGGER.warn("refusing combat fixture replacement of an unowned mech {}", previous.getUUID());
                    return;
                }
                context.player().stopRiding();
            }
            // Reuse the dedicated world, but remove only explicitly owned
            // fixtures and their deliveries. Unknown actors are not garbage;
            // the batch admission gate preserves them and denies ambiguity.
            if (context.player().level() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
                dev.capsulearena.test.ArenaTestFixtures.discardOwned(serverLevel);
            }

            context.player().setYRot(0.0f);
            context.player().setXRot(0.0f);
            if (payload.fixture().equals("visual_boost_no_target")
                    && context.player().level() instanceof net.minecraft.server.level.ServerLevel visualLevel) {
                visualLevel.setDayTime(6000L);
                visualLevel.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT)
                        .set(false, visualLevel.getServer());
                visualLevel.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_WEATHER_CYCLE)
                        .set(false, visualLevel.getServer());
                visualLevel.setWeatherParameters(0, 0, false, false);
                context.player().setPos(0.0, context.player().getY(), 0.0);
            }
            // A saved rider position is above its former mech. Start each
            // combat fixture on the actual flat-world surface so unpiloted
            // targets and the new piloted unit share one deterministic plane.
            int fixtureFloor = context.player().level().getHeight(
                    net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    net.minecraft.util.Mth.floor(context.player().getX()),
                    net.minecraft.util.Mth.floor(context.player().getZ()));
            context.player().setPos(context.player().getX(), fixtureFloor, context.player().getZ());
            if (payload.fixture().equals("funnel") || payload.fixture().equals("active_main_funnel") || payload.fixture().equals("funnel_lifecycle") || payload.fixture().equals("funnel_steal")) {
                // A persisted key-3 selection otherwise starts shooting-out as
                // soon as the new pilot mounts. Reset before spawning/mounting;
                // the client must observe this baseline before exercising keys.
                context.player().getInventory().selected = 0;
                if (context.player() instanceof net.minecraft.server.level.ServerPlayer pilot) {
                    pilot.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(0));
                }
            }
            UnitEntity attacker = createFixtureMachine(context.player(), payload.unitId(), 0.0, 0.0, actor->{
                if(!payload.fixture().equals("content_actor_inputs"))return;
                try {
                    var directory=java.nio.file.Path.of(System.getProperty("capsulearena.tests.projectRoot",".")).resolve("framework/content-protocol/examples/actor-training");
                    var pack=dev.combatcontent.protocol.FolderPack.load(directory);
                    var inputs=dev.capsulearena.data.ContentActorBindings.selected(pack,new dev.combatcontent.protocol.ContentId("example:training_actor"),payload.unitId(),java.util.Map.of(0,"primary"));
                    if(!actor.initializeContentActorInputs(inputs))throw new IllegalStateException("authored fixture birth inputs rejected");
                }catch(java.io.IOException error){throw new IllegalStateException(error);}
            }, payload.fixture().equals("visual_deployed_transform") || payload.fixture().equals("deployed_weapon_hit"));
            if (attacker == null) return;
            attacker.setTestFixtureGeneration(payload.generation());
            if (payload.unitId().equals("20006") && payload.fixture().equals("funnel")) {
                // The autonomous-origin client trace must exercise a real
                // target query after 3/R; do not depend on a survivor from an
                // earlier scenario in the reused world. A Fang (11079) needs no
                // extra target: its first pass homes at a limited turn rate and
                // detaches from a target this close, and the remote_melee scene
                // below already places a fresh one at the main Fang distance.
                UnitEntity originTarget = createFixtureMachine(
                        context.player(), "10001", 0.0, 8.0);
                makeFixtureMachineDurable(originTarget);
            }
            if (payload.fixture().equals("pilot_input_pair")) {
                attacker.setWeaponSlot(2);
                context.player().getInventory().selected = 2;
                if (context.player() instanceof net.minecraft.server.level.ServerPlayer pilot)
                    pilot.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(2));
            }
            if (payload.fixture().equals("action_carrier")
                    && payload.unitId().equals("10013")) {
                attacker.setHealth(attacker.getMaxHealth() * 0.5f);
            }
            if (payload.fixture().equals("server_rush") && !attacker.enableServerRushProfile()) {
                attacker.discard();
                return;
            }
            if (payload.fixture().equals("combat_controls")
                    && !attacker.setSourceEquipmentSkillId(75014)) {
                attacker.discard();
                return;
            }
            if (payload.fixture().equals("custom_attack")
                    && !attacker.setSourceCustomMovementLoadout(
                            List.of(30329, 30533))) {
                attacker.discard();
                return;
            }
            if (payload.fixture().equals("hit_reaction_equipment_critical")
                    && (!attacker.setSourceEquipmentSkillId(75003)
                    || !attacker.setNextEquipmentCriticalRollForTest(19))) {
                attacker.discard();
                return;
            }
            if (payload.fixture().equals("hit_reaction_equipment_feature8")) {
                attacker.setHealth(attacker.getMaxHealth() * 0.5f);
                if (!attacker.setSourceEquipmentSkillId(75007)) {
                    attacker.discard();
                    return;
                }
                // The fixture is created before the physical client mounts it.
                // Seed the intended source-client session directly; seeding the
                // still-unpiloted mech UUID would not reach the later pilot stream.
                dev.capsulearena.combat.SourceCrtRandomStreams.seedSession(
                        context.player().getUUID(), 1);
            }
            if (payload.fixture().equals("hit_reaction_equipment_feature13")) {
                attacker.setHealth(attacker.getMaxHealth() * 0.35f);
                if (!attacker.setSourceEquipmentSkillId(75005)) {
                    attacker.discard();
                    return;
                }
            }
            if (payload.fixture().equals("hit_reaction_equipment_feature17")
                    && !attacker.setSourceEquipmentSkillId(75008)) {
                attacker.discard();
                return;
            }
            if ((payload.fixture().equals("server_rush")
                    || payload.fixture().equals("default_rush")
                    || payload.fixture().equals("action_carrier")
                    || payload.fixture().equals("special_melee")
                    || payload.fixture().equals("special_ranged")
                    || payload.fixture().equals("special_ranged_flight")
                    || payload.fixture().equals("special_ranged_miss")
                    || payload.fixture().equals("special_map_weapon")
                    || payload.fixture().equals("contact_far_special")
                    || payload.fixture().equals("hit_reaction_equipment_feature13"))
                    && !attacker.setSourceSpForTest(30_000)) {
                attacker.discard();
                return;
            }
            context.player().startRiding(attacker, true);
            if(payload.fixture().equals("default_rush")
                    &&context.player() instanceof net.minecraft.server.level.ServerPlayer pilot){
                // A reused media world may retain spectator mode. Arrange a
                // normal player for real hotbar input; the scenario restores it.
                pilot.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            }
            if (payload.fixture().equals("combat_controls") && !attacker.setSourceCombatItem(51020, 1)) {
                context.player().stopRiding();
                attacker.discard();
                return;
            }
            if (payload.fixture().equals("combat_item_warp")) {
                dev.capsulearena.combat.SourceCombatItemWarpRuntime
                        .seedSessionForTest(context.player().getUUID(), 1);
                if (!attacker.setSourceCombatItem(51002, 1)) {
                    context.player().stopRiding();
                    attacker.discard();
                    return;
                }
            }
            if (payload.fixture().equals("combat_item_feature8")
                    || payload.fixture().equals("combat_item_feature51")) {
                dev.capsulearena.combat.SourceCrtRandomStreams.seedSession(
                        context.player().getUUID(), 1);
                int itemId = payload.fixture().equals("combat_item_feature8")
                        ? 51018 : 51020;
                if (!attacker.setSourceCombatItem(itemId, 1)) {
                    context.player().stopRiding();
                    attacker.discard();
                    return;
                }
            }
            if (payload.fixture().equals("hit_reaction_equipment_feature17")) {
                var respawnAuthority = java.util.UUID.fromString(
                        "7f8a8e2a-0c6e-4d76-9e44-2b28c6d78e01");
                if (!attacker.bindSourceBattleRespawnCarrier(
                        new dev.capsulearena.battle.SourceBattleRespawnRuntime.RoomCarrier(
                                respawnAuthority, 3, -1, -1, 0))) {
                    attacker.discard();
                    return;
                }
                attacker.queueSourceBattleRespawnAdmission(respawnAuthority, 1);
                attacker.setHealth(0.0f);
                attacker.die(attacker.damageSources().genericKill());
            }

            if (payload.fixture().equals("combat_item_flash")) {
                UnitEntity remoteAttacker = createFixtureMachine(
                        context.player(), "10001", 0.0, -4.0);
                if (remoteAttacker == null) return;
                remoteAttacker.setYRot(0.0f);
                if (!remoteAttacker.toggleSourceLockOn()
                        || remoteAttacker.getLockedTargetId() != attacker.getId()
                        || !remoteAttacker.setSourceCombatItem(51006, 1)
                        || !remoteAttacker.tryUseSourceCombatItem()) {
                    remoteAttacker.discard();
                }
            } else if (payload.fixture().equals("combat_item_feature8")
                    || payload.fixture().equals("combat_item_feature51")) {
                double distance = payload.fixture().equals("combat_item_feature8")
                        ? 5.0 : 8.0;
                UnitEntity target = createFixtureMachine(
                        context.player(), "10001", 0.0, distance);
                makeFixtureMachineDurable(target);
                if (target != null
                        && payload.fixture().equals("combat_item_feature51")
                        && (!attacker.toggleSourceLockOn()
                        || attacker.getLockedTargetId() != target.getId())) {
                    target.discard();
                }
            } else if (payload.fixture().equals("special_target_camera")) {
                makeFixtureMachineDurable(attacker);
                // Keep the victim off the remote attacker's exact forward axis so
                // SetAssailantLookAtRotate receives a real non-zero source angle,
                // while remaining inside the 1.5-block victim collision width so
                // the actual ranged trace (not a test-only target setter) binds it.
                UnitEntity remoteAttacker=createFixtureMachine(context.player(),"10002",-0.5,-4.0);
                makeFixtureMachineDurable(remoteAttacker);
                if(remoteAttacker!=null) {
                    remoteAttacker.setYRot(0.0f);
                    if(!remoteAttacker.setSourceSpForTest(30_000))remoteAttacker.discard();
                    else remoteAttacker.getAttackFSM().tryAttack(3);
                }
            } else if (payload.fixture().equals("funnel_steal")) {
                attacker.setNoGravity(true);
                var target = createFixtureMachine(context.player(), "10074", 0.0,
                        dev.capsulearena.combat.ArenaCombatSpatialAdapter.toMinecraftRange(2400));
                if (target != null) {
                    target.setNoGravity(false);
                    target.setHealth(target.getMaxHealth() * .7f);
                    target.setSourceSpForTest(20000);
                    if (payload.unitId().equals("10238")) {
                        // Distinct literal first-CS types must cross the real
                        // existing loadout synchronization path before input.
                        if (!attacker.setSourceCustomMovementLoadout(java.util.List.of(30500))
                                || !target.setSourceCustomMovementLoadout(java.util.List.of(30468)))
                            throw new IllegalStateException("stolen stat fixture CS loadout rejected");
                    }
                }
            } else if (payload.fixture().equals("long_sight")) {
                // Reuse the same loaded world for a real input/server-sync
                // regression beyond vanilla's AI visibility cap. No direct
                // lock setter or pre-installed Sight option is permitted.
                UnitEntity target = createFixtureMachine(context.player(), "10001", 0.0, 132.0);
                if (target != null) target.setNoGravity(false);
            } else if (payload.fixture().equals("active_main_funnel")) {
                // A normal type-2 actor reselects after each ATTACK_POINT from
                // the literal <=1200 owner-origin pilot search. The older
                // 2400-unit flight fixture cannot promise repeated same-target
                // attacks. Keep that old far-range lane unchanged.
                createFixtureMachine(context.player(), "10001", 0.0,
                        dev.capsulearena.combat.ArenaCombatSpatialAdapter.toMinecraftRange(800));
            } else if(payload.fixture().equals("funnel_lifecycle") ||payload.fixture().equals("fang_lifecycle")) {
                // Natural HP, alive target inside the literal type2 acquire
                // radius. No invulnerability/damage/actor-state/ammo helpers.
                createFixtureMachine(context.player(),"10001",0.0,
                        dev.capsulearena.combat.ArenaCombatSpatialAdapter.toMinecraftRange(800));
            } else if (payload.fixture().equals("homing_missile")
                    || payload.fixture().equals("physical_projectile")
                    || payload.fixture().equals("custom_attack")
                    || payload.fixture().equals("funnel")
                    || payload.fixture().equals("remote_melee")) {
                attacker.setNoGravity(true);
                // Preserve the flight fixture's 2400 source-unit distance
                // across the removal of the old independent combat compression.
                UnitEntity target = createFixtureMachine(context.player(), "10001", 0.0,
                        dev.capsulearena.combat.ArenaCombatSpatialAdapter.toMinecraftRange(2400));
                // An unpiloted noGravity mech interprets that flag as hover input.
                // Keep this stationary flight target on the same real floor as the pilot.
                if (target != null) target.setNoGravity(false);
            } else if (payload.fixture().equals("special_ranged_miss")) {
                // Deliberately no target: input disable follows the attack event,
                // not a successful hit or the cinematic hurt-status assignment.
            } else if (payload.fixture().equals("server_rush")||payload.fixture().equals("default_rush")) {
                attacker.setNoGravity(true);
                UnitEntity target = createFixtureMachine(
                        context.player(), "10001", 0.0, 10.0);
                makeFixtureMachineDurable(target);
                if (target != null) target.setNoGravity(true);
            } else if (payload.fixture().equals("pilot_input_pair")) {
                UnitEntity other = createFixtureMachine(context.player(), payload.unitId(), 8.0, 0.0);
                if (other != null) {
                    other.setWeaponSlot(2);
                    other.setTestFixtureGeneration(payload.generation());
                }
            } else if (payload.fixture().equals("combat_controls")) {
                attacker.setNoGravity(true);
                // Unit 10005's 70006 precision-sniper skill is slot-0 in the
                // native activation bank. Admit that SP stage so the physical
                // test observes effective (1+0.9)x1.2 reload, not an inactive
                // passive with the same equipment id.
                attacker.setSourceSpForTest(10_000);
                UnitEntity target = createFixtureMachine(context.player(), "10001", 0.0, 11.0);
                if (target != null) target.setNoGravity(true);
            } else if (payload.fixture().equals("hit_reaction")
                    || payload.fixture().equals("hit_reaction_large")
                    || payload.fixture().equals("hit_reaction_skill")
                    || payload.fixture().equals("hit_reaction_resistance")
                    || payload.fixture().equals("hit_reaction_equipment")
                    || payload.fixture().equals("hit_reaction_equipment_critical")
                    || payload.fixture().equals("hit_reaction_equipment_vaccine")
                    || payload.fixture().equals("hit_reaction_equipment_feature8")
                    || payload.fixture().equals("hit_reaction_equipment_feature13")
                    || payload.fixture().equals("hit_reaction_equipment_feature17")) {
                attacker.setNoGravity(true);
                UnitEntity target = createFixtureMachine(context.player(),
                        payload.fixture().equals("hit_reaction_large") ? "10043"
                                : payload.fixture().equals("hit_reaction_skill") ? "17017"
                                : payload.fixture().equals("hit_reaction_resistance") ? "15006"
                                : "10001",
                        0.0, 4.0);
                if (target != null) {
                    // An unpiloted unit interprets NoGravity as sustained hover
                    // input. Keep hit-reaction targets on the real ground plane.
                    target.setNoGravity(false);
                    target.setDeltaMovement(Vec3.ZERO);
                    if (payload.fixture().equals("hit_reaction")) {
                        var maxHealth = target.getAttribute(Attributes.MAX_HEALTH);
                        if (maxHealth != null) maxHealth.setBaseValue(5000.0);
                        target.setHealth(5000.0f);
                    }
                    // Exact-damage fixtures isolate resistance/skill integer
                    // order. Face only those targets toward the attacker so
                    // class 1 does not mix in the independent class-2 2x packet
                    // multiplier. The base hit-reaction fixture intentionally
                    // stays class 2 to verify knockdown_back rendering.
                    if (payload.fixture().equals("hit_reaction_resistance")
                            || payload.fixture().equals("hit_reaction_equipment")
                            || payload.fixture().equals("hit_reaction_equipment_critical")
                            || payload.fixture().equals("hit_reaction_equipment_feature8")
                            || payload.fixture().equals("hit_reaction_equipment_feature13")) {
                        target.setYRot(180.0f);
                    }
                    if (payload.fixture().equals("hit_reaction_skill")) {
                        target.setHealth(target.getMaxHealth() * 0.8f);
                        // 70053 is the second native activation slot; preserve
                        // its SP latch before testing the HP<=80% resistance.
                        target.setSourceSpForTest(20_000);
                    }
                    if (payload.fixture().equals("hit_reaction_resistance")) {
                        // 70008 is the first native activation slot for the
                        // beam-resistant target; 70008 is slot-1 after the
                        // unconditional 70035 slot-0 reference.
                        target.setSourceSpForTest(20_000);
                    }
                    if (payload.fixture().equals("hit_reaction_equipment")
                            && !target.setSourceEquipmentSkillId(75006)) {
                        target.discard();
                    }
                    if (payload.fixture().equals("hit_reaction_equipment_vaccine")
                            && (!target.applySourceStatusEffect(3220036)
                            || !target.applySourceStatusEffect(3220039)
                            || !target.setSourceEquipmentSkillId(75001))) {
                        target.discard();
                    }
                }
            } else if (payload.fixture().equals("guard_depletion")) {
                attacker.setNoGravity(true);
            } else if (payload.fixture().equals("type3_shield")) {
                attacker.setNoGravity(true);
                UnitEntity target = createFixtureMachine(
                        context.player(), "14020", 0.0, 10.0);
                // An unpiloted NoGravity mech produces hover input; the shot aims at it on the ground.
                if (target != null) target.setNoGravity(false);
            } else if (payload.fixture().equals("type3_shield_custom")) {
                attacker.setNoGravity(true);
                UnitEntity target = createFixtureMachine(
                        context.player(), "10058", 0.0, 10.0);
                if (target != null) {
                    target.setNoGravity(false);
                    target.setYRot(180.0f);
                    if (!target.setSourceCustomMovementLoadout(List.of(30413))) {
                        target.discard();
                    }
                }
            } else if(payload.fixture().equals("named_missile_hit") || payload.fixture().equals("deployed_weapon_hit")) {
                createFixtureMachine(context.player(),"10001",0.0,
                        dev.capsulearena.combat.ArenaCombatSpatialAdapter.toMinecraftRange(1200));
            } else if(payload.fixture().equals("named_missile_miss")) {
                // Explicit empty scene: do not manufacture a target or return.
            } else if (payload.fixture().equals("advanced_projectile")) {
                attacker.setNoGravity(true);
                UnitEntity target = createFixtureMachine(context.player(), "10001", 0.0,
                        dev.capsulearena.combat.ArenaCombatSpatialAdapter.toMinecraftRange(1760));
                // An unpiloted NoGravity mech produces hover input; leave this
                // target on the real ground and aim through the actual camera.
                if (target != null) target.setNoGravity(false);
            } else if(payload.fixture().equals("source_multi_pair")) {
                createFixtureMachine(context.player(),"10001",0,10);
                createFixtureMachine(context.player(),"10001",0,22);
            } else if(payload.fixture().equals("source_multi_shield_pair")) {
                var shield=createFixtureMachine(context.player(),"14020",0,10);
                var onward=createFixtureMachine(context.player(),"14020",0,22);
                if(shield!=null)shield.getAttackFSM().trySelectWeapon(1);
                // Same real source body/collision height on the beam line.
                // Disabled slot0 may be rejected by the source selector;
                // retain that real result, never force a no-guard flag.
                if(onward!=null)onward.getAttackFSM().trySelectWeapon(0);
            } else if (payload.fixture().equals("beam_rifle")) {
                createFixtureMachine(context.player(), "10001", 0.0, 10.0);
            } else if (payload.fixture().equals("terrain_decal")) {
                // A real type-6 source beam ending over the flat fixture plane.
                // The client must admit the independent terrain scene object;
                // the projectile carrier is deliberately short-lived.
                var slot = attacker.getAttackFSM().getWeaponSlot(1);
                var projectile = dev.capsulearena.ModEntities.PROJECTILE.get().create(attacker.level());
                if (projectile != null && slot != null) {
                    var start = attacker.position().add(0.0, 1.0, 0.5);
                    var end = attacker.position().add(0.0, 1.0, 8.0);
                    projectile.configureBeam(attacker, slot, start, end, -1, true);
                    projectile.addTag("arena_bare_metal_fixture");
                    projectile.setNoGravity(true);
                    attacker.level().addFreshEntity(projectile);
                }
            } else if (payload.fixture().equals("contact_far") || payload.fixture().equals("contact_far_special")) {
                makeFixtureMachineDurable(createFixtureMachine(context.player(),"10001",0,payload.fixture().equals("contact_far_special")?80:50));
            } else if (payload.fixture().equals("special_ranged_flight")) {
                makeFixtureMachineDurable(createFixtureMachine(context.player(),"10001",0.0,28.0));
                Cow cinematicMob=createFixtureCow(attacker,1.0,27.0);
                if(cinematicMob!=null)cinematicMob.setNoAi(false);
            } else if (payload.fixture().equals("special_melee")
                    || payload.fixture().equals("special_melee_empty_sp")) {
                makeFixtureMachineDurable(createFixtureMachine(
                        context.player(), UnitRegistry.effectiveDefaultUnitId(), 0.0, 22.0));
                createFixtureCow(context.player(), 3.0, 25.0);
            } else if (payload.fixture().equals("normal_melee")) {
                createFixtureHostile(context.player(), 0.0, 9.0);
            } else if (payload.fixture().equals("normal_melee_unit")) {
                createFixtureMachine(context.player(), "10001", 0.0, 9.0);
            } else if (payload.fixture().equals("same_ani_melee_unit")) {
                // Weapon41172 has no authored tracking action. Keep the live
                // target in the same source-backed contact envelope used by
                // the server GameTest; do not grant range or teleport combat.
                createFixtureMachine(context.player(), "10001", 0.0, 3.0);
            } else if (payload.fixture().equals("visual_melee_no_target")
                    || payload.fixture().equals("visual_deployed_transform")
                    || payload.fixture().equals("content_actor_inputs")
                    || payload.fixture().equals("visual_boost_no_target")) {
                // Deterministic pure-render fixture: source melee action and
                // CSwordLight run without lock/tracking target acquisition.
            } else if (payload.fixture().equals("normal_melee_side")) {
                createFixtureHostile(context.player(), 7.5, 6.0);
            } else if (payload.fixture().equals("normal_melee_back")) {
                createFixtureHostile(context.player(), 0.0, -9.0);
            } else if (payload.fixture().equals("normal_melee_above")) {
                Husk target = createFixtureHostile(context.player(), 0.0, 9.0);
                if (target != null) {
                    target.setPos(target.getX(), target.getY() + 3.0, target.getZ());
                    target.setNoGravity(true);
                }
            } else if (payload.fixture().equals("action_carrier")) {
                attacker.setNoGravity(true);
                UnitEntity target = createFixtureMachine(
                        context.player(), "10001", 0.0, 4.0);
                makeFixtureMachineDurable(target);
            } else if (payload.fixture().equals("unit_sp_mode3")) {
                // Both units must settle onto the same floor before key 2 fires.
                // The mounted movement controller resets attacker noGravity;
                // pinning only the unmounted target leaves it at the saved
                // rider's elevated Y and turns this SP fixture into a ray miss.
                UnitEntity target = createFixtureMachine(
                        context.player(), "10001", 0.0, 8.0);
                if (target != null) {
                    if (!target.setSourceCustomMovementLoadout(List.of(30299))) {
                        target.discard();
                    }
                }
            } else {
                UnitEntity target = createFixtureMachine(
                        context.player(), UnitRegistry.effectiveDefaultUnitId(), 0.0, 4.0);
                if (payload.fixture().equals("special_ranged")
                        || payload.fixture().equals("special_map_weapon")) {
                    makeFixtureMachineDurable(target);
                }
                if (payload.fixture().equals("special_ranged")) {
                    // Contact-centered source 300/40 sphere, not the old 4-block AABB.
                    Cow cinematicMob = createFixtureCow(attacker, 1.0, 3.0);
                    if (cinematicMob != null) cinematicMob.setNoAi(false);
                } else if (payload.fixture().equals("special_map_weapon")) {
                    // The map box pierces the first mech. The former x=2/z=4
                    // cow silently required the old, incorrect explosion sphere.
                    createFixtureCow(attacker, 0.0, 12.0);
                    createFixtureCow(attacker, 3.0, 4.0);
                } else {
                    createFixtureCow(context.player(), 2.0, 4.0);
                }
            }
            if(rotated && context.player().level() instanceof net.minecraft.server.level.ServerLevel level){
                dev.capsulearena.test.ArenaTestFixtures.requireDedicatedWorld(level);
                double ox=attacker.getX(),oz=attacker.getZ();
                for(var fixture:level.getAllEntities())if(!fixture.isRemoved()&&fixture.getTags().contains(dev.capsulearena.test.ArenaTestFixtures.TAG)){
                    double dx=fixture.getX()-ox,dz=fixture.getZ()-oz;
                    fixture.setPos(ox-dz,fixture.getY(),oz+dx);fixture.setYRot(fixture.getYRot()+90f);
                }
                if(context.player() instanceof net.minecraft.server.level.ServerPlayer pilot)
                    pilot.connection.teleport(pilot.getX(),pilot.getY(),pilot.getZ(),90f,0f);
            }
            if(finish && context.player().level() instanceof net.minecraft.server.level.ServerLevel level){
                dev.capsulearena.test.ArenaTestFixtures.requireDedicatedWorld(level);
                for(var fixture:level.getAllEntities())
                    if(!fixture.isRemoved()&&fixture!=attacker&&fixture instanceof UnitEntity unit
                            &&fixture.getTags().contains(dev.capsulearena.test.ArenaTestFixtures.TAG))unit.setHealth(1.0f);
            }
        });
    }

    /** Where ground_fall_ledge placed its ledge, so the clear removes exactly those blocks. */
    private static net.minecraft.core.BlockPos groundFallLedgeOrigin;
    /** How far above the rider's unit fall_pillar places its platform. */
    private static final int FALL_PILLAR_HEIGHT = 48;
    /** The blocks fall_pillar replaced, restored by its clear. */
    private static final java.util.Map<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>
            fallPillar = new java.util.LinkedHashMap<>();
    /** The blocks flight_terrain_floor replaced, restored by its clear. */
    private static final java.util.Map<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>
            flightTerrainFloor = new java.util.LinkedHashMap<>();

    private static UnitEntity createFixtureMachine(LivingEntity origin, String unitId,
                                                      double offsetX, double offsetZ) {
        return createFixtureMachine(origin,unitId,offsetX,offsetZ,actor->{});
    }
    private static UnitEntity createFixtureMachine(LivingEntity origin, String unitId,
                                                      double offsetX, double offsetZ,java.util.function.Consumer<UnitEntity> beforeAdd) {
        return createFixtureMachine(origin,unitId,offsetX,offsetZ,beforeAdd,false);
    }

    private static UnitEntity createFixtureMachine(LivingEntity origin, String unitId,
            double offsetX, double offsetZ, java.util.function.Consumer<UnitEntity> beforeAdd, boolean deployedForm) {
        UnitEntity machine = ModEntities.UNIT_ENTITY.get().create(origin.level());
        if (machine == null) return null;
        machine.setPos(origin.getX() + offsetX, origin.getY(), origin.getZ() + offsetZ);
        machine.setYRot(0.0f);
        if (deployedForm) {
            if (!machine.initializeDeployedForm(unitId)) return null;
        } else machine.setUnitId(unitId);
        beforeAdd.accept(machine);
        machine.addTag("arena_bare_metal_fixture");
        return origin.level().addFreshEntity(machine) ? machine : null;
    }

    private static void makeFixtureMachineDurable(UnitEntity target) {
        if (target == null) return;
        var maximumHealth = target.getAttribute(Attributes.MAX_HEALTH);
        if (maximumHealth != null) maximumHealth.setBaseValue(5000.0);
        target.setHealth(5000.0f);
    }

    private static Cow createFixtureCow(LivingEntity origin, double offsetX, double offsetZ) {
        Cow cow = EntityType.COW.create(origin.level());
        if (cow == null) return null;
        cow.setPos(origin.getX() + offsetX, origin.getY(), origin.getZ() + offsetZ);
        var maxHealth = cow.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth != null) maxHealth.setBaseValue(1000.0);
        cow.setHealth(1000.0f);
        cow.setNoAi(true);
        cow.setPersistenceRequired();
        cow.addTag("arena_bare_metal_fixture");
        return origin.level().addFreshEntity(cow) ? cow : null;
    }

    private static Husk createFixtureHostile(LivingEntity origin, double offsetX, double offsetZ) {
        Husk hostile = EntityType.HUSK.create(origin.level());
        if (hostile == null) return null;
        hostile.setPos(origin.getX() + offsetX, origin.getY(), origin.getZ() + offsetZ);
        var maxHealth = hostile.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth != null) maxHealth.setBaseValue(1000.0);
        var armor = hostile.getAttribute(Attributes.ARMOR);
        if (armor != null) armor.setBaseValue(0.0);
        var armorToughness = hostile.getAttribute(Attributes.ARMOR_TOUGHNESS);
        if (armorToughness != null) armorToughness.setBaseValue(0.0);
        hostile.setHealth(1000.0f);
        hostile.setNoAi(true);
        hostile.setPersistenceRequired();
        hostile.addTag("arena_bare_metal_fixture");
        return origin.level().addFreshEntity(hostile) ? hostile : null;
    }
}
