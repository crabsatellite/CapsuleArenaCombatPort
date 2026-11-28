package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Factory and flight mode declared by the source's projectile selector. */
public record SourceNamedMissileProfile(int weaponId, int projectileInitRaw, int factoryType, boolean homing) {
    private static final Map<Integer,SourceNamedMissileProfile> PROFILES=load();
    private static Map<Integer,SourceNamedMissileProfile> load() {
        String path=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/named_missiles.json");
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if(stream==null)return Map.of();
            var root=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
            if(root.get("schemaVersion").getAsInt()!=1)throw new IllegalStateException("named missile schema differs");
            var result=new HashMap<Integer,SourceNamedMissileProfile>();
            for(var entry:root.getAsJsonArray("weapons")) {
                var row=entry.getAsJsonObject();
                var p=new SourceNamedMissileProfile(row.get("weaponId").getAsInt(),row.get("projectileInitRaw").getAsInt(),
                        row.get("factoryType").getAsInt(),row.get("homing").getAsBoolean());
                // The factory reads the low byte of the imported two-byte field.
                int selector = p.projectileInitRaw & 0xFF;
                if(p.projectileInitRaw<0||p.projectileInitRaw>0xFFFF||(selector!=0&&selector!=2)||p.homing!=(selector==2)
                        ||p.factoryType!=(p.homing?0x19:0x15)||row.get("returnsToOwner").getAsBoolean()
                        ||result.putIfAbsent(p.weaponId,p)!=null)throw new IllegalStateException("invalid named missile "+p.weaponId);
            }
            return Map.copyOf(result);
        }catch(Exception e){throw new IllegalStateException("named missile source corpus unavailable",e);}
    }
    public static SourceNamedMissileProfile forWeapon(int id){return PROFILES.get(id);}
    public static Map<Integer,SourceNamedMissileProfile> all(){return PROFILES;}
}
