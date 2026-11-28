package dev.combatcontent.protocol;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class UnitTableProtocolTest {
    private static JsonObject json(String text){return JsonParser.parseString(text).getAsJsonObject();}
    private static String ordered(JsonElement value){return new GsonBuilder().serializeNulls().create().toJson(value);}

    @Test void unitDocumentRoundTripsItsDefinitionExactly() {
        var definition=json("{\"name\":\"A\",\"stats\":{\"hp\":1200,\"rate\":0.1,\"neg\":-0.0},\"z\":[3,1]}");
        var unit=new UnitDocument(new ContentId("example:unit/a"),"example-host:unit/1",10001,definition);
        var again=UnitDocument.decode(unit.encode());
        assertEquals(unit,again);assertArrayEquals(unit.encode(),again.encode());
        assertEquals(ordered(definition),ordered(again.definition()));
        assertEquals("-0.0",again.definition().getAsJsonObject("stats").get("neg").getAsString(),"lexical numbers survive");
        var unnumbered=new UnitDocument(new ContentId("example:unit/b"),"example-host:unit/1",null,definition);
        assertNull(UnitDocument.decode(unnumbered.encode()).numericId());
    }
    @Test void unitDocumentRefusesItsDomainViolations() {
        var definition=new JsonObject();
        assertThrows(IllegalArgumentException.class,()->new UnitDocument(new ContentId("example:unit/a"),"no profile",1,definition));
        assertThrows(IllegalArgumentException.class,()->new UnitDocument(new ContentId("example:unit/a"),"example-host:unit/1",0,definition));
        var big=new JsonObject();big.addProperty("text","x".repeat(UnitDocument.MAX_DEFINITION_BYTES));
        assertThrows(IllegalArgumentException.class,()->new UnitDocument(new ContentId("example:unit/a"),"example-host:unit/1",1,big));
        var mutable=json("{\"a\":1}");var unit=new UnitDocument(new ContentId("example:unit/a"),"example-host:unit/1",1,mutable);
        mutable.addProperty("a",2);unit.definition().addProperty("a",3);
        assertEquals(1,unit.definition().get("a").getAsInt(),"definition is not shared");
    }

    private static TableFragmentDocument.Row row(String path,String key,long position,String value){
        return new TableFragmentDocument.Row("runtime/t.json",path.isEmpty()?List.of():List.of(path.split("/")),key,position,JsonParser.parseString(value));
    }
    @Test void fragmentsMergeInPositionOrderWhateverTheirLoadOrder() {
        var original=json("{\"schema\":1,\"profiles\":{\"b\":{\"v\":2},\"a\":{\"v\":1}},\"list\":[\"x\",\"y\",\"z\"],\"tail\":true}");
        var base=new TableFragmentDocument(new ContentId("example:base"),List.of(
                row("",null,0,"{\"schema\":1,\"profiles\":{},\"list\":[],\"tail\":true}"),row("list",null,1,"\"y\"")));
        var one=new TableFragmentDocument(new ContentId("example:one"),List.of(row("profiles","a",1,"{\"v\":1}"),row("list",null,2,"\"z\"")));
        var two=new TableFragmentDocument(new ContentId("example:two"),List.of(row("profiles","b",0,"{\"v\":2}"),row("list",null,0,"\"x\"")));
        for(var order:List.of(List.of(base,one,two),List.of(two,one,base),List.of(one,base,two))){
            var merged=TableFragmentDocument.merge(order).get("runtime/t.json");
            assertEquals(ordered(original),ordered(merged),"key and element order come from positions");
        }
        for(var fragment:List.of(base,one,two))assertEquals(fragment,TableFragmentDocument.decode(fragment.encode()));
    }
    @Test void identicalRowsCollapseAndConflictsAreRefused() {
        var base=new TableFragmentDocument(new ContentId("example:base"),List.of(row("",null,0,"{\"profiles\":{},\"list\":[]}")));
        var shared=List.of(row("profiles","w",5,"{\"v\":1}"),row("list",null,3,"7"));
        var merged=TableFragmentDocument.merge(List.of(base,new TableFragmentDocument(new ContentId("example:one"),shared),
                new TableFragmentDocument(new ContentId("example:two"),shared))).get("runtime/t.json");
        assertEquals("{\"profiles\":{\"w\":{\"v\":1}},\"list\":[7]}",ordered(merged));
        var conflict=new TableFragmentDocument(new ContentId("example:three"),List.of(row("profiles","w",5,"{\"v\":2}")));
        assertThrows(IllegalArgumentException.class,()->TableFragmentDocument.merge(List.of(base,conflict,new TableFragmentDocument(new ContentId("example:one"),shared))));
        var position=new TableFragmentDocument(new ContentId("example:four"),List.of(row("list",null,3,"8")));
        assertThrows(IllegalArgumentException.class,()->TableFragmentDocument.merge(List.of(base,position,new TableFragmentDocument(new ContentId("example:one"),shared))));
    }
    @Test void derivedCountsFollowAppendedRows() {
        var base=new TableFragmentDocument(new ContentId("example:base"),List.of(
                row("",null,0,"{\"entryCount\":{\"derivedCount\":[\"entries\"]},\"nested\":{\"n\":{\"derivedCount\":[\"profiles\"]}},\"entries\":[],\"profiles\":{}}"),
                row("entries",null,0,"\"a\""),row("entries",null,1,"\"b\""),row("profiles","x",0,"1")));
        assertEquals("{\"entryCount\":2,\"nested\":{\"n\":1},\"entries\":[\"a\",\"b\"],\"profiles\":{\"x\":1}}",
                ordered(TableFragmentDocument.merge(List.of(base)).get("runtime/t.json")));
        var appended=new TableFragmentDocument(new ContentId("example:builtin"),List.of(row("entries",null,1L<<40,"\"c\""),row("profiles","y",1L<<40,"2")));
        assertEquals("{\"entryCount\":3,\"nested\":{\"n\":2},\"entries\":[\"a\",\"b\",\"c\"],\"profiles\":{\"x\":1,\"y\":2}}",
                ordered(TableFragmentDocument.merge(List.of(appended,base)).get("runtime/t.json")));
        var absent=new TableFragmentDocument(new ContentId("example:base"),List.of(row("",null,0,"{\"c\":{\"derivedCount\":[\"none\"]}}")));
        assertThrows(IllegalArgumentException.class,()->TableFragmentDocument.merge(List.of(absent)));
        var scalar=new TableFragmentDocument(new ContentId("example:base"),List.of(row("",null,0,"{\"c\":{\"derivedCount\":[\"v\"]},\"v\":1}")));
        assertThrows(IllegalArgumentException.class,()->TableFragmentDocument.merge(List.of(scalar)));
    }
    @Test void rowsNeedASkeletonWithAnEmptyCollection() {
        var rows=new TableFragmentDocument(new ContentId("example:one"),List.of(row("profiles","a",0,"1")));
        assertThrows(IllegalArgumentException.class,()->TableFragmentDocument.merge(List.of(rows)));
        var filled=new TableFragmentDocument(new ContentId("example:base"),List.of(row("",null,0,"{\"profiles\":{\"x\":0}}")));
        assertThrows(IllegalArgumentException.class,()->TableFragmentDocument.merge(List.of(filled,rows)));
        var missing=new TableFragmentDocument(new ContentId("example:base"),List.of(row("",null,0,"{}")));
        assertThrows(IllegalArgumentException.class,()->TableFragmentDocument.merge(List.of(missing,rows)));
        assertThrows(IllegalArgumentException.class,()->row("",null,1,"{}"));
        assertThrows(IllegalArgumentException.class,()->new TableFragmentDocument.Row("../t.json",List.of(),null,0,new JsonObject()));
    }
    @Test void aPackCarriesUnitsAndTableFragments(@TempDir Path folder) throws Exception {
        var unit=new UnitDocument(new ContentId("example:unit/a"),"example-host:unit/1",7,json("{\"name\":\"A\"}"));
        var fragment=new TableFragmentDocument(new ContentId("example:unit/a/tables"),List.of(row("",null,0,"{\"profiles\":{}}"),row("profiles","7",0,"{}")));
        Files.write(folder.resolve("unit.json"),unit.encode());Files.write(folder.resolve("tables.json"),fragment.encode());
        var manifest=new PackManifest(new ContentId("example:pack"),"LicenseRef-Example",List.of(
                new PackManifest.Entry(unit.id(),"unit","unit.json",FolderPack.sha256(unit.encode())),
                new PackManifest.Entry(fragment.id(),"table_fragment","tables.json",FolderPack.sha256(fragment.encode()))));
        Files.write(folder.resolve("pack.json"),manifest.encode());
        var pack=FolderPack.load(folder);
        assertEquals(unit,pack.units().get(unit.id()));assertEquals(fragment,pack.tableFragments().get(fragment.id()));
        assertEquals("{\"profiles\":{\"7\":{}}}",ordered(TableFragmentDocument.merge(pack.tableFragments().values()).get("runtime/t.json")));
    }
    @Test void hostDataRoundTripsAndLoadsFromAPack(@TempDir Path folder) throws Exception {
        var data=new HostDataDocument(new ContentId("example:media/index"),"example-host:media-index/1",json("{\"clips/a.ani\":{\"clip\":\"example:clip/a\"},\"n\":-0.0}"));
        var again=HostDataDocument.decode(data.encode());
        assertEquals(data,again);assertEquals(ordered(data.data()),ordered(again.data()));
        assertThrows(IllegalArgumentException.class,()->new HostDataDocument(new ContentId("example:a"),"no profile",new JsonObject()));
        Files.write(folder.resolve("index.json"),data.encode());
        var manifest=new PackManifest(new ContentId("example:pack"),"LicenseRef-Example",List.of(new PackManifest.Entry(data.id(),"host_data","index.json",FolderPack.sha256(data.encode()))));
        Files.write(folder.resolve("pack.json"),manifest.encode());
        assertEquals(data,FolderPack.load(folder).hostData().get(data.id()));
    }
}
