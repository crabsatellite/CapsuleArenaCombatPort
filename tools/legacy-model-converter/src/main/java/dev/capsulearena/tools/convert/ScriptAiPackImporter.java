package dev.capsulearena.tools.convert;

import dev.combatcontent.protocol.*;
import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;

/** Package already prepared script documents; no source-format recovery or execution. */
final class ScriptAiPackImporter {
    static int run(String[] args,PrintStream out)throws IOException{
        if(args.length!=4 && args.length!=5)
            throw new IllegalArgumentException("--script-ai-pack <program.json> <NEW-output> <pack-id> <license> [navigation.json]");
        Path output=Path.of(args[1]).toAbsolutePath().normalize();
        if(Files.exists(output,LinkOption.NOFOLLOW_LINKS))throw new FileAlreadyExistsException(output.toString());
        byte[] bytes=readDocument(args[0],HostDataDocument.MAX_DATA_BYTES);
        var document=HostDataDocument.decode(bytes);
        var program=ScriptAiProgram.decode(document);
        var entries=new ArrayList<>(List.of(new PackManifest.Entry(
                document.id(),"host_data","program.ai.json",FolderPack.sha256(bytes))));
        byte[] navigation=null;
        if(args.length==5){
            navigation=readDocument(args[4],NavigationMeshDocument.MAX_DOCUMENT_BYTES);
            var mesh=NavigationMeshDocument.decode(HostDataDocument.decode(navigation));
            program.requireNavigationCompatibility(mesh);
            entries.add(new PackManifest.Entry(mesh.id(),"host_data","navigation.json",FolderPack.sha256(navigation)));
        }
        var manifest=new PackManifest(new ContentId(args[2]),args[3],entries);
        Files.createDirectory(output);
        Files.write(output.resolve("program.ai.json"),bytes,StandardOpenOption.CREATE_NEW);
        if(navigation!=null)Files.write(output.resolve("navigation.json"),navigation,StandardOpenOption.CREATE_NEW);
        Files.write(output.resolve("pack.json"),manifest.encode(),StandardOpenOption.CREATE_NEW);
        FolderPack.load(output);
        out.println("SCRIPT AI PACK VERIFIED scripts="+program.scripts().size()+" requiredHostCalls="+program.requiredHostCalls().size()+" executionVerified=false");
        return 0;
    }

    private static byte[] readDocument(String path,int maxBytes) throws IOException {
        Path source=Path.of(path).toRealPath();
        if(!Files.isRegularFile(source)||Files.size(source)>maxBytes)
            throw new IOException("bounded host-data document required");
        try(var stream=Files.newInputStream(source)){
            byte[] bytes=stream.readNBytes(maxBytes+1);
            if(bytes.length>maxBytes)throw new IOException("host-data document grew past budget");
            return bytes;
        }
    }
}
