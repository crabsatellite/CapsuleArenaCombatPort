package dev.capsulearena.battle;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import dev.capsulearena.ModEntities;
import dev.capsulearena.ModItems;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.hud.SourceUnitCatalog;
import dev.capsulearena.network.HangarReplyPayload;
import dev.capsulearena.network.HangarSelectPayload;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Persistent overworld deployment. No room factory, deletion-on-logout or free swap. */
public final class WorldMechService {
    private record Admission(HangarReplyPayload reply, long nextTick) {}
    private static final Map<UUID, Admission> LAST = new HashMap<>();
    public static boolean holdsKit(Player player) { return kitHand(player) != null; }
    private static InteractionHand kitHand(Player player) {
        for (var hand : InteractionHand.values())
            if (player.getItemInHand(hand).is(ModItems.MECH_ASSEMBLY_KIT.get())) return hand;
        return null;
    }
    public static HangarReplyPayload select(ServerPlayer player, HangarSelectPayload request) {
        var previous = LAST.get(player.getUUID());
        if (previous != null && previous.reply().request().equals(request.request()))
            return previous.reply().unitId() == request.unitId() ? previous.reply() : reply(request, 2, -1);
        if (!player.isAlive() || player.isSpectator()) return reply(request, 1, -1);
        if (SourceRoomService.isMember(player) || player.getVehicle() != null) return reply(request, 3, -1);
        var hand = kitHand(player);
        if (hand == null) return reply(request, 8, -1);
        if (SourceUnitCatalog.world().entry(request.unitId()) == null
                || UnitRegistry.getUnit(Integer.toString(request.unitId())) == null) return reply(request, 2, -1);
        var level = player.serverLevel();
        if (previous != null && level.getGameTime() < previous.nextTick()) return reply(request, 6, -1);
        var suit = ModEntities.UNIT_ENTITY.get().create(level);
        if (suit == null) return reply(request, 5, -1);
        if(!suit.initializeDeployedForm(Integer.toString(request.unitId()))){
            suit.discard();return reply(request,5,-1);
        }
        suit.setNoAi(true); suit.setPersistenceRequired();
        suit.moveTo(player.getX(), player.getY(), player.getZ(), player.getYRot(), 0);
        if (!level.getWorldBorder().isWithinBounds(suit.getBoundingBox())
                || !level.noCollision(player, suit.getBoundingBox())) {
            suit.discard(); return reply(request, 4, -1);
        }
        if (!level.addFreshEntity(suit)) { suit.discard(); return reply(request, 5, -1); }
        if (!player.startRiding(suit, true)) { suit.discard(); return reply(request, 5, -1); }
        // All fallible steps have committed. Replayed requests return this same ACK.
        player.getItemInHand(hand).shrink(1);
        suit.getPersistentData().putUUID("ArenaWorldAssembler", player.getUUID());
        var result = reply(request, 0, suit.getId());
        LAST.put(player.getUUID(), new Admission(result, level.getGameTime() + 10));
        return result;
    }
    /** No item consumed for full HP, dead/removed suits, bots, or mode-owned actors. */
    public static boolean repair(UnitEntity suit, Player player, InteractionHand hand) {
        if (suit.level().isClientSide || !suit.isAlive() || suit.isRemoved() || suit.isSourceRespawning()
                || suit.hasSourceRoomBinding() || suit.isPracticeBot()
                || !player.isAlive() || player.isSpectator() || !player.getItemInHand(hand).is(Items.IRON_INGOT)) return false;
        float next = WorldMechRules.repairedHealth(suit.getHealth(), suit.getMaxHealth());
        if (!(next > suit.getHealth())) return false;
        suit.setHealth(next);
        if (!player.isCreative()) player.getItemInHand(hand).shrink(1);
        return true;
    }
    public static void forget(UUID player) { LAST.remove(player); }
    private static HangarReplyPayload reply(HangarSelectPayload p, int status, int entity) {
        return new HangarReplyPayload(p.request(), p.unitId(), status, entity);
    }
    private WorldMechService() {}
}
