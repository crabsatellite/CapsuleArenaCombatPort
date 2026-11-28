package dev.capsulearena.infra;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

final class TransformMetadataOracleBindingTest {
    @TempDir Path temporary;
    private static final Path UNIT=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/11126.json"));
    private static final String ORIGINAL="45c542a2c40be0d4d482877fa125356e752ff6e680ee2a72b9fffa870690b3aa";
    @Test void originalOracleHashIsRecoveredWithoutRewritingItsReceipt()throws Exception{
        TransformMetadataOracleBinding.assertMatches(UNIT,ORIGINAL,"11126 metadata only");
    }
    @Test void unrelatedChangesAndFalsifiedMetadataAreRefused()throws Exception{
        for(String change:new String[]{"combat","selector","missing"}){
            var unit=JsonParser.parseString(Files.readString(UNIT)).getAsJsonObject();
            if(change.equals("combat"))unit.getAsJsonObject("combat").addProperty("unexpectedOracleChange",true);
            if(change.equals("selector"))unit.getAsJsonObject("transformation").addProperty("runtimeAnimationSelector","static-grid-131");
            if(change.equals("missing"))unit.getAsJsonObject("transformation").remove("liveBankBranches");
            Path file=temporary.resolve("11126.json");Files.writeString(file,new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(unit)+"\n");
            assertThrows(AssertionError.class,()->TransformMetadataOracleBinding.assertMatches(file,ORIGINAL,change),change);
        }
    }
}
