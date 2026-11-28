package dev.combatcontent.protocol;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class HudProtocolTest {
    @Test void authoredAtlasGlyphsAndVersionedPresentationCloseThroughExactPackTransportsWhileBadBindingsRefuse()throws Exception{
        var pack=FolderPack.load(Path.of("examples/workshop"));var hud=pack.huds().get(new ContentId("example:workshop_hud"));assertEquals(hud,HudDocument.decode(hud.encode()));assertEquals(pack,PackInput.canonical(pack).load());
        var p=pack.presentations().get(new ContentId("example:workshop_presentation"));assertEquals(hud.id(),p.hud());assertEquals(p,PresentationDocument.decode(p.encode()));var old=new PresentationDocument(p.id(),p.model(),p.sockets(),p.actions());assertEquals(1,JsonParser.parseString(new String(old.encode())).getAsJsonObject().get("version").getAsInt());assertEquals(old,PresentationDocument.decode(old.encode()));
        assertThrows(UnsupportedOperationException.class,()->hud.panels().clear());assertThrows(UnsupportedOperationException.class,()->hud.fonts().getFirst().glyphs().clear());assertThrows(IllegalArgumentException.class,()->hud.bind(Map.of()));
        var json=JsonParser.parseString(new String(hud.encode())).getAsJsonObject();json.addProperty("unknown",1);assertThrows(IllegalArgumentException.class,()->HudDocument.decode(json.toString().getBytes()));json.remove("unknown");json.getAsJsonArray("signals").get(2).getAsJsonObject().addProperty("type","TEXT");assertThrows(IllegalArgumentException.class,()->HudDocument.decode(json.toString().getBytes()));
        var outside=new HudDocument.Glyph(65,new HudDocument.Region(4090,4090,8,8),0,0,6);var font=new HudDocument.Font("digits",hud.fonts().getFirst().texture(),7,null,List.of(outside));var fonts=new ArrayList<>(hud.fonts());fonts.set(0,font);var invalid=new HudDocument(hud.id(),hud.canvas(),hud.signals(),fonts,hud.panels());assertThrows(IllegalArgumentException.class,()->invalid.bind(pack.textures()));
    }
    @Test void worldPanelIsAnExplicitVersionedExtensionAndRetainsAtlasBindings()throws Exception{
        var pack=FolderPack.load(Path.of("examples/workshop"));var hud=pack.huds().get(new ContentId("example:workshop_hud"));
        var vitals=hud.panels().stream().filter(p->p.id().equals("vitals")).findFirst().orElseThrow();var spritePanel=new HudDocument.Panel("world_vitals",HudDocument.Scope.ACTOR,List.of(0d,0d),List.of(0d,0d),vitals.rect(),List.of(0d,0d),false,vitals.elements().stream().filter(e->e instanceof HudDocument.Sprite).toList());var world=new HudDocument.World("world_vitals","hud.health",0,3,0,.01,96,"camera");var authored=new HudDocument(hud.id(),hud.canvas(),hud.signals(),hud.fonts(),List.of(spritePanel),world);
        var encoded=authored.encode();var json=JsonParser.parseString(new String(encoded)).getAsJsonObject();assertEquals(2,json.get("version").getAsInt());assertEquals(authored,HudDocument.decode(encoded));authored.bind(pack.textures());
        assertThrows(IllegalArgumentException.class,()->new HudDocument.World("vitals","hud.health",0,0,0,0,96,"camera"));
    }
    @Test void packLinkingRejectsAWorldHudSocketThatThePresentationDoesNotDeclare()throws Exception{
        var pack=FolderPack.load(Path.of("examples/workshop"));var hud=pack.huds().get(new ContentId("example:workshop_hud"));var vitals=hud.panels().stream().filter(p->p.id().equals("vitals")).findFirst().orElseThrow();var panel=new HudDocument.Panel("world_vitals",HudDocument.Scope.ACTOR,List.of(0d,0d),List.of(0d,0d),vitals.rect(),List.of(0d,0d),false,vitals.elements().stream().filter(e->e instanceof HudDocument.Sprite).toList());var badHud=new HudDocument(hud.id(),hud.canvas(),hud.signals(),hud.fonts(),List.of(panel),new HudDocument.World("world_vitals","missing.socket",0,3,0,.01,96,"camera"));var input=PackInput.canonical(pack);var members=new HashMap<String,byte[]>();for(var entry:pack.manifest().entries())members.put(entry.path(),input.read(entry));var hudEntry=pack.manifest().entries().stream().filter(e->e.id().equals(hud.id())).findFirst().orElseThrow();members.put(hudEntry.path(),badHud.encode());var entries=pack.manifest().entries().stream().map(e->e.id().equals(hud.id())?new PackManifest.Entry(e.id(),e.kind(),e.path(),FolderPack.sha256(badHud.encode())):e).toList();var manifest=new PackManifest(pack.manifest().id(),pack.manifest().license(),entries);assertThrows(IllegalArgumentException.class,()->PackInput.of(manifest,(e,l)->members.get(e.path())).load());
    }
}
