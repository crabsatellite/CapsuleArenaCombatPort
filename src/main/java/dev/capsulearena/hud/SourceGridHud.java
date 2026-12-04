package dev.capsulearena.hud;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.*;
import dev.capsulearena.battle.SourceGridView;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
/** Native DEAD draw branch66A560->66A0B0, not Tag's live669DF0.
 * Shares authenticated3038/UnitData portrait pixels, NOT Tag admission/tints.
 * 6694E0 marks outgoing2EE4 gray2 and other banks0, independent of their HP.
 * MC centers a fitted source canvas; native parent origin/scene remains open. */
public final class SourceGridHud {
    private final JsonObject data;
    private final Map<String,SourceUiLibrary.Texture> textures=new HashMap<>();
    private SourceGridHud() { this.data = new JsonObject(); }
    public SourceGridHud(JsonObject data){
        this.data=data.deepCopy();
        if(data.get("schemaVersion").getAsInt()!=1 || data.get("unitCount").getAsInt()!=data.getAsJsonObject("portraits").size())throw new IllegalArgumentException("Grid portrait domain");
        data.getAsJsonObject("textures").entrySet().forEach(e->{var t=e.getValue().getAsJsonObject();
            String r=t.get("resource").getAsString();int w=t.get("width").getAsInt(),h=t.get("height").getAsInt();
            if(!r.startsWith((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/tag-ui/")) || w<=0 || h<=0)throw new IllegalArgumentException("Grid texture bounds");
            textures.put(r,new SourceUiLibrary.Texture(r,w,h));});
    }
    private static final class Bundled {static final SourceGridHud VALUE=load();}
    public static SourceGridHud bundled(){return Bundled.VALUE;}
    private static SourceGridHud load(){
        try(var in=dev.capsulearena.content.PrivateContentStreams.open(("/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/tag-hud.json"))){
            if(in==null)return new SourceGridHud();
            return new SourceGridHud(JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject());
        }catch(java.io.IOException e){throw new IllegalStateException("native Grid art",e);}
    }
    public static int state(SourceGridView view,int slot){return slot==view.active()?2:0;}
    private void crop(List<SourceUiPanel.Draw> out,String id,String resource,float x,float y,int[] rect,int tint){
        var t=textures.get(resource);if(t==null)throw new IllegalArgumentException("missing native Grid texture");
        if(rect[2]<=0 || rect[3]<=0)return;
        out.add(new SourceUiPanel.Draw(id,0,0,resource,x,y,rect[2],rect[3],(float)rect[0]/t.width(),(float)rect[1]/t.height(),
                (float)(rect[0]+rect[2])/t.width(),(float)(rect[1]+rect[3])/t.height(),tint));
    }
    private static int[] rect(JsonArray a){int[] r=new int[a.size()];for(int i=0;i<r.length;i++)r[i]=a.get(i).getAsInt();return r;}
    public List<SourceUiPanel.Draw> draws(SourceGridView view){
        if(textures.isEmpty() || view==null || !view.running() || !view.destroyed())return List.of();
        List<SourceUiPanel.Draw> out=new ArrayList<>();String atlas=data.getAsJsonObject("textures").getAsJsonObject(dev.capsulearena.content.SourceEngineResources.get().texture("gridHudAtlas")).get("resource").getAsString();
        float ox=(1024-380)/2f-24,oy=(768-171)/2f-29;
        for(int i=0;i<view.banks().size();i++){
            var offset=data.getAsJsonArray("slotOffsets").get(i).getAsJsonArray();float x=ox+offset.get(0).getAsFloat(),y=oy+offset.get(1).getAsFloat();
            int state=state(view,i);String id="grid-bank-"+i;
            crop(out,id+"-frame",atlas,x,y,rect(data.getAsJsonArray(state==0?"frameReady":"frameOther")),0xFFFFFFFF);
            var portrait=data.getAsJsonObject("portraits").getAsJsonObject(Integer.toString(view.banks().get(i).unitId()));
            if(portrait==null)throw new IllegalArgumentException("unmapped native Grid portrait "+view.banks().get(i).unitId());
            var uv=portrait.getAsJsonArray("uv");out.add(new SourceUiPanel.Draw(id+"-portrait",state,0,portrait.get("resource").getAsString(),x+5,y-7,92,92,
                    uv.get(0).getAsFloat(),uv.get(1).getAsFloat(),uv.get(2).getAsFloat(),uv.get(3).getAsFloat(),state==0?0xFFFFFFFF:0xB40A0A0A));
            crop(out,id+"-hp-backing",atlas,x-16,y+96,rect(data.getAsJsonArray("hpBacking")),0xFFFFFFFF);
            // 66A2E0 only submits the HP fill for state0. No ship picture in
            // 66A5E3 dead branch. Native HP/deck timing is not inferred here.
            if(state==0){var bank=view.banks().get(i);int[] fill=rect(data.getAsJsonArray("hpFill"));
                fill[2]=bank.hp()==bank.fullHp()?101:(int)((101.0/100.0)*((double)bank.hp()/bank.fullHp())*100.0);
                crop(out,id+"-hp-fill",atlas,x-14,y+97,fill,0xFFFFFFFF);}
        }
        return List.copyOf(out);
    }
}
