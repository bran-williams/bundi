package com.branwilliams.bundi.gui.demo;

import com.branwilliams.bundi.engine.core.AbstractScene;
import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.window.KeyListener;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.core.pipeline.RenderContext;
import com.branwilliams.bundi.engine.core.pipeline.RenderPipeline;
import com.branwilliams.bundi.engine.shader.Projection;
import com.branwilliams.bundi.gui.api.ContainerManager;
import com.branwilliams.bundi.gui.api.components.Checkbox;
import com.branwilliams.bundi.gui.pipeline.GuiRenderPass;
import com.branwilliams.bundi.gui.screen.GuiScreenManager;
import com.google.common.collect.Lists;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE;

/**
 * @author Brandon
 * @since February 05, 2020
 */
public class GuiDemoScene extends AbstractScene {

    private static final Logger LOGGER = LoggerFactory.getLogger(GuiDemoScene.class);

    private static final String UI_FILE = "ui/demo-menu.xml";

    private static final List<String> myList = Lists.asList("one", "two", new String[] { "three" });

    private static final Map<String, Object> UI_ENVIRONMENT = new HashMap<>();

    {
        UI_ENVIRONMENT.put("taco", true);
        UI_ENVIRONMENT.put("frito", false);
        UI_ENVIRONMENT.put("taco_text", "this is a label for tacos");
        UI_ENVIRONMENT.put("taco_color", "#449900");
        UI_ENVIRONMENT.put("taco_checkbox", "Yuh");
        UI_ENVIRONMENT.put("monkey", "oo oo aah aah");
        UI_ENVIRONMENT.put("monkey_color", "#FFFFFF");
        UI_ENVIRONMENT.put("dog", "roof ruff");
        UI_ENVIRONMENT.put("dog_color", "#AAAAAA");
        UI_ENVIRONMENT.put("cat", "MEEEEEOOOWWWW");
        UI_ENVIRONMENT.put("cat_color", "#777777");

        UI_ENVIRONMENT.put("myList", myList);
    }

    private final GuiScreenManager<?> guiScreenManager;

    public GuiDemoScene() {
        super("gui_demo");
        this.guiScreenManager = new GuiScreenManager<>(this);
    }

    @Override
    public void init(Engine engine, Window window) throws Exception {
        this.guiScreenManager.init(engine, window);
        loadGuiScreen();

        Projection orthoProjection = new Projection(window);
        RenderContext renderContext = new RenderContext(orthoProjection);

        RenderPipeline<RenderContext> renderPipeline = new RenderPipeline<>(renderContext);
        renderPipeline.addLast(new GuiRenderPass<>(this, this::getGuiScreenManager));
        // Add render passes here.
        GuiDemoRenderer<RenderContext> renderer = new GuiDemoRenderer<>(this, renderPipeline);
        setRenderer(renderer);
    }

    @Override
    public void play(Engine engine) {
    }

    @Override
    public void pause(Engine engine) {

    }

    @Override
    public void update(Engine engine, double deltaTime) {
        super.update(engine, deltaTime);
        this.guiScreenManager.update();
    }

    @Override
    public void keyPress(Window window, int key, int scancode, int mods) {
        super.keyPress(window, key, scancode, mods);
        if (key == GLFW_KEY_ESCAPE) {
            this.guiScreenManager.setGuiScreen(null);
            loadGuiScreen();
        }
    }

    private void loadGuiScreen() {
        ContainerManager containerManager = guiScreenManager.loadFromAssetDirectory(UI_FILE, UI_ENVIRONMENT);
        for (int i = 0; i < myList.size(); i++) {
            Checkbox testCheckbox = containerManager.getByTag("checkboxtest" + i);
            testCheckbox.onPressed((checkbox, event) -> {
                checkbox.setEnabled(!checkbox.isEnabled());
                return true;
            });
        }
        this.guiScreenManager.loadAsGuiScreen(containerManager);
    }

    public GuiScreenManager getGuiScreenManager() {
        return guiScreenManager;
    }

}
