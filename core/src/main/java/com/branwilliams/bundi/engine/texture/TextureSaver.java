package com.branwilliams.bundi.engine.texture;

import org.lwjgl.stb.STBImageWrite;

import java.io.File;


public class TextureSaver {

    private TextureSaver() {}

    /**
     * Writes the pixel data from {@code textureData} to {@code file} as a PNG.
     * The buffer position is rewound after writing so the data remains usable.
     *
     * @return true if the file was written successfully
     */
    public static boolean savePng(File file, TextureData textureData) {
        boolean ok = STBImageWrite.stbi_write_png(
                file.getAbsolutePath(),
                textureData.getWidth(),
                textureData.getHeight(),
                textureData.getChannels(),
                textureData.getData(),
                0);
        textureData.getData().rewind();
        return ok;
    }
}
