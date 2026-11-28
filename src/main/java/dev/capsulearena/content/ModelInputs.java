package dev.capsulearena.content;

import java.io.IOException;

/** Engine models from content packs. When the configured packs provide models, every model reader
 * takes its geometry, OBS presentation and source digest from here instead of decoding model bytes;
 * otherwise {@link #fromPacks} returns {@code null} and the reader keeps its own byte path. */
public final class ModelInputs {
    private ModelInputs() { }

    /** The pack model for {@code path} below the engine root ({@code models/<id>.mod} or
     * {@code obs-carriers/<id>.mod}) under the caller's own model filename, or {@code null} when no pack
     * folder provides models. A model the packs do not contain is refused: nothing falls back to the
     * original files. */
    public static ContentPacks.MaterializedModel fromPacks(String path, String filename) throws IOException {
        var packs = ContentPacks.get();
        if (packs == null || !packs.providesModels()) return null;
        var model = ContentPacks.model(packs, (ContentIdentity.root()+"/") + path, filename);
        if (model == null) throw new IOException("model not provided by the content packs: " + path);
        return model;
    }
}
