package com.branwilliams.cubes.gui;

import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.gui.api.ContainerManager;
import com.branwilliams.bundi.gui.api.components.Label;
import com.branwilliams.bundi.gui.screen.XmlGuiScreen;
import com.branwilliams.cubes.CubesScene;

import java.util.HashMap;
import java.util.Map;

/**
 * Covers the world while the terrain around the player loads, showing progress. The scene closes it when the player
 * can start; Escape doesn't.
 */
public class LoadingScreen extends XmlGuiScreen<CubesScene> {

    private final String title;

    private String progress = "";

    private Label progressLabel;

    public LoadingScreen(CubesScene scene, String title) {
        super(scene::getGuiScreenManager, "cubes/ui/loading.xml");
        this.title = title;
    }

    @Override
    protected Map<String, Object> environment() {
        Map<String, Object> env = new HashMap<>();
        env.put("title", title);
        return env;
    }

    @Override
    protected void onLoadUI(Window window, ContainerManager containerManager) {
        progressLabel = containerManager.require("progress_label");
        progressLabel.setText(progress);
    }

    /**
     * Shows the progress, e.g. "Generating terrain 12 / 25".
     * */
    public void setProgress(String progress) {
        this.progress = progress;
        if (progressLabel != null) {
            progressLabel.setText(progress);
        }
    }

    @Override
    public boolean shouldEscape() {
        return false;
    }
}
