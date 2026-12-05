package dev.capsulearena.battle;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.content.PrivateContentStreams;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.capsulearena.data.UnitRegistry;
import dev.combatcontent.protocol.UnitFormRoutes;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Unmodified current-table banks for the explicitly named MC practice adapter.
 * Does not equate base table HP with modified native bank+4. */
public final class SourceRoomUnitBanks {
    private static final String ROOT="assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/";
    private record SupplementalBanks(Map<String,SourceBattleLifeRuntime.UnitCarrier> banks,Set<String> roomOnly) {}
    private static final class Supplemental {
        static final SupplementalBanks CONTENT=load();
        private static SupplementalBanks load() {
            try (var stream=PrivateContentStreams.open(ROOT+"runtime/room_unit_banks.json")) {
                if (stream==null) return new SupplementalBanks(Map.of(),Set.of());
                var json=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
                if (!json.keySet().equals(Set.of("schemaVersion","banks")))
                    throw new IllegalArgumentException("invalid supplemental room unit banks");
                var banks=new LinkedHashMap<String,SourceBattleLifeRuntime.UnitCarrier>();
                var roomOnly=new HashSet<String>();
                addBanks(banks,json);
                for (var entry : json.getAsJsonObject("banks").entrySet()) {
                    var row=entry.getValue().getAsJsonObject();
                    if (!row.has("roomOnly")) continue;
                    var flag=row.get("roomOnly");
                    if (!flag.isJsonPrimitive() || !flag.getAsJsonPrimitive().isBoolean())
                        throw new IllegalArgumentException("boolean roomOnly required for "+entry.getKey());
                    if (flag.getAsBoolean()) roomOnly.add(entry.getKey());
                }
                return new SupplementalBanks(Map.copyOf(banks),Set.copyOf(roomOnly));
            } catch (java.io.IOException e) { throw new IllegalStateException("supplemental room unit banks",e); }
        }
    }
    private static final class Bundled {
        static final Map<String,SourceBattleLifeRuntime.UnitCarrier> BANKS=load();
        private static Map<String,SourceBattleLifeRuntime.UnitCarrier> load() {
            try (var baseline=PrivateContentStreams.open(ROOT+"room-adapter.json")) {
                Map<String,SourceBattleLifeRuntime.UnitCarrier> result=new LinkedHashMap<>();
                if (baseline!=null) {
                    var json=JsonParser.parseReader(new InputStreamReader(baseline,StandardCharsets.UTF_8)).getAsJsonObject();
                    if (!json.get("bankPolicy").getAsString().startsWith("unmodified-current-table-base-HP-only;"))
                        throw new IllegalStateException("room bank policy drift");
                    addBanks(result,json);
                }
                Supplemental.CONTENT.banks().forEach((id,bank) -> addBank(result,id,bank));
                if (result.isEmpty()) throw new IllegalStateException("missing room unit banks");
                return Map.copyOf(result);
            } catch (java.io.IOException e) { throw new IllegalStateException("room bank carrier",e); }
        }
    }
    private static void addBanks(Map<String,SourceBattleLifeRuntime.UnitCarrier> banks, JsonObject document) {
        if (exactNumber(document,"schemaVersion")!=1) throw new IllegalArgumentException("room bank version");
        for (var entry : document.getAsJsonObject("banks").entrySet()) {
            String id=entry.getKey();
            if (!id.matches("[1-9][0-9]{0,8}")) throw new IllegalArgumentException("invalid room unit ID "+id);
            var row=entry.getValue().getAsJsonObject();
            var bank=new SourceBattleLifeRuntime.UnitCarrier(Math.toIntExact(exactNumber(row,"gradeByteRaw")),
                    Math.toIntExact(exactNumber(row,"costWordRaw")),Math.toIntExact(exactNumber(row,"starByteRaw")),
                    exactNumber(row,"baseHpRaw"));
            addBank(banks,id,bank);
        }
    }
    private static void addBank(Map<String,SourceBattleLifeRuntime.UnitCarrier> banks,String id,
                                SourceBattleLifeRuntime.UnitCarrier bank) {
        var previous=banks.putIfAbsent(id,bank);
        if (previous!=null && !previous.equals(bank)) throw new IllegalArgumentException("conflicting room unit bank "+id);
    }
    private static long exactNumber(JsonObject row,String key) {
        var value=row.get(key);
        if (value==null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("integer room bank field required: "+key);
        return value.getAsBigDecimal().longValueExact();
    }
    public static Set<String> roomOnlyUnitIds() { return Supplemental.CONTENT.roomOnly(); }
    public static SourceBattleLifeRuntime.UnitCarrier bank(String id) { return Bundled.BANKS.get(id); }
    private static final class RoutedFamilies {
        static final Map<String, UnitFormRoutes.Family> CONTENT = load();

        private static Map<String, UnitFormRoutes.Family> load() {
            try (var stream = PrivateContentStreams.open(ROOT + UnitFormRoutes.TABLE)) {
                return UnitFormRoutes.decode(stream == null ? null : stream.readAllBytes());
            } catch (java.io.IOException error) {
                throw new IllegalStateException("room form route table could not be read", error);
            }
        }
    }

    public static UnitFormRoutes.Family routeFamily(String root) {
        return RoutedFamilies.CONTENT.get(root);
    }

    /** Bind authored graph members, or follow existing table edges for ordinary units. */
    public static Map<String,SourceBattleLifeRuntime.UnitCarrier> forms(int root,int mode) {
        Map<String, SourceBattleLifeRuntime.UnitCarrier> result = new LinkedHashMap<>();
        String id = Integer.toString(root);
        var family = routeFamily(id);
        if (family != null) {
            for (String member : family.members()) {
                var definition = UnitRegistry.getUnit(member);
                var carrier = bank(member);
                if (definition == null || carrier == null || (mode == 3 && carrier.costWordRaw() > 1000))
                    return Map.of();
                result.put(member, carrier);
            }
            return Map.copyOf(result);
        }
        while (!result.containsKey(id)) {
            var unit=UnitRegistry.getUnit(id); var bank=bank(id);
            if (unit==null || bank==null || (mode==3 && bank.costWordRaw()>1000)) return Map.of();
            result.put(id,bank); var next=unit.getTransformation();
            if (next==null || next.getTargetUnitId().isEmpty()) break;
            id=next.getTargetUnitId();
        }
        return Map.copyOf(result);
    }
    private SourceRoomUnitBanks() {}
}
