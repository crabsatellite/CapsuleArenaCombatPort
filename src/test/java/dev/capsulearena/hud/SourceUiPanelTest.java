package dev.capsulearena.hud;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceUiPanelTest {
    @Test void spriteClockUsesFloat32ThresholdOneAdvanceAndNoRemainder() throws Exception {
        try (var stream = getClass().getResourceAsStream(("/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/source-ui.json"))) {
            var json = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            var pack = json.getAsJsonObject("layouts").getAsJsonObject("0399").getAsJsonObject("root").getAsJsonArray("spritePacks").get(0).getAsJsonObject();
            pack.addProperty("autoPlay", true);
            var sprite = json.getAsJsonObject("sprites").getAsJsonObject(pack.get("path").getAsString());
            var frame = sprite.getAsJsonArray("frames").get(0).getAsJsonObject().deepCopy(); frame.addProperty("durationSourceUpdates", 2);
            var frames = new com.google.gson.JsonArray(); frames.add(frame); frames.add(frame.deepCopy()); sprite.add("frames",frames); sprite.addProperty("playbackRate",1.5f);
            try(var panel = new SourceUiPanel(SourceUiLibrary.parse(json),"0399")) {
                assertEquals(0,panel.draws().getFirst().frame()); panel.sourceUpdate(); assertEquals(0,panel.draws().getFirst().frame());
                panel.sourceUpdate(); assertEquals(1,panel.draws().getFirst().frame());
                panel.sourceUpdate(); assertEquals(1,panel.draws().getFirst().frame()); // no carried 1.0 remainder
                panel.sourceUpdate(); assertEquals(0,panel.draws().getFirst().frame());
                panel.setVisible("Dlg",false); panel.sourceUpdate(); panel.sourceUpdate();
                assertTrue(panel.draws().isEmpty()); panel.setVisible("Dlg",true);
                assertEquals(1,panel.draws().getFirst().frame()); // hidden dialog children still update
            }
            sprite.addProperty("playbackRate",100f);
            try(var panel = new SourceUiPanel(SourceUiLibrary.parse(json),"0399")) {panel.sourceUpdate(); assertEquals(1,panel.draws().getFirst().frame());}
            sprite.addProperty("playbackRate",2f);
            try(var panel = new SourceUiPanel(SourceUiLibrary.parse(json),"0399")) {panel.sourceUpdate(); assertEquals(1,panel.draws().getFirst().frame());}
        }
    }
    @Test void nineSourceLayoutsKeepRecordAndSpriteIdentityNotWidgetGuesses() {
        var library = SourceUiLibrary.bundled(); assertEquals(9, library.dialogIds().size());
        assertEquals(5,library.dialog("1035").children().size());
        assertEquals("sprs\\13188.spr",library.dialog("1035").widget("RespawnGageIcon0").packs().getFirst().path());
        assertEquals(179, library.dialog("1338").children().size());
        for (String id : library.dialogIds()) {
            try (var panel = new SourceUiPanel(library, id)) {
                assertFalse(panel.draws().isEmpty());
                for (var draw : panel.draws()) assertTrue(draw.texture().startsWith((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/source-ui/")));
            }
        }
        var left = library.dialog("1338").widget("PageLeftBtn");
        assertEquals("sprs\\13211.spr", left.packs().get(0).path());
        assertEquals("sprs\\13212.spr", left.packs().get(1).path());
        assertEquals("sprs\\13213.spr", left.packs().get(2).path());
    }
    @Test void viewportUsesOneTransformForDrawingHitTestingAndLetterboxAcrossGuiScales() {
        var library = SourceUiLibrary.bundled(); var w = library.dialog("1338").widget("PageLeftBtn");
        for (var size : new double[][] {{1024,768}, {640,360}, {426.6666667,320}, {533.3333333,240}, {2560,1080}}) {
            var v = SourceUiPanel.fit(size[0],size[1]);
            try (var panel = new SourceUiPanel(library,"1338")) {
                double x = v.x()+(w.x()+w.width()/2.0)*v.scale(), y=v.y()+(w.y()+w.height()/2.0)*v.scale();
                assertEquals("PageLeftBtn",panel.hit(v,x,y));
                assertEquals(w.x()+w.width()/2.0,v.sourceX(x),1e-6);
                assertEquals(w.y()+w.height()/2.0,v.sourceY(y),1e-6);
                assertEquals("",panel.hit(v,v.x()-1,y));
                assertEquals("",panel.hit(v,x,v.y()+768*v.scale()));
            }
        }
        assertThrows(IllegalArgumentException.class,()->SourceUiPanel.fit(Double.NaN,720));
        assertThrows(IllegalArgumentException.class,()->SourceUiPanel.fit(0,720));
    }
    @Test void buttonOwnsIdleHoverPressReleaseAndDoesNotFireOnDragDisableOrOldScreen() {
        var library = SourceUiLibrary.bundled(); var panel = new SourceUiPanel(library,"1338");
        var v=SourceUiPanel.fit(1024,768); var w=panel.dialog().widget("PageLeftBtn");
        double x=w.x()+5,y=w.y()+5;
        assertEquals(0,pack(panel,"PageLeftBtn")); panel.move(v,x,y); assertEquals(1,pack(panel,"PageLeftBtn"));
        assertTrue(panel.press(v,x,y)); assertEquals(2,pack(panel,"PageLeftBtn"));
        assertEquals("PageLeftBtn",panel.release(v,x,y)); assertEquals(1,pack(panel,"PageLeftBtn"));
        panel.press(v,x,y); assertEquals("",panel.release(v,0,0)); assertEquals("",panel.pressed());
        panel.press(v,x,y); panel.setEnabled("PageLeftBtn",false);
        assertEquals("",panel.release(v,x,y)); assertEquals("",panel.hit(v,x,y));
        panel.setEnabled("PageLeftBtn",true); panel.press(v,x,y); panel.setVisible("Dlg",false);
        assertEquals("",panel.release(v,x,y)); assertTrue(panel.draws().isEmpty());
        panel.setVisible("Dlg",true); panel.close(); assertTrue(panel.draws().isEmpty());
        assertEquals("",panel.release(v,x,y)); assertFalse(panel.press(v,x,y));
        assertThrows(IllegalStateException.class,()->panel.setVisible("PageLeftBtn",true));
    }
    @Test void spriteOriginSubtractsFloatOffsetAndAddsRootWithoutUsingOpaqueFramePivot() {
        var library=SourceUiLibrary.bundled();
        for (String id:library.dialogIds()) try(var panel=new SourceUiPanel(library,id)) {
            for(var draw:panel.draws()) {
                var w=panel.dialog().root().name().equals(draw.widget())?panel.dialog().root():panel.dialog().widget(draw.widget());
                var p=w.packs().get(draw.pack());
                float x=(w==panel.dialog().root()?0:panel.dialog().root().x())+w.x()-p.offsetX();
                float y=(w==panel.dialog().root()?0:panel.dialog().root().y())+w.y()-p.offsetY();
                assertEquals(x,draw.x()); assertEquals(y,draw.y());
            }
        }
    }
    @Test void separateScreenLifetimesNeverShareInputOrSpriteClock() {
        var lib=SourceUiLibrary.bundled();
        try(var first=new SourceUiPanel(lib,"1338");var second=new SourceUiPanel(lib,"1338")) {
            var v=SourceUiPanel.fit(1024,768); var w=first.dialog().widget("PageLeftBtn");
            first.press(v,w.x()+5,w.y()+5); for(int i=0;i<100;i++)first.sourceUpdate();
            assertEquals(2,pack(first,"PageLeftBtn")); assertEquals(0,pack(second,"PageLeftBtn"));
            first.close(); assertEquals(0,pack(second,"PageLeftBtn"));
        }
    }
    private static int pack(SourceUiPanel panel,String name) { return panel.draws().stream().filter(d->d.widget().equals(name)).findFirst().orElseThrow().pack(); }
}
