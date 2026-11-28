package dev.capsulearena.client.hud;

import net.minecraft.client.Minecraft;
import dev.capsulearena.hud.*;
import dev.capsulearena.network.*;
import java.util.*;

/** Original room-setting canvas; supported MC offers only, no fake unknown modes. */
public final class ArenaRoomSetupScreen extends ArenaSourceDialogScreen {
    private final List<RoomSnapshotPayload.Offer> offers;
    private int index,team=1;
    public ArenaRoomSetupScreen(RoomSnapshotPayload snapshot) {
        super(SourceRoomPanel.setup(1,1,0,false),ignored -> {});
        var list=new ArrayList<RoomSnapshotPayload.Offer>();
        for(int mode:dev.capsulearena.battle.SourceRoomRoster.supportedModes())
            list.add(new RoomSnapshotPayload.Offer(RoomActionPayload.NONE,0,mode,0));
        list.add(new RoomSnapshotPayload.Offer(RoomActionPayload.NONE,0,1,0,1));
        list.addAll(snapshot.offers());offers=List.copyOf(list);rebind();
        if(snapshot.status()!=0)SourceRoomPanel.label(panel(),"GameRoomNameEdit","status-"+Math.min(9,snapshot.status()));
    }
    private void rebind() {
        var offer=offers.get(index);
        boolean personal=offer.roomType()==1,ai=offer.mode()==11;
        SourceRoomPanel.label(panel(),"ModStatic",(personal?"personal-":"")+(offer.room().equals(RoomActionPayload.NONE)?"new-":"join-")+offer.mode());
        SourceRoomPanel.label(panel(),"TeamTypeStatic",ai?"ai-team":"team-"+(personal?0:team));SourceRoomPanel.label(panel(),"PersonNumberStatic",(ai?"ai-count-":"count-")+offer.count());
        panel().setVisible("TeamTypeLeftBtn",!personal && !ai);panel().setVisible("TeamTypeRightBtn",!personal && !ai);
    }
    @Override public boolean mouseClicked(double x,double y,int button) {return !ArenaRoomClient.waiting() && super.mouseClicked(x,y,button);}
    @Override public boolean mouseReleased(double x,double y,int button) {
        if(ArenaRoomClient.waiting())return false;String name=panel().pressed();boolean yes=super.mouseReleased(x,y,button);if(!yes)return false;
        switch(name) {
            case "CloseBtnW","MakeCancelBtnW" -> onClose();
            case "ModLeftBtn" -> {index=Math.floorMod(index-1,offers.size());rebind();}
            case "ModRightBtn" -> {index=(index+1)%offers.size();rebind();}
            case "TeamTypeLeftBtn","TeamTypeRightBtn" -> {team=3-team;rebind();}
            case "SettingOkBtn" -> {
                var o=offers.get(index);ArenaRoomClient.send(o.room().equals(RoomActionPayload.NONE)?RoomActionPayload.Action.CREATE:RoomActionPayload.Action.JOIN,
                        o.room(),o.revision(),o.mode(),o.roomType()==1?0:o.mode()==11?1:team);
            }
        }return true;
    }
    public int selectedOffer() {return index;}
}
