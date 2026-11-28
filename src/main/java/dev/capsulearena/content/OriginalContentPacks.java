package dev.capsulearena.content;

import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.neoforged.neoforge.event.AddPackFindersEvent;

import java.util.HashMap;
import java.util.Locale;
import java.util.Optional;

/** Registers the configured {@link OriginalContentRoot}, or the resource folders of the configured
 * {@link ContentPacks}, as required resource and data packs: the counterparts of the private content
 * mod's resources. Nothing when neither is configured. */
public final class OriginalContentPacks {
    private OriginalContentPacks(){}
    public static void register(AddPackFindersEvent event){
        var root=OriginalContentRoot.get();
        if(root!=null)add(event,"capsulearena/original_content",Component.literal("Original content input"),root);
        var occurrences = new HashMap<String, Integer>();
        for (var folder : ContentPacks.resourceFolders()) {
            String baseId = "capsulearena/content/" + folder.getFileName().toString().toLowerCase(Locale.ROOT);
            int occurrence = occurrences.merge(baseId, 1, Integer::sum);
            // The first folder keeps its existing pack ID. Later folders use a child ID
            // to preserve the configured load order without replacing another repository entry.
            String id = occurrence == 1 ? baseId : baseId + "/" + occurrence;
            add(event, id, Component.literal("Content pack resources: " + folder.getFileName()), folder);
        }
    }
    static void add(AddPackFindersEvent event,String id,Component title,java.nio.file.Path folder){
        var info=new PackLocationInfo(id,title,PackSource.BUILT_IN,Optional.empty());
        var pack=Pack.readMetaAndCreate(info,new PathPackResources.PathResourcesSupplier(folder),event.getPackType(),
                new PackSelectionConfig(true,Pack.Position.TOP,false));
        if(pack==null)throw new IllegalStateException("content folder lacks a valid pack.mcmeta for "+event.getPackType()+": "+folder);
        event.addRepositorySource(consumer->consumer.accept(pack));
    }
}
