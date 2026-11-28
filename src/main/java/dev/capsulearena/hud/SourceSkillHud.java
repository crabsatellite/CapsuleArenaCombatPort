package dev.capsulearena.hud;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.List;

/** Source 0594 SPR/skill+1AA -> four CPlayerInfo slots, not Minecraft icons. */
public final class SourceSkillHud {
    public record Icon(int skillId,String resource,int x,int y,int width,int height,int atlasWidth,int atlasHeight,
                       int activationType,int activationValue,boolean activationKnown) {
        public boolean active(float health,float maximum,int sp,int slot) {
            SourceSkillHud.x(slot); // Same four-slot domain as the native draw dispatcher.
            if(!activationKnown || !Float.isFinite(health) || !Float.isFinite(maximum)
                    || maximum<=0 || health<=0)return false;
            if(slot<3 && sp<10000*(slot+1))return false;
            if(activationType==0 || activationType==6)return true;
            return maximum>0 && (int)(Math.max(health,0)*100/maximum)<=activationValue;
        }
    }
    private static final Map<Integer,Icon> ICONS=load("profiles");
    private static final Map<Integer,Icon> SPECIALS=load("specialIcons");
    private SourceSkillHud() {}
    public static Icon icon(int id) { return ICONS.get(id); }
    /** CSkillSpecial's own vtable/10714 texture, not 70072's ordinary SPR. */
    public static Icon specialIcon(int rangeTypeRaw) { return SPECIALS.get(rangeTypeRaw); }
    public static int size() { return ICONS.size(); }
    /** Keep empty native slots, rather than compressing sparse references. */
    public static int skillAt(List<Integer> skills,int equipment,int slot) {
        x(slot);
        return slot==3?equipment:slot<skills.size()?skills.get(slot):0;
    }
    public static int x(int slot) { if(slot<0 || slot>3)throw new IllegalArgumentException("skill slot");return 56+51*slot; }
    public static final int Y=69;
    public static final int PROGRESS_TINT_ARGB=0x99FFFFFF;
    public record Progress(boolean enabled,float filledSourcePixels,int sourceX,int sourceWidth,int sourceHeight,int tintArgb){}
    /** Literal669590/669980: the shaded unearned suffix, not a filled bar.
     * Fractional destination uses the stored float; the two integer crop edges
     * are converted independently. Never replace width with48-trunc(fill). */
    public static Progress progress(int sp,int slot,boolean active){
        x(slot);
        if(sp<0||sp>30000)throw new IllegalArgumentException("source SP domain");
        if(active)return new Progress(false,0,0,0,48,PROGRESS_TINT_ARGB);
        float fill=sp/10000==slot?(float)((sp%10000)*(double)Float.intBitsToFloat(0x38D1B717)*48.0):0;
        return new Progress(true,fill,(int)fill,(int)(48.0-(double)fill),48,PROGRESS_TINT_ARGB);
    }
    /** The skill HUD table names its progress atlas; it must lie in the skill UI folder. */
    private static final String PROGRESS_FOLDER=(ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/skill-ui/");
    public record ProgressAtlas(String resource,int width,int height){}
    private static final ProgressAtlas PROGRESS_ATLAS=loadProgressAtlas();
    public static ProgressAtlas progressAtlas(){return PROGRESS_ATLAS;}
    private static ProgressAtlas loadProgressAtlas(){
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/skill_hud.json"))){
            if(stream==null)throw new IllegalStateException("missing skill progress source");
            var p=JsonParser.parseString(new String(stream.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("inactiveProgress");
            var atlas=new ProgressAtlas(p.get("resource").getAsString(),p.get("atlasWidth").getAsInt(),p.get("atlasHeight").getAsInt());
            if(!atlas.resource().startsWith(PROGRESS_FOLDER)||atlas.width()<48||atlas.height()<48)throw new IllegalStateException("skill progress atlas identity/size");
            return atlas;
        }catch(Exception e){throw new IllegalStateException("cannot load native skill progress source",e);}
    }
    private static Map<Integer,Icon> load(String group) {
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/skill_hud.json"))) {
            if(stream==null)throw new IllegalStateException("missing native skill HUD registry");
            var root=JsonParser.parseString(new String(stream.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
            if(root.get("schemaVersion").getAsInt()!=1)throw new IllegalStateException("skill HUD schema");
            var result=new HashMap<Integer,Icon>();
            for(var entry:root.getAsJsonObject(group).entrySet()) {
                var p=entry.getValue().getAsJsonObject();int key=Integer.parseInt(entry.getKey());
                int id=p.get("skillId").getAsInt();
                Icon icon=new Icon(id,p.get("resource").getAsString(),p.get("x").getAsInt(),p.get("y").getAsInt(),
                        p.get("width").getAsInt(),p.get("height").getAsInt(),p.get("atlasWidth").getAsInt(),p.get("atlasHeight").getAsInt(),
                        p.get("activationTypeRaw").getAsInt(),p.get("activationValueRaw").getAsInt(),p.get("activationProducerKnown").getAsBoolean());
                if((group.equals("profiles") && key!=id) || icon.x()<0 || icon.y()<0
                        || icon.width()!=48 || icon.height()!=48 || icon.x()+48>icon.atlasWidth()
                        || icon.y()+48>icon.atlasHeight())throw new IllegalStateException("skill HUD crop/identity");
                result.put(key,icon);
            }
            if(group.equals("profiles") && result.size()!=root.get("profileCount").getAsInt())throw new IllegalStateException("skill HUD domain drift");
            return Map.copyOf(result);
        }catch(Exception error){throw new IllegalStateException("native skill HUD cannot load",error);}
    }
}
