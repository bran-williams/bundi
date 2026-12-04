package com.branwilliams.bundi.voxel.world.chunk;

import com.branwilliams.bundi.engine.util.Mathf;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3i;

import java.util.Iterator;

/**
 * @author Brandon
 * @since November 30, 2019
 */
public class IntGrid implements Iterable<Integer> {

    private int[] kernel;

    private final int width;

    private final int height;

    private final int depth;

    private boolean dirty;

    public IntGrid(int width, int height, int depth) {
        this(new int[width * height * depth], width, height, depth);
    }

    public IntGrid(int[] kernel, int width, int height, int depth) {
        if (width * height * depth != kernel.length)
            throw new IllegalArgumentException("Kernel must have the dimensions of width * height * depth");
        this.kernel = kernel;
        this.width = width;
        this.height = height;
        this.depth = depth;
        this.dirty = true;
    }

    public void setValue(int value, int x, int y, int z) {
        kernel[toFlatIndex(x, y, z)] = value;
        this.dirty = true;
    }

    public int getValue(int x, int y, int z) {
        return kernel[toFlatIndex(x, y, z)];
    }

    public int toFlatIndex(int x, int y, int z) {
        x = Mathf.clamp(x, 0, width - 1);
        y = Mathf.clamp(y, 0, height - 1);
        z = Mathf.clamp(z, 0, depth - 1);

        return x + width * (y + height * z);
    }

    /**
     * TODO work out this math!
     * */
    public Vector3i fromFlatIndex(int flatIndex) {
        int x = flatIndex % width;
        int y = flatIndex / (width * height);
        int z = (flatIndex % (width * width)) / height;

        return new Vector3i(x, y, z);
    }

    public boolean withinBounds(int x, int y, int z) {
        return x >= 0 && x < width
                && y >= 0 && y < height
                && z >= 0 && z < depth;
    }

    public int[] getKernel() {
        return kernel;
    }

    public void setKernel(int[] kernel) {
        this.kernel = kernel;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public int getDepth() {
        return depth;
    }

    public boolean isDirty() {
        return dirty;
    }

    public void setDirty(boolean dirty) {
        this.dirty = dirty;
    }



    @NotNull
    @Override
    public Iterator<Integer> iterator() {
        class IntGridIterator implements Iterator<Integer> {

            private int i;

            private IntGridIterator() {
                while (hasNext()) {
                    i++;
                }
            }

            @Override
            public boolean hasNext() {
                return i < IntGrid.this.getKernel().length;
            }

            @Override
            public Integer next() {
                if (hasNext()) {
                    int val = IntGrid.this.getKernel()[i];

                    do {
                        i++;
                    } while (hasNext());

                    return val;
                }
                return null;
            }
        }
        return new IntGridIterator();
    }
}
