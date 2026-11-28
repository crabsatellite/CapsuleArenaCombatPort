package dev.capsulearena.client.hud;

import net.minecraft.client.Minecraft;
import dev.capsulearena.hud.SourceRoomPanel;
import dev.capsulearena.network.*;

/** Source prepare/start/cancel sprites; MC phase authority and result summary.
 * Not an original results/rewards dialog reproduction. Escape only closes UI;
 * explicit leave is available with Backspace, never a vanilla widget. */
public final class ArenaRoomScreen extends ArenaSourceDialogScreen {
    private final RoomSnapshotPayload snapshot;
    public ArenaRoomScreen(RoomSnapshotPayload p) {super(SourceRoomPanel.lobby(p.view(),Minecraft.getInstance().player.getUUID()),ignored -> {});snapshot=p;}
    public RoomSnapshotPayload snapshot() {return snapshot;}
    @Override public boolean mouseClicked(double x,double y,int button) {return !ArenaRoomClient.waiting() && super.mouseClicked(x,y,button);}
    @Override public boolean mouseReleased(double x,double y,int button) {
        if(ArenaRoomClient.waiting())return false;String name=panel().pressed();boolean yes=super.mouseReleased(x,y,button);if(!yes)return false;
        switch(name) {
            case "UnitChangeBtn" -> Minecraft.getInstance().setScreen(new ArenaRoomCatalogScreen(snapshot));
            case "ReadyBtn" -> send(RoomActionPayload.Action.READY,1);
            case "CancelBtn" -> send(RoomActionPayload.Action.READY,0);
            case "StartBtn" -> send(snapshot.phase()==3?RoomActionPayload.Action.REPLAY:RoomActionPayload.Action.START,0);
        }return true;
    }
    private void send(RoomActionPayload.Action action,int value) {ArenaRoomClient.send(action,snapshot.room(),snapshot.revision(),value,0);}
    /** In the results phase, the persona badges (HudPersona.Badge) of the viewer's unit over its unit frame. */
    @Override protected java.util.List<dev.capsulearena.hud.SourceUiPanel.Draw> overlayDraws() {
        if(snapshot.phase()!=3)return java.util.List.of();
        var seat=snapshot.seats().stream().filter(s->s.pilot().equals(Minecraft.getInstance().player.getUUID())).findFirst().orElse(null);
        var unit=seat==null?null:dev.capsulearena.data.UnitRegistry.getUnit(Integer.toString(seat.unit()));
        var persona=unit==null?null:unit.getHudPersona();
        if(persona==null || persona.results().isEmpty())return java.util.List.of();
        var root=panel().dialog().root();
        var frame=panel().dialog().children().stream().filter(w->w.name().equals("UnitFrameIcon")).findFirst().orElseThrow();
        String texture=ArenaPersonaHudRenderer.texture(persona).toString();
        var draws=new java.util.ArrayList<dev.capsulearena.hud.SourceUiPanel.Draw>();
        for(var badge:persona.results()) {
            int[] r=persona.sprite(badge.sprite());
            int w=(int)Math.round(r[2]*persona.scale()),h=(int)Math.round(r[3]*persona.scale());
            float x=root.x()+frame.x()+badge.x()-(badge.center()?w/2f:0),y=root.y()+frame.y()+badge.y();
            draws.add(new dev.capsulearena.hud.SourceUiPanel.Draw("persona:"+badge.sprite(),0,0,texture,x,y,w,h,
                    (float)r[0]/persona.width(),(float)r[1]/persona.height(),(float)(r[0]+r[2])/persona.width(),(float)(r[1]+r[3])/persona.height(),-1));
        }
        return java.util.List.copyOf(draws);
    }
    @Override public boolean keyPressed(int key,int scan,int modifiers) {
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_D && snapshot.mode() == 11 && snapshot.phase() == 0
                && snapshot.host().equals(Minecraft.getInstance().player.getUUID()) && !ArenaRoomClient.waiting()) {
            send(RoomActionPayload.Action.AI_DIFFICULTY, (snapshot.aiDifficulty() + 1) % 3);
            return true;
        }
        if(key==org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE){send(RoomActionPayload.Action.LEAVE,0);return true;}
        if(snapshot.phase()==0 && dev.capsulearena.battle.SourceRoomRoster.deckMode(snapshot.mode()) && !ArenaRoomClient.waiting()) {
            if(key==org.lwjgl.glfw.GLFW.GLFW_KEY_S){Minecraft.getInstance().setScreen(new ArenaRoomShipScreen(snapshot));return true;}
            if(key==org.lwjgl.glfw.GLFW.GLFW_KEY_DELETE){send(RoomActionPayload.Action.REMOVE_LAST_BANK,0);return true;}
            int slot=key-org.lwjgl.glfw.GLFW.GLFW_KEY_1;
            var seat=snapshot.seats().stream().filter(s->s.pilot().equals(Minecraft.getInstance().player.getUUID())).findFirst().orElse(null);
            if(slot>=0 && slot<4 && seat!=null && slot<=seat.banks().size()) {
                Minecraft.getInstance().setScreen(new ArenaRoomCatalogScreen(snapshot,slot));return true;
            }
        }
        return super.keyPressed(key,scan,modifiers);
    }
}
