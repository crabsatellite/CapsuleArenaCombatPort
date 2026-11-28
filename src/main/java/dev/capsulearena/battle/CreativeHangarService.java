package dev.capsulearena.battle;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import dev.capsulearena.ModEntities;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.hud.SourceUnitCatalog;
import dev.capsulearena.network.HangarReplyPayload;
import dev.capsulearena.network.HangarSelectPayload;
import java.util.*;

/** Explicit Minecraft creative sandbox admission. Native room/unlocks stay separate.
 * One owned suit per player; never deletes a pre-existing/unowned suit or fixture. */
public final class CreativeHangarService {
    private static final String OWNER = "ArenaCreativeHangarOwner";
    private record Owned(UnitEntity suit,int nextTick) {}
    private static final Map<UUID,Owned> OWNED = new HashMap<>();
    private CreativeHangarService() {}
    public static HangarReplyPayload select(ServerPlayer player,HangarSelectPayload request) {
        var old=OWNED.get(player.getUUID()); int status=0;
        var entry=SourceUnitCatalog.bundled().entry(request.unitId());
        if (!player.isCreative() || !player.isAlive() || player.isSpectator()) status=1;
        else if (SourceRoomService.isMember(player)) status=3;
        else if (entry==null || !entry.catalogEnabled() || UnitRegistry.getUnit(Integer.toString(request.unitId()))==null) status=2;
        else if (player.getVehicle()!=null && (old==null || player.getVehicle()!=old.suit)) status=3;
        else if (old!=null && (old.suit.hasSourceRoomBinding() || old.suit.getPassengers().stream().anyMatch(p -> p!=player))) status=3;
        else if (old!=null && player.tickCount < old.nextTick) status=6;
        if (status!=0) return reply(request,status,-1);
        var level=player.serverLevel(); var candidate=ModEntities.UNIT_ENTITY.get().create(level);
        if (candidate==null) return reply(request,5,-1);
        if(!candidate.initializeDeployedForm(Integer.toString(request.unitId()))){candidate.discard();return reply(request,5,-1);}
        candidate.setNoAi(true);
        candidate.moveTo(player.getX(),player.getY(),player.getZ(),player.getYRot(),0);
        if (!level.getWorldBorder().isWithinBounds(candidate.getBoundingBox()) || !level.noCollision(player,candidate.getBoundingBox())) {
            candidate.discard();return reply(request,4,-1);
        }
        candidate.getPersistentData().putUUID(OWNER,player.getUUID());
        if (!level.addFreshEntity(candidate)) {candidate.discard();return reply(request,5,-1);}
        Entity previous=player.getVehicle(); player.stopRiding();
        if (!player.startRiding(candidate,true)) {
            candidate.discard();if (previous!=null) player.startRiding(previous,true);
            return reply(request,5,-1);
        }
        OWNED.put(player.getUUID(),new Owned(candidate,player.tickCount+10));
        if (old!=null) discardOwned(player.getUUID(),old.suit);
        return reply(request,0,candidate.getId());
    }
    private static HangarReplyPayload reply(HangarSelectPayload p,int status,int entityId) {return new HangarReplyPayload(p.request(),p.unitId(),status,entityId);}
    public static boolean owns(ServerPlayer player,UnitEntity suit) {
        var owned=OWNED.get(player.getUUID());return owned!=null && owned.suit==suit;
    }
    public static void release(UUID player) {var owned=OWNED.remove(player);if (owned!=null) discardOwned(player,owned.suit);}
    private static void discardOwned(UUID player,UnitEntity suit) {
        if (!suit.getPersistentData().hasUUID(OWNER) || !suit.getPersistentData().getUUID(OWNER).equals(player))
            throw new IllegalStateException("hangar cleanup ownership mismatch");
        if (suit.level() instanceof net.minecraft.server.level.ServerLevel level) {
            List<Entity> projectiles=new ArrayList<>();
            for (var entity:level.getAllEntities()) if (entity instanceof ArenaProjectileEntity p && p.getOwner()==suit) projectiles.add(entity);
            projectiles.forEach(Entity::discard);
        }
        suit.discard();
    }
}
