package dev.capsulearena.tools.convert;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Exports the original units and engine tables of a content root into protocol packs: one pack
 * per unit (its unit document) and table packs whose fragments merge back into every original
 * table. Everything is verified in memory before the first byte is written; the output folder must
 * be new, each pack's manifest is written last and the export report after all packs. */
public final class UnitPackExporter {
    static final String PROFILE="capsulearena:sd-unit/1";
    static final String TABLE_ROOT=("assets/"+ToolContentIdentity.namespace()+"/"+ToolContentIdentity.root());
    // Budgets use the indented encoding at the row's depth; the result is checked against the protocol limit.
    private static final long DOCUMENT_BYTES=12L*1024*1024, DOCUMENT_NODES=800_000, PACK_BYTES=48L*1024*1024, ENCODED_LIMIT=15L*1024*1024;
    private static final int ROW_DEPTH=4;
    private static final Gson INDENTED=new GsonBuilder().serializeNulls().setPrettyPrinting().create();
    private static final int PACK_ENTRIES=200;
    private static final Gson ORDERED=new GsonBuilder().serializeNulls().create();
    private UnitPackExporter(){}

    record Member(PackManifest.Entry entry,byte[] bytes){}
    record Pack(String folder,ContentId id,List<Member> members){}

    public static int run(String[] args,PrintStream out)throws IOException{
        if(args.length!=3)throw new IllegalArgumentException("--unit-packs <content-root> <NEW-output-directory> <license-declaration>");
        Path root=Path.of(args[0]).toRealPath(),output=Path.of(args[1]).toAbsolutePath().normalize();String license=args[2];
        if(Files.exists(output))throw new IOException("output exists; choose a new directory: "+output);
        if(!Files.isDirectory(output.getParent()))throw new IOException("output parent absent: "+output.getParent());
        var packs=new ArrayList<Pack>();var report=new JsonObject();
        packs.addAll(tablePacks(root,license,report));
        packs.addAll(unitPacks(root,license,report));
        Files.createDirectory(output);
        for(var pack:packs){
            Path folder=output.resolve(pack.folder());Files.createDirectories(folder);
            var entries=new ArrayList<PackManifest.Entry>();
            for(var member:pack.members()){
                Path file=folder.resolve(member.entry().path());Files.createDirectories(file.getParent());
                Files.write(file,member.bytes(),StandardOpenOption.CREATE_NEW);entries.add(member.entry());
            }
            Files.write(folder.resolve("pack.json"),new PackManifest(pack.id(),license,entries).encode(),StandardOpenOption.CREATE_NEW);
        }
        report.addProperty("packs",packs.size());
        Files.writeString(output.resolve("export-report.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report)+"\n",StandardOpenOption.CREATE_NEW);
        out.println("UNIT_PACKS packs="+packs.size()+" units="+report.get("units")+" tables="+report.get("tables")+" fragments="+report.get("fragments"));
        return 0;
    }

    /** The JSON tables the engine reads: the top level and runtime folder of the engine namespace. */
    static List<Path> tableFiles(Path root)throws IOException{
        var base=root.resolve(TABLE_ROOT);var files=new ArrayList<Path>();
        for(var folder:List.of(base,base.resolve("runtime")))try(var list=Files.list(folder)){
            list.filter(p->Files.isRegularFile(p)&&p.getFileName().toString().endsWith(".json")).forEach(files::add);
        }
        files.sort(Comparator.comparing(p->base.relativize(p).toString().replace('\\','/')));return files;
    }

    static List<Pack> tablePacks(Path root,String license,JsonObject report)throws IOException{
        var base=root.resolve(TABLE_ROOT);var fragments=new ArrayList<TableFragmentDocument>();var originals=new TreeMap<String,String>();
        var sources=new JsonObject();
        for(Path file:tableFiles(root)){
            String table=base.relativize(file).toString().replace('\\','/');byte[] bytes=Files.readAllBytes(file);
            sources.addProperty(table,FolderPack.sha256(bytes));
            JsonObject value=JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();
            originals.put(table,ORDERED.toJson(value));
            fragments.addAll(split(table,value));
        }
        // Exact round trip through the encoded documents before anything is written.
        var decoded=new ArrayList<TableFragmentDocument>();
        for(var fragment:fragments){
            byte[] encoded=fragment.encode();
            if(encoded.length>ENCODED_LIMIT)throw new IOException("encoded table fragment exceeds the document limit: "+fragment.id());
            decoded.add(TableFragmentDocument.decode(encoded));
        }
        var merged=TableFragmentDocument.merge(decoded);
        if(!merged.keySet().equals(originals.keySet()))throw new IOException("merged table set differs");
        for(var entry:originals.entrySet())
            if(!ORDERED.toJson(merged.get(entry.getKey())).equals(entry.getValue()))throw new IOException("table does not merge back exactly: "+entry.getKey());
        report.addProperty("tables",originals.size());report.addProperty("fragments",fragments.size());report.add("tableSources",sources);
        // Pack the fragments in table order within the byte/entry budgets.
        var packs=new ArrayList<Pack>();var members=new ArrayList<Member>();long size=0;
        for(var fragment:fragments){
            byte[] bytes=fragment.encode();
            if(!members.isEmpty()&&(members.size()>=PACK_ENTRIES||size+bytes.length>PACK_BYTES)){packs.add(tablePack(packs.size(),members));members=new ArrayList<>();size=0;}
            String path="tables/"+fragment.id().value().substring(fragment.id().value().indexOf('/')+1)+".ctable.json";
            members.add(new Member(new PackManifest.Entry(fragment.id(),"table_fragment",path,FolderPack.sha256(bytes)),bytes));size+=bytes.length;
        }
        if(!members.isEmpty())packs.add(tablePack(packs.size(),members));
        for(var pack:packs)new PackManifest(pack.id(),license,pack.members().stream().map(Member::entry).toList());
        return packs;
    }
    private static Pack tablePack(int index,List<Member> members){
        String name=String.format("tables-%02d",index+1);return new Pack(name,new ContentId((ToolContentIdentity.namespace()+":")+name),List.copyOf(members));
    }

    /** Every top-level collection becomes rows (position = original order), so other packs can append
     * theirs, spread over as many documents as the budgets need. A top-level {@code ...Count} field equal to
     * the size of exactly one split collection becomes a derived count of it. A table with no collection
     * is one skeleton row. */
    static List<TableFragmentDocument> split(String table,JsonObject value){
        String stem=(ToolContentIdentity.namespace()+":tables/")+table.substring(0,table.length()-".json".length()).toLowerCase(Locale.ROOT);
        var skeleton=value.deepCopy();var rows=new ArrayList<TableFragmentDocument.Row>();var sizes=new LinkedHashMap<String,Integer>();
        for(var member:value.entrySet()){
            var collection=member.getValue();
            if(!(collection.isJsonObject()||collection.isJsonArray()))continue;
            if(collection.isJsonObject()&&collection.getAsJsonObject().has("derivedCount"))throw new IllegalArgumentException("table already uses the derived-count marker: "+table);
            skeleton.add(member.getKey(),collection.isJsonObject()?new JsonObject():new JsonArray());long position=0;
            if(collection.isJsonObject())for(var row:collection.getAsJsonObject().entrySet())rows.add(new TableFragmentDocument.Row(table,List.of(member.getKey()),row.getKey(),position++,row.getValue()));
            else for(var element:collection.getAsJsonArray())rows.add(new TableFragmentDocument.Row(table,List.of(member.getKey()),null,position++,element));
            sizes.put(member.getKey(),collection.isJsonObject()?collection.getAsJsonObject().size():collection.getAsJsonArray().size());
        }
        if(rows.isEmpty())return List.of(new TableFragmentDocument(new ContentId(stem),List.of(new TableFragmentDocument.Row(table,List.of(),null,0,value))));
        for(var member:value.entrySet()){
            if(!member.getKey().endsWith("Count")||!member.getValue().isJsonPrimitive()||!member.getValue().getAsJsonPrimitive().isNumber())continue;
            int declared;try{declared=new java.math.BigDecimal(member.getValue().getAsString()).intValueExact();}catch(ArithmeticException error){continue;}
            var matching=sizes.entrySet().stream().filter(e->e.getValue()==declared&&e.getValue()>0).map(Map.Entry::getKey).toList();
            if(matching.size()!=1)continue;
            var marker=new JsonObject();var path=new JsonArray();path.add(matching.getFirst());marker.add("derivedCount",path);skeleton.add(member.getKey(),marker);
        }
        var result=new ArrayList<TableFragmentDocument>();var current=new ArrayList<TableFragmentDocument.Row>();
        current.add(new TableFragmentDocument.Row(table,List.of(),null,0,skeleton));long size=encodedBytes(skeleton,ROW_DEPTH),count=nodes(skeleton);
        if(size>DOCUMENT_BYTES)throw new IllegalArgumentException("table skeleton exceeds a document: "+table);
        for(var row:rows){
            long rowBytes=encodedBytes(row.value(),ROW_DEPTH)+(row.key()==null?0:row.key().length())+256,rowNodes=nodes(row.value())+8;
            if(rowBytes>DOCUMENT_BYTES||rowNodes>DOCUMENT_NODES)throw new IllegalArgumentException("table row exceeds a document: "+table+" "+row.key());
            if(!current.isEmpty()&&(size+rowBytes>DOCUMENT_BYTES||count+rowNodes>DOCUMENT_NODES)){
                result.add(new TableFragmentDocument(new ContentId(String.format("%s/%02d",stem,result.size()+1)),current));current=new ArrayList<>();size=0;count=0;
            }
            current.add(row);size+=rowBytes;count+=rowNodes;
        }
        if(!current.isEmpty())result.add(new TableFragmentDocument(new ContentId(String.format("%s/%02d",stem,result.size()+1)),current));
        return result;
    }

    static List<Pack> unitPacks(Path root,String license,JsonObject report)throws IOException{
        var folder=root.resolve(TABLE_ROOT).resolve("units");var files=new ArrayList<Path>();
        try(var list=Files.list(folder)){list.filter(p->p.getFileName().toString().matches("[0-9]{1,9}\\.json")).forEach(files::add);}
        files.sort(Comparator.comparingInt(p->Integer.parseInt(p.getFileName().toString().replace(".json",""))));
        var packs=new ArrayList<Pack>();var sources=new JsonObject();
        for(Path file:files){
            String unit=file.getFileName().toString().replace(".json","");byte[] source=Files.readAllBytes(file);
            sources.addProperty(unit,FolderPack.sha256(source));
            JsonObject definition=JsonParser.parseString(new String(source,StandardCharsets.UTF_8)).getAsJsonObject();
            var document=new UnitDocument(new ContentId((ToolContentIdentity.namespace()+":unit/")+unit),PROFILE,Integer.parseInt(unit),definition);
            byte[] bytes=document.encode();
            if(!ORDERED.toJson(UnitDocument.decode(bytes).definition()).equals(ORDERED.toJson(definition)))throw new IOException("unit does not round-trip exactly: "+unit);
            var id=new ContentId((ToolContentIdentity.namespace()+":unit-pack/")+unit);
            var entry=new PackManifest.Entry(document.id(),"unit","unit.cunit.json",FolderPack.sha256(bytes));
            new PackManifest(id,license,List.of(entry));
            packs.add(new Pack("unit-"+unit,id,List.of(new Member(entry,bytes))));
        }
        report.addProperty("units",packs.size());report.add("unitSources",sources);
        return packs;
    }

    /** Size of the indented encoding when the value sits {@code depth} levels deep in a document. */
    private static long encodedBytes(JsonElement value,int depth){
        String text=INDENTED.toJson(value);long lines=text.chars().filter(c->c=='\n').count()+1;
        return text.getBytes(StandardCharsets.UTF_8).length+lines*2L*depth;
    }
    private static long nodes(JsonElement value){
        long count=1;
        if(value.isJsonObject())for(var member:value.getAsJsonObject().entrySet())count+=nodes(member.getValue());
        else if(value.isJsonArray())for(var element:value.getAsJsonArray())count+=nodes(element);
        return count;
    }
}
