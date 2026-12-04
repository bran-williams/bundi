package com.branwilliams.bundi.voxel.gui;

import com.branwilliams.bundi.engine.core.Scene;
import com.branwilliams.bundi.gui.screen.GuiScreen;
import com.branwilliams.bundi.gui.screen.GuiScreenManager;
import com.branwilliams.bundi.gui.screen.XmlGuiScreen;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The voxel module's screens: an {@link XmlGuiScreen} loaded from the voxel resources.
 */
public abstract class VoxelGuiScreen <SceneType extends Scene> extends XmlGuiScreen<SceneType> {

    public VoxelGuiScreen(Supplier<GuiScreenManager<SceneType>> screenManager, String resourcePath) {
        this(screenManager, null, resourcePath, HashMap::new);
    }

    public VoxelGuiScreen(Supplier<GuiScreenManager<SceneType>> screenManager, GuiScreen<SceneType> previous, String resourcePath) {
        this(screenManager, previous, resourcePath, HashMap::new);
    }

    public VoxelGuiScreen(Supplier<GuiScreenManager<SceneType>> screenManager, GuiScreen<SceneType> previous, String resourcePath,
                          Supplier<Map<String, Object>> env) {
        super(screenManager, previous, resourcePath, env);
    }
}
