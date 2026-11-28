package dev.capsulearena.client.camera;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Explicitly imported original user settings, independent of Minecraft's sensitivity curve. */
public record SourceMouseProfile(int mouseSettingRaw208, int keyboardSettingRaw20C,
                                 boolean invertMouseY, boolean invertKeyboardY) {
    public SourceMouseProfile {
        if (mouseSettingRaw208<=0 || keyboardSettingRaw20C<=0) throw new IllegalArgumentException("invalid source mouse settings");
    }
    public static SourceMouseProfile load() {
        String path=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/mouse_profile.json");
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if(stream==null)throw new IllegalStateException("missing "+path);
            var json=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
            return new SourceMouseProfile(json.get("mouseSettingRaw208").getAsInt(),json.get("keyboardSettingRaw20C").getAsInt(),
                    json.get("invertMouseY").getAsBoolean(),json.get("invertKeyboardY").getAsBoolean());
        } catch(Exception e) {throw new IllegalStateException("source mouse profile unavailable",e);}
    }
}
