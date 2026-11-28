package dev.capsulearena.battle;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import java.util.*;

/** Raw7 death/next-sortie and authenticated-pilot request bridge. No full public
 * ship loadout or native tag animation is claimed. Each sortie has its R-form map.
 * Repeated roots are retained, never deduplicated into fewer source banks. */
public final class SourceTagMatchController extends SourceBattleMatchController {
    public record Sortie(String rootUnitId, Map<String, SourceBattleLifeRuntime.UnitCarrier> forms) {
        public Sortie {
            if (rootUnitId == null || forms == null || forms.entrySet().stream().anyMatch(e -> e.getKey() == null || e.getValue() == null)
                    || !forms.containsKey(rootUnitId)) throw new IllegalArgumentException("explicit sortie root/form banks required");
            forms = Map.copyOf(forms);
        }
    }
    private final Map<UUID, List<Sortie>> sorties = new LinkedHashMap<>();
    private final Map<UUID, Map<Integer,UnitEntity.SourceTagSortieState>> parked = new LinkedHashMap<>();
    private final Map<UUID,Long> revisions=new LinkedHashMap<>(), requestTicks=new LinkedHashMap<>();
    private final Map<UUID,String> lifecycle=new LinkedHashMap<>();
    private final Map<UUID,SourceTagView> published=new LinkedHashMap<>();
    private final Map<UUID,Integer> shipIds=new LinkedHashMap<>();
    /** The sortie whose banks the pilot's entity holds: a respawn onto another one is a deck change. */
    private final Map<UUID,Integer> installedBanks=new LinkedHashMap<>();
    public SourceTagMatchController(ServerLevel level, int duration, int joinedCount) {
        super(level, new SourceTagMatchSession(UUID.randomUUID(), duration, joinedCount));
    }
    @Override public SourceTagMatchSession session() { return (SourceTagMatchSession) super.session(); }
    /** No single-unit default: callers must supply ordered bank identity. */
    @Override public UnitEntity spawn(UUID pilot, int team, String id, SourceBattleLifeRuntime.UnitCarrier unit, Vec3 anchor, float yaw) { return null; }
    @Override public UnitEntity spawn(UUID pilot, int team, String id, Map<String, SourceBattleLifeRuntime.UnitCarrier> forms, Vec3 anchor, float yaw) { return null; }
    public UnitEntity spawnBanks(UUID pilot, int team, List<Sortie> banks, int activeBank, int preferredBank, Vec3 anchor, float yaw) {
        if (pilot == null || sorties.containsKey(pilot) || banks == null || banks.isEmpty() || banks.size() > 4
                || banks.stream().anyMatch(Objects::isNull) || activeBank < 0 || activeBank >= banks.size()
                || preferredBank < 0 || preferredBank >= banks.size()) return null;
        // Validate all banks before any scene mutation, not only the first one.
        // This current-source Tag deck has no historical portrait substitute.
        // Reject an unsupported root before spawning, not in the GUI renderer.
        if (banks.stream().anyMatch(b -> SourceRoomUnitBanks.bank(b.rootUnitId()) == null
                || b.forms().keySet().stream().anyMatch(id -> UnitRegistry.getUnit(id) == null))) return null;
        var snapshot = List.copyOf(banks);
        if (!session().prepareBanks(pilot, snapshot.stream().map(b -> b.forms().get(b.rootUnitId())).toList(), activeBank, preferredBank)) return null;
        sorties.put(pilot, snapshot);
        var chosen = snapshot.get(activeBank);
        // Only this sortie is attached to the initial scene. Future ones are
        // resolved against their own index, including duplicate/form collisions.
        var entity = super.spawn(pilot, team, chosen.rootUnitId(), chosen.forms(), anchor, yaw);
        if (entity == null) { sorties.remove(pilot); session().abandonPreparation(pilot); }
        else installedBanks.put(pilot, activeBank);
        return entity;
    }
    public boolean prepareTagCarrier(UUID pilot, SourceTagSwitchRuntime.Carrier carrier) {
        return carrier != null && session().prepareTagCarrier(pilot,carrier);
    }
    /** Source table identity replaces hand-entered base count/cooldown. Skills
     * must already have been resolved into explicit modifiers by the caller. */
    public boolean prepareSourceShipTagCarrier(UUID pilot, int shipId, SourceTagSwitchRuntime.Modifiers modifiers) {
        var ship=SourceTagShipData.profile(shipId);
        if(ship==null || modifiers==null || !prepareTagCarrier(pilot,ship.tagCarrier(modifiers)))return false;
        shipIds.put(pilot,shipId);return true;
    }
    /** Server API used by the real MC C2S path; native tag animation is separate.
     * Stale expected-active indices and foreign entity/round callbacks fail closed. */
    public boolean requestTag(UUID authority, UUID pilot, int expectedActiveBank, int targetBank) {
        var entity = entityFor(pilot); var stock = session().stock(pilot); var banks = sorties.get(pilot);
        var tagState=session().tagState(pilot);
        if(!session().authorityId().equals(authority) || entity == null || stock == null || banks == null
                || tagState==null || stock.activeBankRaw() != expectedActiveBank || !entity.canParkSourceTagSortie(this)
                || activeFormCarrier(pilot,entity.getUnitId(),Map.of()) == null) return false;
        var outgoing = banks.get(expectedActiveBank);
        var unit = activeFormCarrier(pilot,entity.getUnitId(),Map.of());
        if(!session().updateActiveUnit(authority,pilot,unit)) return false;
        observeActiveEntity(pilot,entity,unit);
        var snapshot = entity.captureSourceTagSortie(this,tagState.carrier().outgoingShieldRepairWordRaw());
        if(targetBank < 0 || targetBank >= banks.size()) return false;
        var incoming = banks.get(targetBank);
        if(!session().tag(authority,pilot,targetBank,level().getGameTime(),
                outgoing.forms().get(outgoing.rootUnitId()),incoming.forms().get(incoming.rootUnitId()))) return false;
        parked.computeIfAbsent(pilot,unused -> new LinkedHashMap<>()).put(expectedActiveBank,snapshot);
        // 0x663970 marks the request before ChangeUnitDeck; a refused request leaves no trace here.
        entity.noteSourceTagRequest(incoming.rootUnitId());
        if(!entity.installSourceTagSortie(this,incoming.rootUnitId(),parked.get(pilot).get(targetBank),true)) { close(); return false; }
        installedBanks.put(pilot,targetBank);
        entity.setHealth((float)(entity.getMaxHealth() * session().stock(pilot).banks().get(targetBank).hpRaw()
                / session().participant(pilot).unit().fullHpRaw()));
        revisions.merge(pilot,1L,Long::sum);
        return true;
    }
    /** Never accept a packet pilot id or a shared form-id match as ownership. */
    public boolean requestPilotTag(net.minecraft.server.level.ServerPlayer player, UUID authority,
                                    long revision, int expectedActive, int target) {
        var entity=entityFor(player.getUUID());var view=viewFor(player.getUUID());
        if(entity==null || player.getVehicle()!=entity || entity.getControllingPassenger()!=player
                || view==null || view.revision()!=revision || !view.authority().equals(authority)
                || requestTicks.getOrDefault(player.getUUID(),-1L)==level().getGameTime())return false;
        requestTicks.put(player.getUUID(),level().getGameTime());
        return requestTag(authority,player.getUUID(),expectedActive,target);
    }
    public SourceTagView viewFor(UUID pilot) {
        var entity=entityFor(pilot);var stock=session().stock(pilot);var p=session().participant(pilot);
        var banks=sorties.get(pilot);var state=session().tagState(pilot);
        if(entity==null || stock==null || p==null || banks==null)return null;
        String signature=session().phase()+":"+p.deathSequence()+":"+p.destroyed();
        String old=lifecycle.put(pilot,signature);
        if(old!=null && !old.equals(signature))revisions.merge(pilot,1L,Long::sum);
        long threshold=state==null ? 0 : (state.lastTagSecondUintRaw()+state.carrier().cooldownSecondsByteRaw()-1)&0xffff_ffffL;
        int seconds=state==null || state.ready() ? 0 : (int)Math.clamp(threshold-Math.floorDiv(level().getGameTime(),20),0,254);
        // Presentation adapter for the signed elapsed3208/threshold320C flag.
        // Native floating timer producer remains open. Charge exhaustion is
        // NOT the deck's portrait tint predicate; don't conflate admission.
        boolean deckReady=SourceTagView.deckComplete(state,Math.floorDiv(level().getGameTime(),20));
        var rows=new ArrayList<SourceTagView.Bank>();
        for(int i=0;i<banks.size();i++) {
            var bank=stock.banks().get(i);
            // The label is the sortie root, not the current alternate-form weapon bank.
            rows.add(new SourceTagView.Bank(Integer.parseInt(banks.get(i).rootUnitId()),bank.hpRaw(),bank.unit().fullHpRaw()));
        }
        return new SourceTagView(session().authorityId(),pilot,entity.getUUID(),revisions.getOrDefault(pilot,0L),
                session().phase().ordinal(),stock.activeBankRaw(),state==null ? 0:state.remainingCountByteRaw(),
                state!=null && state.ready(),seconds,entity.canParkSourceTagSortie(this),shipIds.getOrDefault(pilot,0),deckReady,rows);
    }
    @Override protected void publishState() {
        for(var pilot:List.copyOf(sorties.keySet())) {
            var entity=entityFor(pilot);var player=level().getServer().getPlayerList().getPlayer(pilot);
            if(player==null || player.getVehicle()!=entity || entity.getControllingPassenger()!=player) {
                published.remove(pilot);continue;
            }
            var view=viewFor(pilot);
            if(view!=null && !view.equals(published.get(pilot))) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                        new dev.capsulearena.network.TagSnapshotPayload(dev.capsulearena.network.TagSnapshotPayload.NONE,true,view));
                published.put(pilot,view);
            }
        }
    }
    @Override protected SourceBattleLifeRuntime.UnitCarrier activeFormCarrier(UUID pilot, String id,
            Map<String, SourceBattleLifeRuntime.UnitCarrier> ignored) {
        var stock = session().stock(pilot); var banks = sorties.get(pilot);
        return stock == null || banks == null ? null : banks.get(stock.activeBankRaw()).forms().get(id);
    }
    @Override protected void observeActiveEntity(UUID pilot, UnitEntity entity, SourceBattleLifeRuntime.UnitCarrier unit) {
        if (!entity.isSourceRespawning()) {
            // A raw integer -> float MC health -> raw round trip must not lose
            // one HP on EVERY park/restore merely through float truncation.
            long nativeHp = Math.round(Math.max(0, Math.min(1, (double)entity.getHealth() / entity.getMaxHealth())) * unit.fullHpRaw());
            session().observeActiveHp(session().authorityId(), pilot, nativeHp);
        }
    }
    @Override protected String respawnUnitId(UUID pilot, String ignored) {
        var stock = session().stock(pilot); var banks = sorties.get(pilot);
        return stock == null || banks == null ? null : banks.get(stock.activeBankRaw()).rootUnitId();
    }
    @Override public void onRespawnCompleted(UnitEntity entity) {
        super.onRespawnCompleted(entity);
        var pilot=pilotFor(entity); var stock=session().stock(pilot); var banks=sorties.get(pilot);
        if(session().phase()!=SourceBattleSession.Phase.RUNNING || stock==null || banks==null) return;
        var bank=banks.get(stock.activeBankRaw()); float hp=entity.getHealth();
        boolean deckChange=!Objects.equals(installedBanks.get(pilot),stock.activeBankRaw());
        if(!entity.installSourceTagSortie(this,bank.rootUnitId(),parked.getOrDefault(pilot,Map.of()).get(stock.activeBankRaw()),deckChange)) { close(); return; }
        installedBanks.put(pilot,stock.activeBankRaw());
        entity.setHealth(hp);
    }
    @Override public void close() { super.close(); sorties.clear(); parked.clear(); revisions.clear(); lifecycle.clear(); requestTicks.clear(); published.clear(); shipIds.clear(); installedBanks.clear(); }
}
