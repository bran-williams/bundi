package com.branwilliams.cubes.gui;

import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.gui.api.ContainerManager;
import com.branwilliams.bundi.gui.api.components.Button;
import com.branwilliams.bundi.gui.api.components.Label;
import com.branwilliams.bundi.gui.screen.XmlGuiScreen;
import com.branwilliams.cubes.CubesScene;

import java.util.HashMap;
import java.util.Map;

/**
 * Shown while the game is paused: Resume (or Escape), Save World, and Save and Quit to Title. The world keeps
 * streaming and saving behind it; only the player is frozen.
 */
public class PauseScreen extends XmlGuiScreen<CubesScene> {

    private final CubesScene scene;

    public PauseScreen(CubesScene scene) {
        super(scene::getGuiScreenManager, "cubes/ui/pause.xml");
        this.scene = scene;
    }

    @Override
    protected Map<String, Object> environment() {
        Map<String, Object> env = new HashMap<>();
        env.put("worldName", scene.getWorldSave() == null ? "" : scene.getWorldSave().getHeader().getName());
        return env;
    }

    @Override
    protected void onLoadUI(Window window, ContainerManager containerManager) {
        containerManager.<Button>require("resume_button").onPressed((button, click) -> {
            scene.resume();
            return true;
        });
        containerManager.<Button>require("save_button").onPressed((button, click) -> {
            scene.saveWorld();
            containerManager.<Label>require("save_label").setText("Saved");
            return true;
        });
        containerManager.<Button>require("quit_button").onPressed((button, click) -> {
            scene.quitToTitle();
            return true;
        });
    }

    @Override
    protected void onEscape() {
        scene.resume();
    }
}
