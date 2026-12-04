package com.branwilliams.cubes.grass;

import static org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER;
import static org.lwjgl.opengl.GL15.GL_STATIC_DRAW;
import static org.lwjgl.opengl.GL15.glBindBuffer;
import static org.lwjgl.opengl.GL15.glBufferData;
import static org.lwjgl.opengl.GL15.glDeleteBuffers;
import static org.lwjgl.opengl.GL15.glGenBuffers;

/**
 * One section's grass on the GPU: a buffer of clump instances (see {@link GrassScatter}), with the layout and ranks
 * kept on the CPU to choose what to draw. {@link GrassRenderPass} points its vertex array at the buffer.
 */
public final class GrassPatch {

    /** The section's first point in world units. */
    private final float originX, originY, originZ;

    private GrassPatchData data;

    /** The edit version of the section the grass was built from. */
    private int version;

    private int buffer;

    public GrassPatch(float originX, float originY, float originZ) {
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;
    }

    /**
     * Replaces the grass with newly built clumps. The instance bytes are released once uploaded.
     * */
    public void upload(GrassPatchData data, int version) {
        this.version = version;
        if (data.isEmpty()) {
            releaseBuffer();
        } else {
            if (buffer == 0) {
                buffer = glGenBuffers();
            }
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            glBufferData(GL_ARRAY_BUFFER, data.instances(), GL_STATIC_DRAW);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
        }
        this.data = data.withoutInstances();
    }

    /**
     * @return The instance buffer, or 0 if there are no clumps.
     * */
    public int getBuffer() {
        return buffer;
    }

    /**
     * @return The layout and ranks, or null before the first upload.
     * */
    public GrassPatchData getData() {
        return data;
    }

    public boolean hasClumps() {
        return data != null && !data.isEmpty() && buffer != 0;
    }

    public int getVersion() {
        return version;
    }

    public float getOriginX() {
        return originX;
    }

    public float getOriginY() {
        return originY;
    }

    public float getOriginZ() {
        return originZ;
    }

    /**
     * @return The bytes on the GPU.
     * */
    public long getByteSize() {
        return buffer == 0 || data == null ? 0 : data.byteSize();
    }

    private void releaseBuffer() {
        if (buffer != 0) {
            glDeleteBuffers(buffer);
            buffer = 0;
        }
    }

    public void destroy() {
        releaseBuffer();
        data = null;
    }
}
