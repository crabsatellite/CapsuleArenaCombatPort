package dev.combatcontent.protocol;

import com.google.gson.JsonObject;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Common per-form chassis/loadout input, not a visual, damage-handler or form-graph inference. */
public record ActorDocument(ContentId id,float maximumHealth,int attack,int defense,Motion motion,Map<String,ContentId> weapons) {
    public record Motion(double secondsPerStep,float runBlocksPerStep,float boostBlocksPerStep,float sideStepBlocksPerStep,
                         float animationRate,float boostCapacity,float boostRegenerationPerSecond,float boostDrainPerSecond) {
        public Motion {
            if(!Double.isFinite(secondsPerStep)||secondsPerStep<=0)throw bad("explicit positive actor step time required");
            for(float value:new float[]{runBlocksPerStep,boostBlocksPerStep,sideStepBlocksPerStep,boostCapacity,boostRegenerationPerSecond,boostDrainPerSecond})
                if(!Float.isFinite(value)||value<0)throw bad("finite nonnegative actor motion/resource input required");
            if(!Float.isFinite(animationRate)||animationRate<=0)throw bad("positive actor animation rate required");
        }
    }
    public ActorDocument {
        Objects.requireNonNull(id);Objects.requireNonNull(motion);
        if(!Float.isFinite(maximumHealth)||maximumHealth<=0||attack<0||defense<0||weapons.size()>64)throw bad("invalid actor stats/loadout domain");
        var copy=new TreeMap<String,ContentId>();weapons.forEach((name,weapon)->{ModelDocument.name(name);copy.put(name,Objects.requireNonNull(weapon));});
        weapons=Collections.unmodifiableMap(copy);
    }
    public static ActorDocument decode(byte[] bytes) {
        var r=parse(bytes);fields(r,"format","version","id","maximumHealth","attack","defense","motion","weapons");
        if(!string(r.get("format")).equals("combat-actor")||integer(r.get("version"))!=1)throw bad("unsupported actor format/version");
        var m=object(r.get("motion"));fields(m,"secondsPerStep","runBlocksPerStep","boostBlocksPerStep","sideStepBlocksPerStep","animationRate","boostCapacity","boostRegenerationPerSecond","boostDrainPerSecond");
        var motion=new Motion(number64(m.get("secondsPerStep")),number(m.get("runBlocksPerStep")),number(m.get("boostBlocksPerStep")),number(m.get("sideStepBlocksPerStep")),
                number(m.get("animationRate")),number(m.get("boostCapacity")),number(m.get("boostRegenerationPerSecond")),number(m.get("boostDrainPerSecond")));
        var weapons=new TreeMap<String,ContentId>();object(r.get("weapons")).entrySet().forEach(e->weapons.put(e.getKey(),new ContentId(string(e.getValue()))));
        return new ActorDocument(new ContentId(string(r.get("id"))),number(r.get("maximumHealth")),integer(r.get("attack")),integer(r.get("defense")),motion,weapons);
    }
    public byte[] encode() {
        var r=new JsonObject();r.addProperty("format","combat-actor");r.addProperty("version",1);r.addProperty("id",id.value());
        r.addProperty("maximumHealth",maximumHealth);r.addProperty("attack",attack);r.addProperty("defense",defense);
        var m=new JsonObject();m.addProperty("secondsPerStep",motion.secondsPerStep());m.addProperty("runBlocksPerStep",motion.runBlocksPerStep());
        m.addProperty("boostBlocksPerStep",motion.boostBlocksPerStep());m.addProperty("sideStepBlocksPerStep",motion.sideStepBlocksPerStep());m.addProperty("animationRate",motion.animationRate());
        m.addProperty("boostCapacity",motion.boostCapacity());m.addProperty("boostRegenerationPerSecond",motion.boostRegenerationPerSecond());m.addProperty("boostDrainPerSecond",motion.boostDrainPerSecond());r.add("motion",m);
        var slots=new JsonObject();weapons.forEach((name,id)->slots.addProperty(name,id.value()));r.add("weapons",slots);return ProtocolJson.encode(r);
    }
}
