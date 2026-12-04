package com.branwilliams.cubes.gui;

import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.gui.api.ContainerManager;
import com.branwilliams.bundi.gui.api.components.Button;
import com.branwilliams.bundi.gui.screen.XmlGuiScreen;
import com.branwilliams.cubes.CubesMenuScene;

/**
 * The main menu: Play opens the world list; Quit closes the application.
 */
public class TitleScreen extends XmlGuiScreen<CubesMenuScene> {

    private final CubesMenuScene scene;

    public TitleScreen(CubesMenuScene scene) {
        super(scene::getGuiScreenManager, "cubes/ui/title.xml");
        this.scene = scene;
    }

    @Override
    protected void onLoadUI(Window window, ContainerManager containerManager) {
        containerManager.<Button>require("play_button").onPressed((button, click) -> {
            screenManager.get().setGuiScreen(new WorldListScreen(scene, this));
            return true;
        });
        containerManager.<Button>require("quit_button").onPressed((button, click) -> {
            scene.quit();
            return true;
        });
    }

    @Override
    public boolean shouldEscape() {
        // Nothing to go back to.
        return false;
    }
}
