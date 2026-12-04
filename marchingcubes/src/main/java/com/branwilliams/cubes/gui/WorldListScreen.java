package com.branwilliams.cubes.gui;

import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.gui.api.ContainerManager;
import com.branwilliams.bundi.gui.api.components.Button;
import com.branwilliams.bundi.gui.screen.GuiScreen;
import com.branwilliams.bundi.gui.screen.XmlGuiScreen;
import com.branwilliams.cubes.CubesMenuScene;
import com.branwilliams.cubes.save.WorldLockedException;
import com.branwilliams.cubes.save.WorldSave;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Every world in the saves directory, most recently played first. Clicking a world selects it; double-clicking plays
 * it. The selected world can be played, edited or deleted (after an "are you sure?" prompt), new worlds can be
 * created, and Cancel (or Escape) goes back to the main menu.
 */
public class WorldListScreen extends XmlGuiScreen<CubesMenuScene> {

    private static final Logger log = LoggerFactory.getLogger(WorldListScreen.class);

    /** Two clicks on the same world within this many milliseconds play it. */
    private static final long DOUBLE_CLICK_MILLIS = 400;

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("MMM d, yyyy 'at' h:mm a",
            Locale.ENGLISH);

    /**
     * A world as the list shows it.
     * */
    public record WorldEntry(String name, String details, String detailsColor) {}

    private final CubesMenuScene scene;

    private List<WorldSave.Summary> worlds = List.of();

    /** The selected world's folder, kept across reloads; null when nothing is selected. */
    private Path selected;

    private String status = "";

    private int lastClickedIndex = -1;

    private long lastClickTime;

    public WorldListScreen(CubesMenuScene scene, GuiScreen<CubesMenuScene> previous) {
        super(scene::getGuiScreenManager, previous, "cubes/ui/world-list.xml");
        this.scene = scene;
    }

    /**
     * Shows a message under the list, e.g. after a world was renamed. Takes effect when the screen next loads.
     * */
    public void setStatus(String status) {
        this.status = status == null ? "" : status;
    }

    @Override
    protected Map<String, Object> environment() {
        try {
            worlds = WorldSave.list(scene.getSavesDirectory());
        } catch (IOException e) {
            log.error("Unable to list the worlds in {}", scene.getSavesDirectory(), e);
            worlds = List.of();
            status = "Unable to read the saves folder.";
        }
        if (selected != null && worlds.stream().noneMatch(world -> world.folder().equals(selected))) {
            selected = null;
        }

        List<WorldEntry> entries = new ArrayList<>();
        for (WorldSave.Summary world : worlds) {
            entries.add(entry(world));
        }
        Map<String, Object> env = new HashMap<>();
        env.put("worlds", entries);
        env.put("empty", entries.isEmpty());
        env.put("status", status);
        return env;
    }

    static WorldEntry entry(WorldSave.Summary world) {
        if (world.damaged()) {
            return new WorldEntry(world.name(), "This world's data can't be read. It can only be deleted.",
                    "#ffb4a2");
        }
        return new WorldEntry(world.name(), "Last played " + formatTime(world.lastPlayed()) + "   |   Seed "
                + world.seed(), "#9fb3c8");
    }

    static String formatTime(long epochMillis) {
        return DATE_FORMAT.format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()));
    }

    @Override
    protected void onLoadUI(Window window, ContainerManager containerManager) {
        for (int i = 0; i < worlds.size(); i++) {
            int index = i;
            containerManager.<Button>require("world_" + i).onPressed((button, click) -> {
                worldClicked(index);
                return true;
            });
        }
        containerManager.<Button>require("play_button").onPressed((button, click) -> {
            play();
            return true;
        });
        containerManager.<Button>require("create_button").onPressed((button, click) -> {
            screenManager.get().setGuiScreen(new CreateWorldScreen(scene, this));
            return true;
        });
        containerManager.<Button>require("edit_button").onPressed((button, click) -> {
            WorldSave.Summary world = selectedWorld();
            if (world != null && !world.damaged()) {
                screenManager.get().setGuiScreen(new EditWorldScreen(scene, this, world));
            }
            return true;
        });
        containerManager.<Button>require("delete_button").onPressed((button, click) -> {
            confirmDelete();
            return true;
        });
        containerManager.<Button>require("cancel_button").onPressed((button, click) -> {
            screenManager.get().setGuiScreen(previous);
            return true;
        });
        updateSelection();
        // Shown once.
        status = "";
    }

    private void worldClicked(int index) {
        long now = System.currentTimeMillis();
        boolean doubleClick = index == lastClickedIndex && now - lastClickTime <= DOUBLE_CLICK_MILLIS;
        lastClickedIndex = index;
        lastClickTime = now;
        selected = worlds.get(index).folder();
        updateSelection();
        if (doubleClick) {
            play();
        }
    }

    /**
     * Outlines the selected world, and enables the buttons that need a selection.
     * */
    private void updateSelection() {
        ContainerManager containerManager = getContainerManager();
        for (int i = 0; i < worlds.size(); i++) {
            containerManager.<Button>require("world_" + i).setSelected(worlds.get(i).folder().equals(selected));
        }
        WorldSave.Summary world = selectedWorld();
        boolean playable = world != null && !world.damaged();
        containerManager.<Button>require("play_button").setActive(playable);
        containerManager.<Button>require("edit_button").setActive(playable);
        containerManager.<Button>require("delete_button").setActive(world != null);
    }

    private WorldSave.Summary selectedWorld() {
        for (WorldSave.Summary world : worlds) {
            if (world.folder().equals(selected)) {
                return world;
            }
        }
        return null;
    }

    private void play() {
        WorldSave.Summary world = selectedWorld();
        if (world != null && !world.damaged()) {
            scene.playWorld(world.folderName());
        }
    }

    private void confirmDelete() {
        WorldSave.Summary world = selectedWorld();
        if (world == null) {
            return;
        }
        screenManager.get().setGuiScreen(new ConfirmScreen<>(scene::getGuiScreenManager, this,
                "Delete this world?", "'" + world.name() + "' will be deleted from this computer.",
                "This can't be undone.", "Delete", ConfirmScreen.DANGER_COLOR, () -> {
            try {
                WorldSave.delete(world.folder());
                selected = null;
                status = "Deleted '" + world.name() + "'.";
            } catch (WorldLockedException e) {
                status = "'" + world.name() + "' is open in another window, so it can't be deleted.";
            } catch (IOException e) {
                log.error("Unable to delete {}", world.folder(), e);
                status = "Unable to delete '" + world.name() + "'.";
            }
            screenManager.get().setGuiScreen(this);
        }));
    }
}
