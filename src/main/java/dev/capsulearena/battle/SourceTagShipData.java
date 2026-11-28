package dev.capsulearena.battle;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** All27 current0096 ship rows, keyed to current WorldServer column bindings
 * and restored archival SQL. The host capture had no loaded ship rows: this
 * is not live-DB, ship skills, energy, bombardment or public loadout parity. */
public final class SourceTagShipData {
    public record Profile(int shipId, int minCostByteRaw, int maxCostByteRaw,
                          int tagCountByteRaw, int tagCooldownByteRaw,
                          float maxEnergyRaw, float maxEnergyCostRaw, int energyDecayByteRaw,
                          int skill1Raw, int skill2Raw, int influence1ByteRaw, int influence2ByteRaw) {
        public Profile {
            if (shipId < 270001 || shipId > 270027 || skill1Raw < 0 || skill2Raw < 0
                    || !Float.isFinite(maxEnergyRaw) || !Float.isFinite(maxEnergyCostRaw)
                    || maxEnergyRaw < 0 || maxEnergyCostRaw < 0)
                throw new IllegalArgumentException("current source ship profile");
            for (int value : new int[]{minCostByteRaw,maxCostByteRaw,tagCountByteRaw,tagCooldownByteRaw,
                                      energyDecayByteRaw,influence1ByteRaw,influence2ByteRaw})
                if (value < 0 || value > 255) throw new IllegalArgumentException("ship uint8");
        }
        /** Explicit already-resolved modifiers; never infer skills from ids. */
        public SourceTagSwitchRuntime.Carrier tagCarrier(SourceTagSwitchRuntime.Modifiers modifiers) {
            Objects.requireNonNull(modifiers);
            return SourceTagSwitchRuntime.modified(tagCountByteRaw,tagCooldownByteRaw,
                    modifiers.countDeltaIntRaw(),modifiers.cooldownReductionByteRaw(),
                    modifiers.repairUintRaw(),modifiers.shieldRepairWordRaw());
        }
    }
    private static final class Bundled {
        static final Map<Integer,Profile> SHIPS=load();
        private static Map<Integer,Profile> load() {
            try(var stream=dev.capsulearena.content.PrivateContentStreams.open(("/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/source-tag-ships.json"))) {
                if(stream==null) throw new IllegalStateException("missing source ship rows");
                var json=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
                if(json.get("schemaVersion").getAsInt()!=1 || json.get("shipCount").getAsInt()!=27
                        || !json.get("policy").getAsString().equals("current0096-keyed-archival-SQL-join; explicit-modifiers; no-automatic-ship-skills")
                        || !json.get("currentTableSha256").getAsString().equals("ab412219d250ad41ca8cf70026705ff6f841dcb353812e6d4627ceee743f0817"))
                    throw new IllegalStateException("source ship identity/policy drift");
                Map<Integer,Profile> result=new LinkedHashMap<>();
                for(var entry:json.getAsJsonObject("ships").entrySet()) {
                    var row=entry.getValue().getAsJsonObject();int id=row.get("BattleShipNumber").getAsInt();
                    var profile=new Profile(id,row.get("MinCost").getAsInt(),row.get("MaxCost").getAsInt(),
                            row.get("TagCount").getAsInt(),row.get("TagCoolTime").getAsInt(),
                            row.get("MaxEnergyAmount").getAsFloat(),row.get("MaxEnergyCost").getAsFloat(),
                            row.get("EnergyDecAmount").getAsInt(),row.get("BattleShipSkillID1").getAsInt(),
                            row.get("BattleShipSkillID2").getAsInt(),row.get("Influence_1").getAsInt(),row.get("Influence_2").getAsInt());
                    if(!entry.getKey().equals(Integer.toString(id)) || result.put(id,profile)!=null)
                        throw new IllegalStateException("ship keyed identity drift");
                }
                if(result.size()!=27) throw new IllegalStateException("source ship cardinality drift");
                return Map.copyOf(result);
            }catch(java.io.IOException e) {throw new IllegalStateException("source ship data",e);}
        }
    }
    public static Map<Integer,Profile> profiles() {return Bundled.SHIPS;}
    public static Profile profile(int shipId) {return profiles().get(shipId);}
    private SourceTagShipData() {}
}
