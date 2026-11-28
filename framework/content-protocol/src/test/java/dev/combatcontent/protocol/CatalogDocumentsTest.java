package dev.combatcontent.protocol;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CatalogDocumentsTest {
    @Test void catalogueAndBootstrapAreStrictExplicitAndIndependentFromArtworkNames(){
        var id=new ContentId("authored:robot");var index=new CatalogIndex(Map.of(id,"a".repeat(64)),id);assertEquals(index,CatalogIndex.decode(index.encode()));
        var none=new ContentBootstrap(List.of(),List.of(),null,"if_missing");assertEquals(none,ContentBootstrap.decode(none.encode()));
        var explicit=new ContentBootstrap(List.of("assets/authored/custom/"),List.of("my_pack"),id,"replace");assertEquals(explicit,ContentBootstrap.decode(explicit.encode()));
        assertThrows(IllegalArgumentException.class,()->new CatalogIndex(Map.of(id,"bad"),id));assertThrows(IllegalArgumentException.class,()->new CatalogIndex(Map.of(),id));
        assertThrows(IllegalArgumentException.class,()->new ContentBootstrap(List.of(),List.of("../elsewhere"),id,"replace"));assertThrows(IllegalArgumentException.class,()->new ContentBootstrap(List.of("assets/../elsewhere/"),List.of(),id,"replace"));
        assertThrows(IllegalArgumentException.class,()->CatalogIndex.decode("{\"format\":\"combat-content-catalog\",\"version\":1,\"version\":1,\"current\":{},\"defaultProgram\":\"\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class,()->ContentBootstrap.decode(new String(none.encode(),java.nio.charset.StandardCharsets.UTF_8).replace("if_missing","guess_first").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
}
