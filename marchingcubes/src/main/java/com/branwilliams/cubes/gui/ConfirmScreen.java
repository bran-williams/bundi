package com.branwilliams.cubes.gui;

import com.branwilliams.bundi.engine.core.Scene;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.gui.api.ContainerManager;
import com.branwilliams.bundi.gui.api.components.Button;
import com.branwilliams.bundi.gui.screen.GuiScreen;
import com.branwilliams.bundi.gui.screen.GuiScreenManager;
import com.branwilliams.bundi.gui.screen.XmlGuiScreen;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * An "are you sure?" prompt. Confirming runs the action; cancelling (or Escape) goes back to the previous screen
 * without it.
 */
public class ConfirmScreen<S extends Scene> extends XmlGuiScreen<S> {

    /** The color of a confirm button for something that can't be undone. */
    public static final String DANGER_COLOR = "#a8432f";

    private final Runnable onConfirm;

    /**
     * @param title A short question, e.g. "Delete this world?".
     * @param message What will happen, e.g. the world's name.
     * @param detail A warning, e.g. "This can't be undone.", or "".
     * @param confirmText The confirm button's text, e.g. "Delete".
     * @param onConfirm Runs when confirmed. It decides which screen comes next.
     * */
    public ConfirmScreen(Supplier<GuiScreenManager<S>> screenManager, GuiScreen<S> previous, String title,
                         String message, String detail, String confirmText, String confirmColor, Runnable onConfirm) {
        super(screenManager, previous, "cubes/ui/confirm.xml",
                () -> environment(title, message, detail, confirmText, confirmColor));
        this.onConfirm = onConfirm;
    }

    private static Map<String, Object> environment(String title, String message, String detail, String confirmText,
                                                   String confirmColor) {
        Map<String, Object> env = new HashMap<>();
        env.put("title", title);
        env.put("message", message);
        env.put("detail", detail);
        env.put("confirmText", confirmText);
        env.put("confirmColor", confirmColor);
        return env;
    }

    @Override
    protected void onLoadUI(Window window, ContainerManager containerManager) {
        containerManager.<Button>require("confirm_button").onPressed((button, click) -> {
            onConfirm.run();
            return true;
        });
        containerManager.<Button>require("cancel_button").onPressed((button, click) -> {
            screenManager.get().setGuiScreen(previous);
            return true;
        });
    }
}
