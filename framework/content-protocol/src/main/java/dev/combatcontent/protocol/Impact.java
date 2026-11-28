package dev.combatcontent.protocol;

import com.google.gson.JsonObject;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Posture units belong to the authored target contract. An empty reaction role
 * changes no pose unless the target's declared pressure threshold is crossed. */
public record Impact(String reaction,int pressure,float damageMultiplier,float knockbackBlocks,boolean bypassGuard){
    public Impact(String reaction,int pressure){this(reaction,pressure,1f,0f,false);}
    public Impact(String reaction,int pressure,float damageMultiplier){this(reaction,pressure,damageMultiplier,0f,false);}
    public Impact(String reaction,int pressure,float damageMultiplier,float knockbackBlocks){this(reaction,pressure,damageMultiplier,knockbackBlocks,false);}
    public Impact{if(reaction==null||pressure<0||!Float.isFinite(damageMultiplier)||damageMultiplier<0||!Float.isFinite(knockbackBlocks)||knockbackBlocks<0||knockbackBlocks>64)throw bad("invalid impact");if(!reaction.isEmpty())ModelDocument.name(reaction);}
    public float scaleDamage(float amount){float scaled=amount*damageMultiplier;if(!Float.isFinite(amount)||amount<0||!Float.isFinite(scaled)||scaled<0)throw bad("invalid scaled damage");return scaled;}
    static Impact decode(JsonObject r){var keys=new ArrayList<String>(List.of("reaction","pressure"));if(r.has("damageMultiplier"))keys.add("damageMultiplier");if(r.has("knockbackBlocks"))keys.add("knockbackBlocks");if(r.has("bypassGuard"))keys.add("bypassGuard");fields(r,keys.toArray(String[]::new));return new Impact(string(r.get("reaction")),integer(r.get("pressure")),r.has("damageMultiplier")?number(r.get("damageMultiplier")):1f,r.has("knockbackBlocks")?number(r.get("knockbackBlocks")):0f,r.has("bypassGuard")&&bool(r.get("bypassGuard")));}
    JsonObject encode(){var r=new JsonObject();r.addProperty("reaction",reaction);r.addProperty("pressure",pressure);if(damageMultiplier!=1f)r.addProperty("damageMultiplier",damageMultiplier);if(knockbackBlocks!=0f)r.addProperty("knockbackBlocks",knockbackBlocks);if(bypassGuard)r.addProperty("bypassGuard",true);return r;}
}
