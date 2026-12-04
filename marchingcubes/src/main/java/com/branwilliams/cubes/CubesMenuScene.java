package com.branwilliams.cubes;

import com.branwilliams.bundi.engine.core.AbstractRenderer;
import com.branwilliams.bundi.engine.core.AbstractScene;
import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.pipeline.RenderContext;
import com.branwilliams.bundi.engine.core.pipeline.RenderPipeline;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.shader.Projection;
import com.branwilliams.bundi.gui.impl.ColorPack;
import com.branwilliams.bundi.gui.pipeline.GuiRenderPass;
import com.branwilliams.bundi.gui.screen.GuiScreenManager;
import com.branwilliams.cubes.gui.TitleScreen;

import java.nio.file.Path;

import static org.lwjgl.opengl.GL11.*;

/**
 * The launch scene: the title screen and the world list. Choosing a world replaces this scene with a
 * {@link CubesScene} playing it.
 */
public class CubesMenuScene extends AbstractScene {

    private GuiScreenManager<CubesMenuScene> guiScreenManager;

    private Engine engine;

    private Path savesDirectory;

    /** A scene change or quit requested by a screen, carried out in the next update rather than mid-event. */
    private Runnable pendingAction;

    public CubesMenuScene() {
        super("cubes_menu");
    }

    @Override
    public void init(Engine engine, Window window) throws Exception {
        super.init(engine, window);
        this.engine = engine;
        this.savesDirectory = engine.getContext().getAssetDirectory().resolve(CubesScene.SAVES_DIRECTORY);

        guiScreenManager = createGuiScreenManager(this, engine, window);

        RenderPipeline<RenderContext> pipeline = new RenderPipeline<>(new RenderContext(new Projection(window)));
        pipeline.addLast(new GuiRenderPass<>(this, this::getGuiScreenManager));
        setRenderer(new MenuRenderer(this, pipeline));
    }

    /**
     * @return A screen manager styled for the cubes UI.
     * */
    static <S extends AbstractScene> GuiScreenManager<S> createGuiScreenManager(S scene, Engine engine,
                                                                               Window window) {
        GuiScreenManager<S> manager = new GuiScreenManager<>(scene);
        manager.init(engine, window);
        ColorPack.LIGHT_BLUE.apply(manager.getToolbox());
        return manager;
    }

    @Override
    public void play(Engine engine) {
        engine.getWindow().showCursor();
        guiScreenManager.setGuiScreen(new TitleScreen(this));
    }

    @Override
    public void pause(Engine engine) {
    }

    @Override
    public void update(Engine engine, double deltaTime) {
        super.update(engine, deltaTime);
        guiScreenManager.update();
        if (pendingAction != null) {
            Runnable action = pendingAction;
            pendingAction = null;
            action.run();
        }
    }

    /**
     * Leaves the menu to play the world in the folder (under the saves directory).
     * */
    public void playWorld(String worldFolderName) {
        pendingAction = () -> engine.setScene(new CubesScene(worldFolderName));
    }

    /**
     * Stops the application.
     * */
    public void quit() {
        pendingAction = () -> engine.stop();
    }

    @Override
    public void destroy() {
        if (guiScreenManager != null) {
            guiScreenManager.setGuiScreen(null);
        }
        super.destroy();
    }

    @Override
    public boolean destroyUponReplacement() {
        return true;
    }

    public GuiScreenManager<CubesMenuScene> getGuiScreenManager() {
        return guiScreenManager;
    }

    public Path getSavesDirectory() {
        return savesDirectory;
    }

    /**
     * Clears to a dark blue, then draws the screen.
     * */
    private static final class MenuRenderer extends AbstractRenderer<RenderContext> {

        MenuRenderer(CubesMenuScene scene, RenderPipeline<RenderContext> pipeline) {
            super("cubesMenuRenderer", scene, pipeline);
        }

        @Override
        public void init(Engine engine, Window window) throws Exception {
            super.init(engine, window);
            glClearColor(0.07F, 0.11F, 0.15F, 1F);
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        }

        @Override
        public void render(Engine engine, Window window, double deltaTime) {
            glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
            super.render(engine, window, deltaTime);
        }
    }
}
