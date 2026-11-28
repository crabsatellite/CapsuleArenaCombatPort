package dev.capsulearena.hud;

import java.util.*;

/** 21-slot source canvas controller. Caller supplies literal node flags and selection authority.
 * MC serialized-order browsing is not the original inventory/ownership/filter producer. */
public final class SourceCatalogPanel implements AutoCloseable {
    public static final int PAGE_SIZE = 21;
    public record Node(SourceUnitCatalog.Entry entry, int flag8Raw) {}
    private final SourceUiPanel panel;
    private final List<Node> nodes;
    private int page;
    private int selectedUnit;
    public SourceCatalogPanel(SourceUnitCatalog catalog, List<Node> nodes) {
        this(catalog,nodes,catalog.library());
    }
    public SourceCatalogPanel(SourceUnitCatalog catalog,List<Node> nodes,SourceUiLibrary library) {
        this.nodes=List.copyOf(nodes); panel=new SourceUiPanel(library,dev.capsulearena.content.SourceEngineResources.get().panelId("unitCatalogPanel"));
        // Unbound filter/edit/ownership controls are not advertised as functional.
        for (var w : panel.dialog().children()) if (w.typeRaw()==4 && !w.name().equals("PageLeftBtn")
                && !w.name().equals("PageRightBtn") && !w.name().equals("CloseBtn")) panel.setEnabled(w.name(),false);
        for (String name : List.of("CollectStatic0","CollectStatic1","NoUnitStatic")) panel.setVisible(name,false);
        for (var w : panel.dialog().children()) if (w.name().startsWith("ExceptionIcon") || w.name().startsWith("UnitRankIcon")
                || w.name().startsWith("InertPageIcon") || w.name().startsWith("ActivePageIcon")
                || w.name().startsWith("PageIcon") || w.name().equals("CollectBIcon") || w.name().equals("CollectYIcon")) panel.setVisible(w.name(),false);
        bindPage();
    }
    public SourceUiPanel panel() { return panel; }
    public int page() { return page; }
    public int pageCount() { return (nodes.size()+PAGE_SIZE-1)/PAGE_SIZE; }
    public int selectedUnit() { return selectedUnit; }
    public void showAdapterStatus(int status) {
        panel.bindSprites("CollectStatic1",List.of(new SourceUiLibrary.Pack("mc-label/status-"+status,0,0,false)));
        panel.setVisible("CollectStatic1",true);
    }
    public List<Node> visibleNodes() { int start=page*PAGE_SIZE; return nodes.subList(start,Math.min(start+PAGE_SIZE,nodes.size())); }
    public boolean goToPage(int next) {
        if (next<0 || next>=pageCount() || next==page || panel.isClosed()) return false;
        page=next; bindPage(); return true;
    }
    /** Selection is local intent only. Caller still validates and acknowledges on the server. */
    public int activate(String name) {
        if (panel.isClosed()) return 0;
        if (name.equals("PageLeftBtn")) {goToPage(page-1);return 0;}
        if (name.equals("PageRightBtn")) {goToPage(page+1);return 0;}
        for (int slot=0;slot<visibleNodes().size();slot++) if (name.equals("UnitIcon"+slot)) {
            selectedUnit=visibleNodes().get(slot).entry.unitId(); bindPage(); return selectedUnit;
        }
        return 0;
    }
    private void bindPage() {
        var visible=visibleNodes();
        for (int slot=0;slot<PAGE_SIZE;slot++) {
            boolean present=slot<visible.size(); String icon="UnitIcon"+slot, label="UnitNameStatic"+slot;
            panel.bindSprites(icon,present?List.of(new SourceUiLibrary.Pack(visible.get(slot).entry.sprite(visible.get(slot).flag8Raw),0,0,false)):List.of());
            if(present && visible.get(slot).entry.sprite(visible.get(slot).flag8Raw).startsWith("catalog/world/"))
                panel.bindFittedSprite(icon,visible.get(slot).entry.sprite(visible.get(slot).flag8Raw));
            String text=present?visible.get(slot).entry.labelSprite():"";
            panel.bindSprites(label,text.isEmpty()?List.of():List.of(new SourceUiLibrary.Pack(text,0,0,false)));
            panel.setVisible(icon,present); panel.setVisible(label,present && !text.isEmpty()); panel.bindInteraction(icon,present);
            panel.setVisible("UnitSelectedIcon"+slot,present && visible.get(slot).entry.unitId()==selectedUnit);
            panel.setVisible("UnitSelectIcon"+slot,false);
        }
        panel.setEnabled("PageLeftBtn",page>0); panel.setEnabled("PageRightBtn",page+1<pageCount());
        panel.clearInput();
    }
    public void updateHover() {
        for (int slot=0;slot<PAGE_SIZE;slot++) panel.setVisible("UnitSelectIcon"+slot,
                slot<visibleNodes().size() && panel.hovered().equals("UnitIcon"+slot));
    }
    @Override public void close() { panel.close();selectedUnit=0; }
}
