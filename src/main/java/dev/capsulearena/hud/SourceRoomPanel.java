package dev.capsulearena.hud;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import dev.capsulearena.battle.SourceRoomView;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Source-sprite bindings driven by the MC room authority, not inferred native
 * visibility consumers. Irrelevant map/item/password controls are not advertised. */
public final class SourceRoomPanel {
    private static final class Library {
        static final SourceUiLibrary VALUE=load();
        static SourceUiLibrary load() {
            try(var stream=dev.capsulearena.content.PrivateContentStreams.open(("/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/room-adapter.json"))) {
                if(stream==null)throw new IllegalStateException("missing room UI adapter");
                var library = SourceUnitCatalog.bundled().library().withGraphics(JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject());
                String ai = "assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root() + "/ai-room-labels.json";
                try (var labels = dev.capsulearena.content.PrivateContentStreams.open(ai)) {
                    if (labels != null) library = library.withGraphics(JsonParser.parseReader(new InputStreamReader(labels,StandardCharsets.UTF_8)).getAsJsonObject());
                }
                return library;
            }catch(java.io.IOException e){throw new IllegalStateException("room UI adapter",e);}
        }
    }
    public static SourceUiLibrary library(){return Library.VALUE;}
    public static SourceUiPanel setup(int mode,int team,int count,boolean join) {
        var p=new SourceUiPanel(Library.VALUE,dev.capsulearena.content.SourceEngineResources.get().panelId("roomSetupPanel"));
        Set<String> live=Set.of("BackIcon","SettingOkBtn","MakeCancelBtnW","CloseBtnW","ModLeftBtn","ModRightBtn",
                "TeamTypeLeftBtn","TeamTypeRightBtn","ModStatic","TeamTypeStatic","PersonNumberStatic","GameRoomNameEdit");
        for(var w:p.dialog().children())if(!live.contains(w.name()))p.setVisible(w.name(),false);
        label(p,"ModStatic",(join?"join-":"new-")+mode);label(p,"TeamTypeStatic","team-"+team);
        label(p,"PersonNumberStatic","count-"+count);label(p,"GameRoomNameEdit","scope");return p;
    }
    public static SourceUiPanel lobby(SourceRoomView snapshot,UUID viewer) {
        var p=new SourceUiPanel(Library.VALUE,dev.capsulearena.content.SourceEngineResources.get().panelId("roomLobbyPanel"));
        Set<String> live=Set.of("UnitRanderBackIcon","UnitFrameIcon","UnitNameStatic","UnitRankStatic","Static23","ExpStatic","ExpBarBackIcon",
                "StartBtn","ReadyBtn","CancelBtn","UnitChangeBtn");
        for(var w:p.dialog().children())if(!live.contains(w.name()))p.setVisible(w.name(),false);
        var seat=snapshot.seats().stream().filter(s -> s.pilot().equals(viewer)).findFirst().orElse(null);
        boolean host=snapshot.host().equals(viewer),lobby=snapshot.phase()==0,results=snapshot.phase()==3;
        // These overlapping source buttons are now explicit MC phase/authority bindings,
        // no longer the old render-fixture visibility mask.
        p.setVisible("StartBtn",host && (lobby || results));
        p.setVisible("ReadyBtn",!host && lobby && seat!=null && !seat.ready());
        p.setVisible("CancelBtn",!host && lobby && seat!=null && seat.ready());
        p.setEnabled("UnitChangeBtn",lobby);
        label(p,"Static23","count-"+snapshot.seats().size());label(p,"ExpStatic","mode-"+snapshot.mode());
        label(p,"UnitRankStatic",results?"winner-"+snapshot.winner():"status-"+Math.min(9,snapshot.status()));
        if(snapshot.mode()==11) {
            label(p,"Static23","ai-count-"+snapshot.seats().size());
            if (Library.VALUE.sprite("room-label/ai-difficulty-" + snapshot.aiDifficulty()) != null)
                label(p,"ExpStatic","ai-difficulty-" + snapshot.aiDifficulty());
            else label(p,"ExpStatic","ai-scope");
        }
        if(seat!=null) {
            if(snapshot.roomType()==1) {
                label(p,"ExpStatic","personal-mode-1");
                if(results)label(p,"UnitRankStatic","personal-rank-"+seat.rank());
            }
            var entry=SourceUnitCatalog.bundled().entry(seat.unit());
            if(entry!=null) {
                p.bindSprites("UnitNameStatic",entry.labelSprite().isEmpty()?List.of():List.of(new SourceUiLibrary.Pack(entry.labelSprite(),0,0,false)));
                p.bindFittedSprite("UnitRanderBackIcon",entry.sprite(1));
            }
            if(dev.capsulearena.battle.SourceRoomRoster.deckMode(snapshot.mode()) && lobby) {
                label(p,"Static23","deck-help");label(p,"ExpStatic","ship-"+seat.shipId());
            }
        }
        return p;
    }
    public static void label(SourceUiPanel panel,String widget,String label) {
        panel.bindSprites(widget,List.of(new SourceUiLibrary.Pack("room-label/"+label,0,0,false)));
    }
    private SourceRoomPanel() {}
}
