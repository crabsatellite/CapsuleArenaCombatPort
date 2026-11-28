package dev.combatcontent.runtime;

import dev.combatcontent.protocol.ContentId;
import java.nio.file.Path;

/** Independent plain-JVM acceptance helper; no Minecraft, parent registry or art fallback. */
public final class ContentCatalogColdReader {
    public static void main(String[] args)throws Exception{
        var catalog=new ContentCatalog(Path.of(args[0]));var id=new ContentId("example:workshop_scout");
        var old=catalog.exact(id,args[1]).orElseThrow();var current=catalog.current(id).orElseThrow();
        if(!current.digest().equals(args[2]))throw new IllegalStateException("cold current digest differs");
        float oldDamage=old.program().initial().weapons().getFirst().damage(),currentDamage=current.program().initial().weapons().getFirst().damage();
        if(oldDamage!=12||currentDamage!=22)throw new IllegalStateException("old generation fell back to current");
        System.out.println("COLD_CATALOG old="+oldDamage+" current="+currentDamage);
    }
}
