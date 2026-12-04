package com.branwilliams.cubes.gui;

import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.gui.api.ContainerManager;
import com.branwilliams.bundi.gui.api.components.Button;
import com.branwilliams.bundi.gui.api.components.TextField;
import com.branwilliams.bundi.gui.screen.XmlGuiScreen;
import com.branwilliams.cubes.CubesMenuScene;
import com.branwilliams.cubes.CubesScene;
import com.branwilliams.cubes.save.WorldSave;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Creates a world from a name and an optional seed, then plays it.
 */
public class CreateWorldScreen extends XmlGuiScreen<CubesMenuScene> {

    private static final Logger log = LoggerFactory.getLogger(CreateWorldScreen.class);

    public static final String DEFAULT_NAME = "New World";

    private final CubesMenuScene scene;

    private String name = "";

    private String seed = "";

    private String status = "";

    public CreateWorldScreen(CubesMenuScene scene, WorldListScreen previous) {
        super(scene::getGuiScreenManager, previous, "cubes/ui/create-world.xml");
        this.scene = scene;
    }

    @Override
    protected Map<String, Object> environment() {
        Map<String, Object> env = new HashMap<>();
        env.put("name", name);
        env.put("seed", seed);
        env.put("status", status);
        return env;
    }

    @Override
    protected void onLoadUI(Window window, ContainerManager containerManager) {
        TextField nameField = containerManager.require("name_field");
        nameField.onTextChange(field -> name = field.getText());
        nameField.setOnSubmit(field -> create());
        TextField seedField = containerManager.require("seed_field");
        seedField.onTextChange(field -> seed = field.getText());
        seedField.setOnSubmit(field -> create());

        containerManager.<Button>require("create_button").onPressed((button, click) -> {
            create();
            return true;
        });
        containerManager.<Button>require("cancel_button").onPressed((button, click) -> {
            screenManager.get().setGuiScreen(previous);
            return true;
        });
    }

    private void create() {
        String worldName = name.isBlank() ? DEFAULT_NAME : name.trim();
        try {
            Path folder = WorldSave.create(scene.getSavesDirectory(),
                    CubesScene.newWorldHeader(worldName, WorldSave.seedFromText(seed)));
            scene.playWorld(folder.getFileName().toString());
        } catch (IOException e) {
            log.error("Unable to create the world '{}'", worldName, e);
            status = "Unable to create the world: " + e.getMessage();
            reload();
        }
    }
}
