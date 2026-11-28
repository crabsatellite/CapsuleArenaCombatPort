package dev.capsulearena.format;

/**
 * A material definition from a ZOA .mod file.
 * <p>
 * Each material occupies 580 bytes in the binary format:
 * 68 bytes of color data (4 RGBA float4 sets + 1 power float) followed by
 * 512 bytes of UTF-16LE texture path.
 * <p>
 * Color block layout (68 bytes):
 * <pre>
 *   +0:  diffuse  RGBA (4 floats, 16 bytes)
 *   +16: ambient  RGBA (4 floats, 16 bytes)
 *   +32: specular RGBA (4 floats, 16 bytes)
 *   +48: emissive RGBA (4 floats, 16 bytes)
 *   +64: power    (1 float, 4 bytes)
 * </pre>
 *
 * @param index         material slot index (0-based)
 * @param diffuse       diffuse RGBA (4 floats)
 * @param ambient       ambient RGBA (4 floats)
 * @param specular      specular RGBA (4 floats)
 * @param emissive      emissive RGBA (4 floats)
 * @param specularPower specular power / shininess exponent
 * @param texturePath   original texture path from the material (backslash-separated)
 */
public record ZoaMaterial(int index,
                           float[] diffuse,
                           float[] ambient,
                           float[] specular,
                           float[] emissive,
                           float specularPower,
                           String texturePath) {

    /** Total byte size of one material entry in the binary stream. */
    public static final int ENTRY_SIZE = 580;

    /** Byte size of the color block (diffuse + ambient + specular + emissive + power). */
    public static final int COLOR_SIZE = 68;

    /** Byte size of the texture path block (UTF-16LE, zero-padded). */
    public static final int TEXTURE_SIZE = 512;

    // -- Convenience accessors for diffuse (most commonly used) --

    public float diffuseR() { return diffuse[0]; }
    public float diffuseG() { return diffuse[1]; }
    public float diffuseB() { return diffuse[2]; }
    public float diffuseA() { return diffuse[3]; }

    public float ambientR() { return ambient[0]; }
    public float ambientG() { return ambient[1]; }
    public float ambientB() { return ambient[2]; }
    public float ambientA() { return ambient[3]; }

    public float specularR() { return specular[0]; }
    public float specularG() { return specular[1]; }
    public float specularB() { return specular[2]; }
    public float specularA() { return specular[3]; }

    public float emissiveR() { return emissive[0]; }
    public float emissiveG() { return emissive[1]; }
    public float emissiveB() { return emissive[2]; }
    public float emissiveA() { return emissive[3]; }
}
