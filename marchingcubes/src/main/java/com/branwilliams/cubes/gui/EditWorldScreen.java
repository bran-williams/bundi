package com.branwilliams.cubes.gui;

import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.gui.api.ContainerManager;
import com.branwilliams.bundi.gui.api.components.Button;
import com.branwilliams.bundi.gui.api.components.TextField;
import com.branwilliams.bundi.gui.screen.XmlGuiScreen;
import com.branwilliams.cubes.CubesMenuScene;
import com.branwilliams.cubes.save.WorldLockedException;
import com.branwilliams.cubes.save.WorldSave;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Edits a world's settings: for now its name, with its details shown. Saving goes back to the world list.
 */
public class EditWorldScreen extends XmlGuiScreen<CubesMenuScene> {

    private static final Logger log = LoggerFactory.getLogger(EditWorldScreen.class);

    private final WorldListScreen worldList;

    private final WorldSave.Summary world;

    private String name;

    private String status = "";

    public EditWorldScreen(CubesMenuScene scene, WorldListScreen worldList, WorldSave.Summary world) {
        super(scene::getGuiScreenManager, worldList, "cubes/ui/edit-world.xml");
        this.worldList = worldList;
        this.world = world;
        this.name = world.name();
    }

    @Override
    protected Map<String, Object> environment() {
        Map<String, Object> env = new HashMap<>();
        env.put("name", name);
        env.put("details", List.of(
                "Seed: " + world.seed(),
                "Created: " + WorldListScreen.formatTime(world.createdAt()),
                "Last played: " + WorldListScreen.formatTime(world.lastPlayed()),
                "Folder: " + world.folderName()));
        env.put("status", status);
        return env;
    }

    @Override
    protected void onLoadUI(Window window, ContainerManager containerManager) {
        TextField nameField = containerManager.require("name_field");
        nameField.onTextChange(field -> name = field.getText());
        nameField.setOnSubmit(field -> save());

        containerManager.<Button>require("save_button").onPressed((button, click) -> {
            save();
            return true;
        });
        containerManager.<Button>require("cancel_button").onPressed((button, click) -> {
            screenManager.get().setGuiScreen(previous);
            return true;
        });
    }

    private void save() {
        if (name.isBlank()) {
            showStatus("A world needs a name.");
            return;
        }
        if (name.trim().equals(world.name())) {
            screenManager.get().setGuiScreen(worldList);
            return;
        }
        try {
            WorldSave.rename(world.folder(), name);
            worldList.setStatus("Renamed '" + world.name() + "' to '" + name.trim() + "'.");
            screenManager.get().setGuiScreen(worldList);
        } catch (WorldLockedException e) {
            showStatus("This world is open in another window, so it can't be changed.");
        } catch (IOException e) {
            log.error("Unable to rename {}", world.folder(), e);
            showStatus("Unable to save the changes.");
        }
    }

    private void showStatus(String text) {
        status = text;
        reload();
    }
}
