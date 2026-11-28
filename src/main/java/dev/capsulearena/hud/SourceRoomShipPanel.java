package dev.capsulearena.hud;

import dev.capsulearena.battle.SourceTagShipData;
import java.util.*;

/** Explicit MC ship picker on the unit catalogue panel's canvas. Native ship pixels, not
 * native inventory/cost/skill semantics or original ship-picker layout parity. */
public final class SourceRoomShipPanel {
    private final SourceUiPanel panel=new SourceUiPanel(SourceRoomPanel.library(),dev.capsulearena.content.SourceEngineResources.get().panelId("unitCatalogPanel"));
    private final List<Integer> ships=SourceTagShipData.profiles().keySet().stream().sorted().toList();
    private int page;
    public SourceRoomShipPanel() {
        for(var w:panel.dialog().children())panel.setVisible(w.name(),false);
        for(String name:List.of("PageLeftBtn","PageRightBtn"))panel.setVisible(name,true);
        bind();
    }
    public SourceUiPanel panel(){return panel;}
    public int page(){return page;}
    private void bind() {
        for(int i=0;i<21;i++) {
            int index=page*21+i;boolean present=index<ships.size();
            panel.setVisible("UnitIcon"+i,present);panel.bindInteraction("UnitIcon"+i,present);panel.setVisible("UnitNameStatic"+i,present);
            if(present){int id=ships.get(index);panel.bindFittedSprite("UnitIcon"+i,"room-ship/"+id);SourceRoomPanel.label(panel,"UnitNameStatic"+i,"ship-"+id);}
        }
        panel.setEnabled("PageLeftBtn",page>0);panel.setEnabled("PageRightBtn",(page+1)*21<ships.size());panel.clearInput();
    }
    public int activate(String name) {
        if(name.equals("PageLeftBtn") && page>0){page--;bind();return 0;}
        if(name.equals("PageRightBtn") && (page+1)*21<ships.size()){page++;bind();return 0;}
        for(int i=0;i<21;i++)if(name.equals("UnitIcon"+i) && page*21+i<ships.size())return ships.get(page*21+i);
        return 0;
    }
}
