package dev.capsulearena.client.hud;

import net.minecraft.client.Minecraft;
import dev.capsulearena.hud.SourceCatalogPanel;
import dev.capsulearena.hud.SourceUnitCatalog;
import dev.capsulearena.network.HangarSelectPayload;
import dev.capsulearena.network.HangarReplyPayload;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.UUID;

/** Source canvas; creative test-drive or explicitly craftable world assembly. */
public final class ArenaHangarScreen extends ArenaSourceDialogScreen {
    private final SourceCatalogPanel catalog;
    private UUID pending;
    private int pendingUnit;
    private int waitingTicks;
    private HangarReplyPayload lastReply;
    public ArenaHangarScreen() {this(create());}
    private static SourceCatalogPanel create() {
        var player=Minecraft.getInstance().player;
        boolean world=player!=null && (dev.capsulearena.battle.WorldMechService.holdsKit(player) || !player.isCreative());
        var source=world?SourceUnitCatalog.world():SourceUnitCatalog.bundled();
        // Explicit creative all-catalog access policy, NOT native inventory flag production.
        var panel=new SourceCatalogPanel(source,source.entries().stream().filter(e -> world || e.catalogEnabled())
                .map(e -> new SourceCatalogPanel.Node(e,1)).toList());
        panel.showAdapterStatus(world?(dev.capsulearena.battle.WorldMechService.holdsKit(player)?9:8):0);return panel;
    }
    private ArenaHangarScreen(SourceCatalogPanel panel) {super(panel.panel(),ignored -> {});catalog=panel;}
    public SourceCatalogPanel catalog() {return catalog;}
    public HangarReplyPayload lastReply() {return lastReply;}
    @Override public void mouseMoved(double x,double y) {super.mouseMoved(x,y);catalog.updateHover();}
    @Override public boolean mouseReleased(double x,double y,int button) {
        if (button!=0 || pending!=null) return false;
        String pressed=panel().pressed();boolean released=super.mouseReleased(x,y,button);
        if (released) activate(pressed);
        return released;
    }
    private void activate(String widget) {
        if (widget.equals("CloseBtn")) {onClose();return;}
        int unit=catalog.activate(widget);
        if (unit==0) return;
        pending=UUID.randomUUID();pendingUnit=unit;waitingTicks=0;catalog.showAdapterStatus(7);
        PacketDistributor.sendToServer(new HangarSelectPayload(pending,unit));
    }
    public void reply(HangarReplyPayload reply) {
        if (panel().isClosed() || pending==null || !pending.equals(reply.request()) || pendingUnit!=reply.unitId()) return;
        lastReply=reply;pending=null;
        if (reply.status()==0) onClose(); else catalog.showAdapterStatus(reply.status());
    }
    @Override public void tick() {
        super.tick();
        if (pending!=null && ++waitingTicks>100) {pending=null;catalog.showAdapterStatus(5);}
    }
    @Override public boolean mouseClicked(double x,double y,int button) {return pending==null && super.mouseClicked(x,y,button);}
    @Override public void removed() {pending=null;catalog.close();super.removed();}
    public static void receive(HangarReplyPayload reply) {
        if (Minecraft.getInstance().screen instanceof ArenaHangarScreen screen) screen.reply(reply);
    }
}
