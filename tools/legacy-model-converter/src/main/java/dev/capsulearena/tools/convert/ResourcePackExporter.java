package dev.capsulearena.tools.convert;

import com.google.gson.*;
import dev.combatcontent.protocol.FolderPack;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Copies the original content the protocol packs do not cover into a resource pack in the packs
 * root: the standard media (textures, sounds and their sounds.json, language files, item models,
 * shaders) and the engine's effect files, each byte for byte (checked). The folder must be new. */
public final class ResourcePackExporter {
    static final String FOLDER="resources";
    private static final String NAMESPACE=("assets/"+ToolContentIdentity.namespace()+"/");
    /** Covered by unit, table, clip and model packs. */
    private static final List<String> COVERED=List.of((ToolContentIdentity.root()+"/units/"),(ToolContentIdentity.root()+"/runtime/"),(ToolContentIdentity.root()+"/animations/"),(ToolContentIdentity.root()+"/models/"),(ToolContentIdentity.root()+"/obs-carriers/"));
    private ResourcePackExporter(){}

    static boolean covered(String relative){
        if(COVERED.stream().anyMatch(relative::startsWith))return true;
        return relative.startsWith((ToolContentIdentity.root()+"/"))&&relative.endsWith(".json")&&relative.indexOf('/',(ToolContentIdentity.root()+"/").length())<0;
    }

    public static int run(String[] args,PrintStream out)throws IOException{
        if(args.length!=3)throw new IllegalArgumentException("--resource-packs <content-root> <packs-root> <license-declaration>");
        Path root=Path.of(args[0]).toRealPath(),packs=Path.of(args[1]).toAbsolutePath().normalize();String license=args[2];
        Path folder=packs.resolve(FOLDER);if(Files.exists(folder))throw new IOException("resource pack folder exists: "+folder);
        var files=new ArrayList<Path>();
        for (String directory : List.of("assets", "data")) {
            Path source = root.resolve(directory);
            if (!Files.isDirectory(source)) continue;
            try (var walk = Files.walk(source)) {
                walk.filter(Files::isRegularFile).forEach(files::add);
            }
        }
        files.sort(Comparator.comparing(Path::toString));
        var copied=new JsonObject();var additional=new JsonObject();var counts=new TreeMap<String,Integer>();
        for(Path file:files){
            String path=root.relativize(file).toString().replace('\\','/');
            boolean engineNamespace=path.startsWith(NAMESPACE);
            String relative=engineNamespace?path.substring(NAMESPACE.length()):path;
            if(engineNamespace&&covered(relative))continue;
            if(!file.toRealPath().startsWith(root))throw new IOException("Resource escapes the selected content root: "+path);
            byte[] bytes=Files.readAllBytes(file);Path target=folder.resolve(path);
            Files.createDirectories(target.getParent());Files.write(target,bytes,StandardOpenOption.CREATE_NEW);
            if(!Arrays.equals(bytes,Files.readAllBytes(target)))throw new IOException("copied resource differs: "+path);
            (engineNamespace?copied:additional).addProperty(relative,FolderPack.sha256(bytes));
            int categoryEnd = relative.indexOf('/');
            if (relative.startsWith(ToolContentIdentity.root() + "/")) {
                int subfolderEnd = relative.indexOf('/', categoryEnd + 1);
                if (subfolderEnd >= 0) categoryEnd = subfolderEnd;
            }
            String top = categoryEnd < 0 ? relative : relative.substring(0, categoryEnd);
            counts.merge(top,1,Integer::sum);
        }
        var meta=new JsonObject();var pack=new JsonObject();pack.addProperty("description","Original content resources ("+license+")");
        pack.addProperty("pack_format",34);var supported=new JsonArray();supported.add(34);supported.add(48);pack.add("supported_formats",supported);meta.add("pack",pack);
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("pack.mcmeta"),new GsonBuilder().create().toJson(meta)+"\n",StandardOpenOption.CREATE_NEW);
        int fileCount=copied.size()+additional.size();
        var report=new JsonObject();report.addProperty("files",fileCount);report.add("counts",new Gson().toJsonTree(counts));report.add("sha256",copied);
        if(!additional.isEmpty())report.add("additionalSha256",additional);
        Files.writeString(packs.resolve("resources-export-report.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report)+"\n",StandardOpenOption.CREATE_NEW);
        out.println("RESOURCE_PACK files="+fileCount+" "+counts);
        return 0;
    }
}
