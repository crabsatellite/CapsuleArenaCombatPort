package dev.capsulearena.content;

import java.io.IOException;
import java.nio.file.Files;
import net.neoforged.fml.ModList;

/** Finds the content identity and resources in the NeoForge mod that declares them. */
public final class ContentModFiles {
    private ContentModFiles() {}

    public static void bindLoadedContent() {
        for (var modFile : ModList.get().getModFiles()) {
            var file = modFile.getFile();
            var declaration = file.findResource(ContentIdentity.FILE);
            if (!Files.isRegularFile(declaration)) continue;
            try (var input = Files.newInputStream(declaration)) {
                var identity = ContentIdentity.readModDeclaration(input, declaration.toString());
                if (identity == null) continue;
                if (modFile.getMods().stream().noneMatch(mod -> identity.contentMod().equals(mod.getModId())))
                    throw new IllegalStateException("content identity must name its owning mod: " + declaration);
                ContentIdentity.bindModInput(identity, path -> file.findResource(path));
            } catch (IOException error) {
                throw new IllegalStateException("cannot read installed content identity " + declaration, error);
            }
        }
    }
}
