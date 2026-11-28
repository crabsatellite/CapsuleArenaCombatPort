package dev.capsulearena.format;

/**
 * A single vertex from a ZOA .mod mesh.
 * <p>
 * Each vertex occupies 32 bytes (8 floats) in the binary format:
 * position (x, y, z), normal (nx, ny, nz), texture coordinates (u, v).
 *
 * @param x  position X
 * @param y  position Y
 * @param z  position Z
 * @param nx normal X
 * @param ny normal Y
 * @param nz normal Z
 * @param u  texture coordinate U
 * @param v  texture coordinate V
 */
public record ZoaVertex(float x, float y, float z,
                         float nx, float ny, float nz,
                         float u, float v) {

    /** Byte size of one vertex in the binary stream. */
    public static final int STRIDE = 32;
}
