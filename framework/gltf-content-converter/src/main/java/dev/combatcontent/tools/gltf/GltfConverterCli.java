package dev.combatcontent.tools.gltf;

import com.google.gson.*;
import dev.combatcontent.protocol.FolderPack;
import java.nio.file.*;
import java.util.*;

public final class GltfConverterCli {
    private GltfConverterCli(){}
    public static void main(String[] args)throws Exception{
        if(args.length<3||args.length>4)throw new IllegalArgumentException("Usage: source.gltf|glb import-plan.json NEW-output-directory [binding-pack-directory]");
        Path selected=Path.of(args[0]),planFile=Path.of(args[1]);byte[] bytes=Files.readAllBytes(planFile);var plan=ImportPlan.decode(bytes);var result=new GltfImporter().convert(selected,plan,args.length==4?Path.of(args[3]):null);if(!Arrays.equals(bytes,Files.readAllBytes(planFile)))throw new IllegalStateException("plan changed during conversion");result.report().addProperty("planSha256",FolderPack.sha256(bytes));result.writeFresh(Path.of(args[2]));
        var receipt=new JsonObject();receipt.addProperty("converted",true);receipt.addProperty("output",Path.of(args[2]).toAbsolutePath().normalize().toString());receipt.addProperty("digest",result.input().digest());receipt.addProperty("members",result.input().manifest().entries().size());System.out.println(new Gson().toJson(receipt));
    }
}
