package dev.capsulearena.content;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** Optional player-supplied folder holding the original content in pack layout
 * (pack.mcmeta, assets/&lt;namespace&gt;/..., data/&lt;namespace&gt;/...). When configured it
 * replaces the private content mod; a path provided by both sources is refused. */
public final class OriginalContentRoot {
    public static final String PROPERTY = "capsulearena.content.originalRoot";
    private static volatile Path root;
    private static volatile boolean resolved;
    private OriginalContentRoot(){}

    /** The configured root, or {@code null} when the original content comes from the class path. */
    public static Path get(){
        if(!resolved){
            synchronized(OriginalContentRoot.class){
                if(!resolved){root=resolve(System.getProperty(PROPERTY,""));resolved=true;}
            }
        }
        return root;
    }

    /** The original content needs exactly one source, as the former required dependency on the
     * private content mod enforced; otherwise records a loading error and returns {@code false}. */
    public static boolean requireOneSource(boolean contentModLoaded){
        boolean folder=get()!=null,packs=ContentPacks.configured();
        int sources=(contentModLoaded?1:0)+(folder?1:0)+(packs?1:0);
        if(sources==1)return true;
        net.neoforged.fml.ModLoader.addLoadingIssue(net.neoforged.fml.ModLoadingIssue.error(sources>1
                ?"Original content supplied more than once: content mod="+contentModLoaded+", folder="+folder+", content packs="+packs
                :("Original content absent: install the "+ContentIdentity.contentMod()+" mod, set -D")+PROPERTY+" to a content folder, -D"+ContentPacks.PROPERTY+" to content packs or put the packs in the game folder's "+ContentPacks.DEFAULT_FOLDER));
        return false;
    }

    static Path resolve(String configured){
        if(configured.isBlank())return null;
        try{
            Path real=Path.of(configured).toRealPath();
            if(!Files.isDirectory(real)||!Files.isRegularFile(real.resolve("pack.mcmeta")))
                throw new IllegalStateException("original content root needs pack.mcmeta: "+real);
            return real;
        }catch(IOException error){throw new IllegalStateException("original content root unavailable: "+configured,error);}
    }

    /** A validated portable path below the root; escapes and linked files are refused, missing is {@code null}. */
    static InputStream open(Path root,String path)throws IOException{
        Path file=root.resolve(path).normalize();
        if(!file.startsWith(root))throw new IOException("original content path escaped its root: "+path);
        if(Files.isSymbolicLink(file))throw new IOException("linked original content refused: "+path);
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))return null;
        return Files.newInputStream(file);
    }
}
