package dev.capsulearena.tools.convert;

import com.google.gson.GsonBuilder;
import dev.combatcontent.protocol.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** No game/renderer dependency; explicit source, output, basis, units and winding. */
public final class ModelConverterCli {
    private ModelConverterCli(){}
    public static void main(String[] args)throws Exception{int code=run(args,System.out);if(code!=0)System.exit(code);}
    public static int run(String[] args,PrintStream out)throws IOException{
        if(args.length>0&&args[0].equals("--script-ai-pack"))return ScriptAiPackImporter.run(Arrays.copyOfRange(args,1,args.length),out);
        if(args.length>0&&args[0].equals("--map-start-pack"))return MapStartPackImporter.run(Arrays.copyOfRange(args,1,args.length),out);
        if(args.length>0&&args[0].equals("--verify-play-packs"))return CheckInstalledPacks.run(Arrays.copyOfRange(args,1,args.length),out);
        if(args.length>0&&args[0].equals("--play-packs"))return PlayPackExporter.run(Arrays.copyOfRange(args,1,args.length),out);
        if(args.length>0&&args[0].equals("--model-programs"))return ModelRigImporter.runPrograms(Arrays.copyOfRange(args,1,args.length),out);
        if(args.length>0&&args[0].equals("--model-inputs"))return ModelRigImporter.runModels(Arrays.copyOfRange(args,1,args.length),out);
        if(args.length>0&&args[0].equals("--model-rigs"))return ModelRigImporter.run(Arrays.copyOfRange(args,1,args.length),out);
        if(args.length>0&&args[0].equals("--animation-rigs"))return AniCurveImporter.runRigs(Arrays.copyOfRange(args,1,args.length),out);
        if(args.length>0&&args[0].equals("--animation-curves"))return AniCurveImporter.run(Arrays.copyOfRange(args,1,args.length),out);
        if(args.length>0&&args[0].equals("--audio-pack"))return AudioPackImporter.run(Arrays.copyOfRange(args,1,args.length),out);
        if(args.length>0&&args[0].equals("--texture-import"))return TextureImporter.run(Arrays.copyOfRange(args,1,args.length),out);
        if(args.length>0&&args[0].equals("--unit-packs"))return UnitPackExporter.run(Arrays.copyOfRange(args,1,args.length),out);
        if(args.length>0&&args[0].equals("--clip-packs"))return ClipPackExporter.run(Arrays.copyOfRange(args,1,args.length),out);
        if(args.length>0&&args[0].equals("--model-packs"))return ModelPackExporter.run(Arrays.copyOfRange(args,1,args.length),out);
        if(args.length>0&&args[0].equals("--build-unit"))return UnitPackBuilder.run(Arrays.copyOfRange(args,1,args.length),out);
        if(args.length>0&&args[0].equals("--resource-packs"))return ResourcePackExporter.run(Arrays.copyOfRange(args,1,args.length),out);
        boolean poses=args.length==9&&args[0].equals("--geometry-poses");
        if(!poses&&(args.length!=8||!args[0].equals("--geometry-preview")))throw new IllegalArgumentException(
                "--geometry-preview <source.mod> <NEW-output-directory> <namespace:id> <units-to-blocks> <identity-z|reflect-z> <retain-winding|reverse-winding> <license-declaration>; or --geometry-poses with an additional explicit <pose-id>");
        boolean reflect=switch(args[5]){case "identity-z"->false;case "reflect-z"->true;default->throw new IllegalArgumentException("explicit Z basis required");};
        boolean reverse=switch(args[6]){case "retain-winding"->false;case "reverse-winding"->true;default->throw new IllegalArgumentException("explicit triangle winding required");};
        var recipe=new ModelGeometryConverter.Recipe(new ContentId(args[3]),Float.parseFloat(args[4]),reflect,reverse);
        ContentId poseId=poses?new ContentId(args[8]):null;
        if(poses&&poseId.equals(recipe.id()))throw new IllegalArgumentException("pose/model pack IDs must differ");
        // Validate declaration/ID before creating anything, including on refused conversion.
        new PackManifest(recipe.id(),args[7],List.of(new PackManifest.Entry(recipe.id(),"model","model.cmodel.json","0".repeat(64))));
        Path source=Path.of(args[1]).toRealPath(),output=Path.of(args[2]).toAbsolutePath().normalize();
        if(!Files.isRegularFile(source)||Files.size(source)>ModelGeometryConverter.MAX_SOURCE_BYTES)throw new IOException("bounded regular source file required");
        if(Files.exists(output,LinkOption.NOFOLLOW_LINKS))throw new FileAlreadyExistsException(output.toString());
        byte[] bytes;
        try(var input=Files.newInputStream(source)){
            bytes=input.readNBytes(ModelGeometryConverter.MAX_SOURCE_BYTES+1);
            if(bytes.length>ModelGeometryConverter.MAX_SOURCE_BYTES)throw new IOException("source grew past budget");
        }
        var converted=poses?ModelGeometryConverter.convertWithPose(bytes,source.getFileName().toString(),recipe,poseId)
                :ModelGeometryConverter.convert(bytes,source.getFileName().toString(),recipe);
        Files.createDirectory(output); // Parent must already exist; never overwrite an existing pack/save.
        Files.writeString(output.resolve("conversion-report.json"),new GsonBuilder().serializeNulls().setPrettyPrinting().create().toJson(converted.report())+"\n",StandardOpenOption.CREATE_NEW);
        if(converted.model()==null){out.println("REFUSED: geometry unavailable; see conversion-report.json. No pack manifest written.");return 2;}
        byte[] model=ModelCodec.encode(converted.model());
        Files.write(output.resolve("model.cmodel.json"),model,StandardOpenOption.CREATE_NEW);
        var entries=new ArrayList<PackManifest.Entry>();entries.add(new PackManifest.Entry(recipe.id(),"model","model.cmodel.json",FolderPack.sha256(model)));
        if(poses){
            byte[] pose=converted.storedPose().encode();Files.write(output.resolve("stored.cpose.json"),pose,StandardOpenOption.CREATE_NEW);
            entries.add(new PackManifest.Entry(poseId,"pose","stored.cpose.json",FolderPack.sha256(pose)));
        }
        var manifest=new PackManifest(recipe.id(),args[7],entries);
        // Manifest is the final commit marker; incomplete output is never a loadable pack.
        Files.write(output.resolve("pack.json"),manifest.encode(),StandardOpenOption.CREATE_NEW);
        FolderPack.load(output);
        out.println("GEOMETRY PREVIEW ONLY: "+converted.report().triangleCount()+" triangles; explicitStoredPose="+poses+"; textures/materials/animation/events NOT migrated. fullMigrationReady=false");
        return 0;
    }
}
