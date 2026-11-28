package dev.capsulearena.client.hud;

import net.minecraft.client.Minecraft;
import dev.capsulearena.hud.SourceRoomShipPanel;
import dev.capsulearena.network.*;

/** Source-art selection; server resolves keyed0096 fields, never client stats. */
public final class ArenaRoomShipScreen extends ArenaSourceDialogScreen {
    private final SourceRoomShipPanel ships;
    private final RoomSnapshotPayload snapshot;
    public ArenaRoomShipScreen(RoomSnapshotPayload p){this(p,new SourceRoomShipPanel());}
    private ArenaRoomShipScreen(RoomSnapshotPayload p,SourceRoomShipPanel s){super(s.panel(),ignored->{});snapshot=p;ships=s;}
    @Override public boolean mouseClicked(double x,double y,int button){return !ArenaRoomClient.waiting() && super.mouseClicked(x,y,button);}
    @Override public boolean mouseReleased(double x,double y,int button){
        if(ArenaRoomClient.waiting())return false;String name=panel().pressed();boolean used=super.mouseReleased(x,y,button);if(!used)return false;
        if(name.equals("CloseBtn")){onClose();return true;}
        int ship=ships.activate(name);var p=ArenaRoomClient.current();
        if(ship!=0 && p!=null && p.room().equals(snapshot.room()))ArenaRoomClient.send(RoomActionPayload.Action.SELECT_SHIP,p.room(),p.revision(),ship,0);
        return true;
    }
    @Override public void onClose(){var p=ArenaRoomClient.current();Minecraft.getInstance().setScreen(p==null?null:new ArenaRoomScreen(p));}
}
