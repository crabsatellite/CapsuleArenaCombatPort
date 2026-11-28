package dev.capsulearena.client.camera;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.HashMap;

/** Literal active-0237 plus versioned legacy FB5/FB9/FBD triples; no generic chassis fallback. */
public final class SourceCameraProfiles {
    private static final Map<String,SourceOrbitCamera.Profile> PROFILES=load();
    private SourceCameraProfiles() {}
    public static SourceOrbitCamera.Profile require(String unitId) {
        var profile=PROFILES.get(unitId);
        if (profile==null) throw new IllegalArgumentException("unresolved source camera profile: "+unitId);
        return profile;
    }
    public static SourceSpecialCameraStateMachine.NormalProfile requireSpecial(
            String unitId,float scale) {
        var profile=require(unitId);
        return new SourceSpecialCameraStateMachine.NormalProfile(
                profile.heightRaw(),profile.distanceRaw(),profile.focusRaw(),scale);
    }
    private static Map<String,SourceOrbitCamera.Profile> load() {
        String path=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/camera_profiles.json");
        try (var stream=dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream==null) throw new IllegalStateException("missing "+path);
            var units=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonObject("units");
            Map<String,SourceOrbitCamera.Profile> result=new HashMap<>();
            for (var entry:units.entrySet()) {
                var a=entry.getValue().getAsJsonArray();
                result.put(entry.getKey(),new SourceOrbitCamera.Profile(a.get(0).getAsFloat(),a.get(1).getAsFloat(),a.get(2).getAsFloat()));
            }
            return Map.copyOf(result);
        } catch (Exception e) { throw new IllegalStateException("source camera profile load failed",e); }
    }
}
