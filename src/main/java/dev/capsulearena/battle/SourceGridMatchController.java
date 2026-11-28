package dev.capsulearena.battle;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import java.util.*;

/** Actual raw6 contact/environment/cycle and dead selection. Public room,
 * automatic modifiers, native scene/HUD and original parity remain separate. */
public final class SourceGridMatchController extends SourceBattleMatchController {
    public record Sortie(String rootUnitId,Map<String,SourceBattleLifeRuntime.UnitCarrier> forms) {
        public Sortie {
            if(rootUnitId==null || forms==null || !forms.containsKey(rootUnitId)
                    || forms.entrySet().stream().anyMatch(e->e.getKey()==null || e.getValue()==null))
                throw new IllegalArgumentException("explicit Grid sortie/root/forms required");
            forms=Map.copyOf(forms);
        }
    }
    private final Map<UUID,List<Sortie>> sorties=new LinkedHashMap<>();
    private final Map<UUID,Integer> contactDeathSequences=new LinkedHashMap<>();
    private final Map<UUID,Integer> shipIds=new LinkedHashMap<>();
    private final Map<UUID,Long> revisions=new LinkedHashMap<>();
    private final Map<UUID,String> lifecycles=new LinkedHashMap<>();
    private final Map<UUID,SourceGridView> published=new LinkedHashMap<>();
    public SourceGridMatchController(ServerLevel level,int duration,int occupiedCount) {
        super(level,new SourceGridMatchSession(UUID.randomUUID(),duration,occupiedCount));
    }
    @Override public SourceGridMatchSession session() {return (SourceGridMatchSession)super.session();}
    @Override public UnitEntity spawn(UUID pilot,int team,String id,SourceBattleLifeRuntime.UnitCarrier unit,Vec3 at,float yaw) {return null;}
    @Override public UnitEntity spawn(UUID pilot,int team,String id,Map<String,SourceBattleLifeRuntime.UnitCarrier> forms,Vec3 at,float yaw) {return null;}
    public UnitEntity spawnBanks(UUID pilot,int team,List<Sortie> banks,int active,Vec3 at,float yaw) {
        if(pilot==null || sorties.containsKey(pilot) || banks==null || banks.isEmpty() || banks.size()>4
                || banks.stream().anyMatch(Objects::isNull) || active<0 || active>=banks.size()
                || banks.stream().anyMatch(b->SourceRoomUnitBanks.bank(b.rootUnitId())==null
                    || b.forms().keySet().stream().anyMatch(id->UnitRegistry.getUnit(id)==null)))return null;
        var snapshot=List.copyOf(banks);
        if(!session().prepareBanks(pilot,snapshot.stream().map(b->b.forms().get(b.rootUnitId())).toList(),active))return null;
        sorties.put(pilot,snapshot);var chosen=snapshot.get(active);
        var entity=super.spawn(pilot,team,chosen.rootUnitId(),chosen.forms(),at,yaw);
        if(entity==null){sorties.remove(pilot);session().abandonPreparation(pilot);}return entity;
    }
    /** Explicit resolved modifiers only. BYTE wrap precedes count cap. The
     * MC deadline adapter cannot represent native negative7-reduction delays. */
    public boolean prepareSourceShipSelection(UUID pilot,int shipId,int countBonus,int reductionByte) {
        var ship=SourceTagShipData.profile(shipId);
        if(ship==null || reductionByte<0 || reductionByte>7)return false;
        var carrier=new SourceGridSelectionRuntime.Carrier(Math.min((ship.tagCountByteRaw()+countBonus)&255,10),reductionByte);
        if(!session().prepareSelectionCarrier(pilot,carrier))return false;
        shipIds.put(pilot,shipId);return true;
    }
    @Override public SourceBattleRespawnRuntime.RoomCarrier respawnCarrierFor(UnitEntity entity) {
        var room=super.respawnCarrierFor(entity);var c=session().selectionCarrier(pilotFor(entity));
        return room==null || c==null?room:new SourceBattleRespawnRuntime.RoomCarrier(room.authorityId(),6,
                room.activeUnitByteARaw(),room.activeUnitByteBRaw(),c.respawnReductionByteRaw());
    }
    /** Returns native reject codes or -1 for additional MC ownership/stale gates.
     * Selection must be admitted by the same server-authoritative passenger. */
    public int requestPilotSelection(net.minecraft.server.level.ServerPlayer player,UUID round,long revision,
                                     int sequence,int expectedActive,int target) {
        if(player==null || !(player.getVehicle() instanceof UnitEntity entity)
                || entity.sourceGridController()!=this || entity.getControllingPassenger()!=player
                || entityFor(player.getUUID())!=entity || !entity.isSourceRespawning())return -1;
        var pilot=player.getUUID();var view=viewFor(pilot);
        if(view==null || !view.authority().equals(round) || view.revision()!=revision)return -1;
        int rejection=session().selectionRejection(round,pilot,sequence,expectedActive,target,level().getGameTime());
        if(rejection!=0)return rejection;
        var allocation=session().selectDeadBank(round,pilot,sequence,expectedActive,target,level().getGameTime());
        if(allocation==null || !completeSelectedGridRespawn(pilot,allocation)) {close();return -1;}
        return 0;
    }
    public SourceGridView viewFor(UUID pilot) {
        var p=session().participant(pilot);var stock=session().stock(pilot);var entity=entityFor(pilot);var banks=sorties.get(pilot);
        if(p==null || stock==null || entity==null || banks==null)return null;
        String life=stock.activeBankRaw()+":"+p.deathSequence()+":"+p.destroyed()+":"+session().phase();
        if(!life.equals(lifecycles.put(pilot,life)))revisions.merge(pilot,1L,Long::sum);
        var carrier=session().selectionCarrier(pilot);var rows=new ArrayList<SourceGridView.Bank>();
        for(int i=0;i<banks.size();i++){var b=stock.banks().get(i);rows.add(new SourceGridView.Bank(Integer.parseInt(banks.get(i).rootUnitId()),b.hpRaw(),b.root().fullHpRaw()));}
        return new SourceGridView(session().authorityId(),pilot,entity.getUUID(),revisions.get(pilot),session().phase().ordinal(),
                stock.activeBankRaw(),stock.countByteRaw(),stock.resetFlag(),p.destroyed() && entity.isSourceRespawning(),
                p.deathSequence(),carrier==null?0:carrier.countByteRaw(),session().selectionWaitSeconds(pilot,Math.floorDiv(level().getGameTime(),20)),
                shipIds.getOrDefault(pilot,0),rows);
    }
    @Override protected void publishState() {
        for(var pilot:List.copyOf(sorties.keySet())){
            var entity=entityFor(pilot);var player=level().getServer().getPlayerList().getPlayer(pilot);
            if(player==null || player.getVehicle()!=entity || entity.getControllingPassenger()!=player){published.remove(pilot);continue;}
            var view=viewFor(pilot);
            if(view!=null && !view.equals(published.get(pilot))){
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                        new dev.capsulearena.network.GridSnapshotPayload(dev.capsulearena.network.GridSnapshotPayload.NONE,0,view));
                published.put(pilot,view);
            }
        }
    }
    @Override public void onSourceContactDestroyed(UnitEntity victim) {
        var pilot=pilotFor(victim);
        if(pilot!=null && !victim.isAlive() && !victim.isSourceRespawning() && session().phase()==SourceBattleSession.Phase.RUNNING)
            contactDeathSequences.put(pilot,victim.getSourceRespawnSequence()+1);
    }
    @Override protected SourceBattleLifeRuntime.UnitCarrier activeFormCarrier(UUID pilot,String id,Map<String,SourceBattleLifeRuntime.UnitCarrier> ignored) {
        var s=session().stock(pilot);var banks=sorties.get(pilot);
        return s==null || banks==null?null:banks.get(s.activeBankRaw()).forms().get(id);
    }
    @Override protected void observeActiveEntity(UUID pilot,UnitEntity entity,SourceBattleLifeRuntime.UnitCarrier unit) {
        if(entity.isSourceRespawning()) {
            int sequence=entity.getSourceRespawnSequence();
            var origin=contactDeathSequences.getOrDefault(pilot,-1)==sequence?
                    SourceGridMatchSession.DeathOrigin.SOURCE_CONTACT:SourceGridMatchSession.DeathOrigin.ENVIRONMENT;
            if(session().death(session().authorityId(),pilot,sequence,origin,level().getGameTime()))contactDeathSequences.remove(pilot);
        } else {
            var s=session().stock(pilot);long full=s.banks().get(s.activeBankRaw()).root().fullHpRaw();
            session().observeActiveHp(session().authorityId(),pilot,Math.round(Math.clamp((double)entity.getHealth()/entity.getMaxHealth(),0,1)*full));
        }
    }
    @Override protected String respawnUnitId(UUID pilot,String ignored) {
        var s=session().stock(pilot);var banks=sorties.get(pilot);
        return s==null || banks==null?null:banks.get(s.activeBankRaw()).rootUnitId();
    }
    @Override public void close(){super.close();sorties.clear();contactDeathSequences.clear();shipIds.clear();revisions.clear();lifecycles.clear();published.clear();}
}
