package dev.capsulearena.tools.convert;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ModelRigImporterTest {
    @TempDir Path directory;
    private static byte[] source(){
        var b=ByteBuffer.allocate(25+512+2*274).order(ByteOrder.LITTLE_ENDIAN);b.putInt(4).putInt(0x00414f5a).put((byte)5).putInt(0).putInt(2).putInt(0).putInt(0);
        b.put("Exact Case".getBytes(java.nio.charset.StandardCharsets.UTF_16LE));b.position(25+256);b.put("Later".getBytes(java.nio.charset.StandardCharsets.UTF_16LE));b.position(25+512);
        for(int i=0;i<2;i++){
            b.put((byte)0).put((byte)0).putInt(0).putInt(0);for(float v:ModelDocument.IDENTITY)b.putFloat(v);
            for(float v:new float[]{1,1,1,0,0,0,1,-0f,2,3})b.putFloat(v);for(float v:ModelDocument.IDENTITY)b.putFloat(v);
            for(int j=0;j<16;j++)b.putInt(j==3?0xffffffff:Float.floatToRawIntBits(ModelDocument.IDENTITY.get(j)));
            b.putInt(i).putInt(i==0?1:-1);for(int j=0;j<6;j++)b.putFloat(0);
        }return b.array();
    }
    @Test void entireRecipeQualifiesThenIdenticalAliasMembersAreSharedAndNeverOverwrite()throws Exception{
        byte[] bytes=source();Files.write(directory.resolve("model.mod"),bytes);var root=new JsonObject();root.addProperty("schemaVersion",1);root.addProperty("licenseDeclaration","Authored fixture");var rows=new JsonArray();var row=new JsonObject();row.addProperty("input","model.mod");row.addProperty("sha256",FolderPack.sha256(bytes));row.addProperty("sourceResource","fixture:one.mod");row.addProperty("rig","author:rig");row.addProperty("model","author:geometry");rows.add(row);var alias=row.deepCopy();alias.addProperty("sourceResource","fixture:two.mod");rows.add(alias);root.add("inputs",rows);Path recipe=directory.resolve("recipe.json"),output=directory.resolve("pack");Files.writeString(recipe,root.toString());
        ModelRigImporter.run(new String[]{recipe.toString(),output.toString()},System.out);assertTrue(Files.isRegularFile(output.resolve("pack.mcmeta")));
        try(var files=Files.list(output.resolve("assets/combatcontent/model-rigs"))){assertEquals(1,files.count());}
        Path full=directory.resolve("complete");ModelRigImporter.runModels(new String[]{recipe.toString(),full.toString()},System.out);var complete=JsonParser.parseString(Files.readString(full.resolve(("assets/"+ToolContentIdentity.namespace()+"/model-rig-inputs.json")))).getAsJsonObject();assertEquals(2,complete.get("schemaVersion").getAsInt());assertEquals(2,complete.getAsJsonArray("mappings").size());try(var files=Files.list(full.resolve("assets/combatcontent/mesh-data"))){assertEquals(1,files.count());}assertThrows(FileAlreadyExistsException.class,()->ModelRigImporter.runModels(new String[]{recipe.toString(),full.toString()},System.out));
        Path programs=directory.resolve("programs");ModelRigImporter.runPrograms(new String[]{recipe.toString(),programs.toString()},System.out);var programIndex=JsonParser.parseString(Files.readString(programs.resolve(("assets/"+ToolContentIdentity.namespace()+"/model-rig-inputs.json")))).getAsJsonObject();assertEquals(3,programIndex.get("schemaVersion").getAsInt());var programRows=programIndex.getAsJsonArray("mappings");assertEquals(2,programRows.size());assertEquals(programRows.get(0).getAsJsonObject().get("programResource"),programRows.get(1).getAsJsonObject().get("programResource"));try(var files=Files.list(programs.resolve("assets/combatcontent/presentation-programs"))){assertEquals(1,files.count());}assertTrue(JsonParser.parseString(Files.readString(programs.resolve("conversion-report.json"))).getAsJsonObject().get("originalReferenceBytesStillRequired").getAsBoolean());
        var rig=ModelRigImporter.convert(bytes,"model.mod",new ContentId("author:rig"),new ContentId("author:geometry"));assertEquals("node_1",rig.nodes().getFirst().parent());assertEquals("ffffffff",rig.nodes().getFirst().inverseBindReference().get(3));assertEquals(rig,ModelRigDocument.decode(rig.encode()));
        assertThrows(FileAlreadyExistsException.class,()->ModelRigImporter.run(new String[]{recipe.toString(),output.toString()},System.out));
        alias.addProperty("model","author:other");Files.writeString(recipe,root.toString());Path refused=directory.resolve("refused");assertThrows(IllegalArgumentException.class,()->ModelRigImporter.run(new String[]{recipe.toString(),refused.toString()},System.out));assertFalse(Files.exists(refused));
        alias.addProperty("model","author:geometry");alias.addProperty("sha256","0".repeat(64));Files.writeString(recipe,root.toString());assertThrows(java.io.IOException.class,()->ModelRigImporter.run(new String[]{recipe.toString(),refused.toString()},System.out));assertFalse(Files.exists(refused));
    }
}
