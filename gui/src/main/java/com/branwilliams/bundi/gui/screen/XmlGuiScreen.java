package com.branwilliams.bundi.gui.screen;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.Scene;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.gui.api.ContainerManager;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

import static org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE;

/**
 * A screen whose UI is an XML resource, loaded with a template environment (see
 * {@link com.branwilliams.bundi.gui.api.loader.template.TemplateEvaluator}).
 * <br/><br/>
 * The UI is loaded when the screen opens and again whenever the window is resized, so percentage sizes follow the
 * window; {@link #onLoadUI} runs after each load to wire up the components. Anything the user changed on screen (typed
 * text, a selection) must be kept in the screen's own fields and restored there.
 * <br/><br/>
 * Escape goes back to the previous screen (null closes the screen), unless {@link #shouldEscape()} says otherwise.
 */
public abstract class XmlGuiScreen<SceneType extends Scene> extends ContainerScreen<SceneType> {

    protected final Supplier<GuiScreenManager<SceneType>> screenManager;

    protected final String resourcePath;

    protected final Supplier<Map<String, Object>> env;

    protected GuiScreen<SceneType> previous;

    private boolean initialized;

    private Window window;

    public XmlGuiScreen(Supplier<GuiScreenManager<SceneType>> screenManager, String resourcePath) {
        this(screenManager, null, resourcePath, HashMap::new);
    }

    public XmlGuiScreen(Supplier<GuiScreenManager<SceneType>> screenManager, GuiScreen<SceneType> previous,
                        String resourcePath) {
        this(screenManager, previous, resourcePath, HashMap::new);
    }

    /**
     * @param previous The screen Escape returns to, or null to close the screen.
     * @param env Builds the template environment each time the UI loads, so it reflects the current state.
     * */
    public XmlGuiScreen(Supplier<GuiScreenManager<SceneType>> screenManager, GuiScreen<SceneType> previous,
                        String resourcePath, Supplier<Map<String, Object>> env) {
        this.screenManager = screenManager;
        this.previous = previous;
        this.resourcePath = resourcePath;
        this.env = env;
    }

    @Override
    public void initialize(SceneType scene, Engine engine, Window window) {
        this.window = window;
        reloadUIResource(window);
        super.initialize(scene, engine, window);
        initialized = true;
    }

    @Override
    public void keyPress(Window window, int key, int scancode, int mods) {
        super.keyPress(window, key, scancode, mods);
        if (initialized && key == GLFW_KEY_ESCAPE && shouldEscape()) {
            onEscape();
        }
    }

    /**
     * Invoked when Escape is pressed: goes back to the previous screen.
     * */
    protected void onEscape() {
        screenManager.get().setGuiScreen(previous);
    }

    @Override
    public void resize(Window window, int width, int height) {
        super.resize(window, width, height);
        reloadUIResource(window);
    }

    /**
     * Invoked each time the UI is loaded: once when the screen opens and whenever the window is resized.
     * */
    protected abstract void onLoadUI(Window window, ContainerManager containerManager);

    /**
     * Loads the UI again, e.g. after the data in its environment changed.
     * */
    public void reload() {
        if (window != null) {
            reloadUIResource(window);
        }
    }

    /**
     * @return The template environment for the next load. Override to build it from the screen's own state; by
     * default it comes from the supplier given to the constructor.
     * */
    protected Map<String, Object> environment() {
        return env.get();
    }

    protected void reloadUIResource(Window window) {
        ContainerManager containerManager = createContainerManager(resourcePath, environment());
        if (containerManager == null) {
            throw new IllegalStateException("Unable to load the UI " + resourcePath);
        }
        setContainerManager(containerManager);
        onLoadUI(window, containerManager);
    }

    protected ContainerManager createContainerManager(String resourcePath, Map<String, Object> env) {
        return screenManager.get().loadFromResources(resourcePath, env);
    }

    /**
     * @return True if Escape leaves this screen.
     * */
    public boolean shouldEscape() {
        return true;
    }

    public GuiScreen<SceneType> getPrevious() {
        return previous;
    }
}
