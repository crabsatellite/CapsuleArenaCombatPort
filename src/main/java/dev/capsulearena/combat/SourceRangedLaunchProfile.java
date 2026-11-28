package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.HashSet;

/** Current GridData+6EA, not a guessed launcher/homing classification. */
public final class SourceRangedLaunchProfile {
    private static final Set<Integer> NODE_DIRECTION = load();
    private SourceRangedLaunchProfile() {}
    public static boolean usesNodeDirection(int weaponId) { return NODE_DIRECTION.contains(weaponId); }
    public static int size() { return NODE_DIRECTION.size(); }
    private static Set<Integer> load() {
        String path=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/launch_direction.json");
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if(stream==null)throw new IllegalStateException("missing "+path);
            var root=JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var result=new HashSet<Integer>();
            for(var id:root.getAsJsonArray("nodeDirectionWeaponIds"))
                if(!result.add(id.getAsInt()))throw new IllegalStateException("duplicate direction weapon");
            return Set.copyOf(result);
        }catch(Exception error){throw new IllegalStateException("launch direction unavailable",error);}
    }
}
