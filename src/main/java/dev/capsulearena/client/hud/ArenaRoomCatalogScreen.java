package dev.capsulearena.client.hud;

import net.minecraft.client.Minecraft;
import dev.capsulearena.battle.SourceRoomUnitBanks;
import dev.capsulearena.hud.*;
import dev.capsulearena.network.*;

/** Same source catalog, but selection changes a lobby seat; never sandbox-spawns. */
public final class ArenaRoomCatalogScreen extends ArenaSourceDialogScreen {
    private final SourceCatalogPanel catalog;
    private final RoomSnapshotPayload snapshot;
    private final int bankSlot;
    public ArenaRoomCatalogScreen(RoomSnapshotPayload p) {this(p,0);}
    public ArenaRoomCatalogScreen(RoomSnapshotPayload p,int slot) {this(p,create(p),slot);}
    private static SourceCatalogPanel create(RoomSnapshotPayload p) {
        var c=SourceUnitCatalog.bundled();return new SourceCatalogPanel(c,c.entries().stream()
                .filter(e -> e.catalogEnabled() && !SourceRoomUnitBanks.forms(e.unitId(),p.mode()).isEmpty())
                .map(e -> new SourceCatalogPanel.Node(e,1)).toList(),SourceRoomPanel.library());
    }
    private ArenaRoomCatalogScreen(RoomSnapshotPayload p,SourceCatalogPanel c,int slot) {
        super(c.panel(),ignored -> {});snapshot=p;catalog=c;bankSlot=slot;
        if(dev.capsulearena.battle.SourceRoomRoster.deckMode(p.mode())) {
            SourceRoomPanel.label(panel(),"CollectStatic1","deck-slot-"+(slot+1));panel().setVisible("CollectStatic1",true);
        }
    }
    public SourceCatalogPanel catalog() {return catalog;}
    public int bankSlot(){return bankSlot;}
    @Override public void mouseMoved(double x,double y) {super.mouseMoved(x,y);catalog.updateHover();}
    @Override public boolean mouseClicked(double x,double y,int button) {return !ArenaRoomClient.waiting() && super.mouseClicked(x,y,button);}
    @Override public boolean mouseReleased(double x,double y,int button) {
        if(ArenaRoomClient.waiting())return false;String name=panel().pressed();boolean yes=super.mouseReleased(x,y,button);if(!yes)return false;
        if(name.equals("CloseBtn")){onClose();return true;}
        int unit=catalog.activate(name);var current=ArenaRoomClient.current();
        if(unit!=0 && current!=null && current.room().equals(snapshot.room()))
            ArenaRoomClient.send(dev.capsulearena.battle.SourceRoomRoster.deckMode(current.mode())?RoomActionPayload.Action.SELECT_BANK:RoomActionPayload.Action.SELECT,current.room(),current.revision(),unit,bankSlot);
        return true;
    }
    @Override public void onClose() {var p=ArenaRoomClient.current();Minecraft.getInstance().setScreen(p==null?null:new ArenaRoomScreen(p));}
}
