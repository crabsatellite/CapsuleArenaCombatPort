package dev.capsulearena.hud;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import dev.capsulearena.battle.SourceTagView;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** 66DB90 -> 66D580 -> 669290/669450 -> 669DF0 -> 66A560 (NOT Grid).
 * Literal local geometry/art; MC centers the deck while native parent origin
 * is unresolved. No vanilla cards, catalog sprites, numbers or invented ship.
 */
public final class SourceTagHud {
    private final JsonObject data;
    private final Map<String,SourceUiLibrary.Texture> textures=new HashMap<>();
    private SourceTagHud() { this.data = new JsonObject(); }
    public SourceTagHud(JsonObject data) {
        this.data=data.deepCopy();
        if(data.get("schemaVersion").getAsInt()!=1 || data.get("unitCount").getAsInt()!=data.getAsJsonObject("portraits").size()
                || data.get("shipCount").getAsInt()!=27)throw new IllegalArgumentException("Tag HUD domain");
        data.getAsJsonObject("textures").entrySet().forEach(e->{
            var t=e.getValue().getAsJsonObject();String resource=t.get("resource").getAsString();
            int w=t.get("width").getAsInt(),h=t.get("height").getAsInt();
            if(!resource.startsWith((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/tag-ui/")) || w<=0 || h<=0)throw new IllegalArgumentException("Tag HUD texture");
            textures.put(resource,new SourceUiLibrary.Texture(resource,w,h));
        });
    }
    private static final class Bundled { private static final SourceTagHud VALUE=load(); }
    public static SourceTagHud bundled(){return Bundled.VALUE;}
    private static SourceTagHud load(){
        try(var in=dev.capsulearena.content.PrivateContentStreams.open(("/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/tag-hud.json"))){
            if(in==null)return new SourceTagHud();
            return new SourceTagHud(JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject());
        }catch(java.io.IOException e){throw new IllegalStateException("Tag HUD",e);}
    }
    public Set<String> units(){return data.has("portraits") ? Set.copyOf(data.getAsJsonObject("portraits").keySet()) : Set.of();}
    public static int state(SourceTagView v,int slot){
        return v.banks().get(slot).hp()<=0 ? 2 : slot==v.active() && v.deckCooldownComplete() ? 0:1;
    }
    public static int hpWidth(SourceTagView.Bank bank){
        if(bank.hp()==bank.fullHp())return 101;
        // C7BFE0 truncates, not round-to-nearest. Native signed HP domain is
        // bounded by this MC transport; retain source expression/order.
        return (int)((101.0/100.0)*((double)bank.hp()/bank.fullHp())*100.0);
    }
    private void crop(List<SourceUiPanel.Draw> out,String id,String resource,float x,float y,int[] rect,int tint){
        var t=textures.get(resource);if(t==null)throw new IllegalArgumentException("missing Tag texture");
        if(rect[2]<=0 || rect[3]<=0)return;
        out.add(new SourceUiPanel.Draw(id,0,0,resource,x,y,rect[2],rect[3],
                (float)rect[0]/t.width(),(float)rect[1]/t.height(),(float)(rect[0]+rect[2])/t.width(),(float)(rect[1]+rect[3])/t.height(),tint));
    }
    private static int[] rect(JsonArray a){int[] r=new int[a.size()];for(int i=0;i<r.length;i++)r[i]=a.get(i).getAsInt();return r;}
    public List<SourceUiPanel.Draw> draws(SourceTagView v,boolean modal){
        if(textures.isEmpty() || v==null || !v.running() || !modal)return List.of();
        List<SourceUiPanel.Draw> out=new ArrayList<>();String atlas=data.getAsJsonObject("textures").getAsJsonObject(dev.capsulearena.content.SourceEngineResources.get().texture("gridHudAtlas")).get("resource").getAsString();
        // Explicit MC placement adapter. Literal deck bounds/slot offsets are
        // not interpreted as fixed physical/GUI pixels on a full-screen game.
        float ox=(1024-462)/2f-24,oy=(768-171)/2f-29;
        for(int i=0;i<v.banks().size();i++){
            var offset=data.getAsJsonArray("slotOffsets").get(i).getAsJsonArray();float x=ox+offset.get(0).getAsFloat(),y=oy+offset.get(1).getAsFloat();
            int state=state(v,i);String id="tag-bank-"+i;
            crop(out,id+"-frame",atlas,x,y,rect(data.getAsJsonArray(state==0?"frameReady":"frameOther")),0xFFFFFFFF);
            var portrait=data.getAsJsonObject("portraits").getAsJsonObject(Integer.toString(v.banks().get(i).unitId()));
            if(portrait==null)throw new IllegalArgumentException("unmapped native Tag portrait "+v.banks().get(i).unitId());
            var uv=portrait.getAsJsonArray("uv");out.add(new SourceUiPanel.Draw(id+"-portrait",state,0,portrait.get("resource").getAsString(),x+5,y-7,92,92,
                    uv.get(0).getAsFloat(),uv.get(1).getAsFloat(),uv.get(2).getAsFloat(),uv.get(3).getAsFloat(),state==0?0xFFFFFFFF:state==1?0xB4646464:0xB40A0A0A));
            crop(out,id+"-hp-backing",atlas,x-16,y+96,rect(data.getAsJsonArray("hpBacking")),0xFFFFFFFF);
            int[] fill=rect(data.getAsJsonArray("hpFill"));fill[2]=hpWidth(v.banks().get(i));
            crop(out,id+"-hp-fill",atlas,x-14,y+97,fill,0xFFFFFFFF);
        }
        if(v.shipId()!=0){
            var ship=data.getAsJsonObject("ships").getAsJsonObject(Integer.toString(v.shipId()));
            if(ship==null)throw new IllegalArgumentException("unmapped native Tag ship");
            var offset=data.getAsJsonArray("shipOffset");float x=ox+offset.get(0).getAsFloat(),y=oy+offset.get(1).getAsFloat();
            // 66A350 owner+B00!=-1 is NOT implied by possession of a ship id.
            // Ship scene is not migrated: show native unavailable tint/frame.
            crop(out,"tag-ship-frame",atlas,x+5,y,rect(data.getAsJsonArray("frameOther")),0xFFFFFFFF);
            crop(out,"tag-ship-picture",ship.get("resource").getAsString(),x,y,rect(ship.getAsJsonArray("sourceRect")),0xB40A0A0A);
        }
        return List.copyOf(out);
    }
}
