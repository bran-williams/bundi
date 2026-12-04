package com.branwilliams.bundi.gui.impl;

import com.branwilliams.bundi.engine.font.BasicFontRenderer;
import com.branwilliams.bundi.engine.font.FontRenderer;
import com.branwilliams.bundi.gui.api.PopupContainer;
import com.branwilliams.bundi.gui.impl.render.ShapeRenderer;
import com.branwilliams.bundi.gui.api.Container;
import com.branwilliams.bundi.gui.api.Toolbox;
import com.branwilliams.bundi.gui.api.components.*;
import com.branwilliams.bundi.gui.api.containers.Frame;
import com.branwilliams.bundi.gui.api.containers.ScrollableContainer;
import com.branwilliams.bundi.gui.impl.render.*;
import com.branwilliams.bundi.gui.api.render.ImageRenderer;
import com.branwilliams.bundi.gui.api.render.RenderManager;

/**
 * Basic implementation of the renderer for the GUI. <br/>
 * Created by Brandon Williams on 2/13/2017.
 */
public class BasicRenderer extends RenderManager {

    private final int[] viewport = new int[4];

    /**
     * Clips with the scissor test. UI coordinates run down from the window's top left in window units; the scissor
     * box runs up from the bottom left in framebuffer pixels, which differ on high-DPI displays.
     * */
    @Override
    protected boolean applyClip(int[] area) {
        if (area == null) {
            org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST);
            return true;
        }
        int width = toolbox.getWidth();
        int height = toolbox.getHeight();
        if (width <= 0 || height <= 0) {
            return false;
        }
        org.lwjgl.opengl.GL11.glGetIntegerv(org.lwjgl.opengl.GL11.GL_VIEWPORT, viewport);
        float scaleX = viewport[2] / (float) width;
        float scaleY = viewport[3] / (float) height;
        int x = Math.round(area[0] * scaleX);
        int y = Math.round((height - (area[1] + area[3])) * scaleY);
        org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST);
        org.lwjgl.opengl.GL11.glScissor(viewport[0] + x, viewport[1] + y, Math.max(0, Math.round(area[2] * scaleX)),
                Math.max(0, Math.round(area[3] * scaleY)));
        return true;
    }

    private final FontRenderer fontRenderer = new BasicFontRenderer();
    
    private final ImageRenderer imageRenderer;

    private final Toolbox toolbox;

    private final ShapeRenderer shapeRenderer;

    public BasicRenderer(Toolbox toolbox) {
        super();
        this.toolbox = toolbox;
        this.shapeRenderer = new ShapeRenderer();
        this.imageRenderer = new BasicImageRenderer();

        this.setPopupRenderer(new BasicPopupRenderer(shapeRenderer, toolbox, fontRenderer, imageRenderer));
        this.setRenderer(Button.class, new ButtonRenderer(shapeRenderer, toolbox, fontRenderer, imageRenderer));
        this.setRenderer(Checkbox.class, new CheckboxRenderer(shapeRenderer, toolbox, fontRenderer, imageRenderer));
        this.setRenderer(Container.class, false, new ContainerRenderer(shapeRenderer, toolbox, fontRenderer, imageRenderer));
        this.setRenderer(ScrollableContainer.class, false, new ScrollableContainerRenderer(shapeRenderer, toolbox, fontRenderer, imageRenderer));
        this.setRenderer(PopupContainer.class, false, new PopupContainerRenderer(shapeRenderer, toolbox, fontRenderer, imageRenderer));
        this.setRenderer(Slider.class, new SliderRenderer(shapeRenderer, toolbox, fontRenderer, imageRenderer));
        this.setRenderer(Label.class, new LabelRenderer(shapeRenderer, toolbox, fontRenderer, imageRenderer));
        this.setRenderer(TextField.class, new TextFieldRenderer(shapeRenderer, toolbox, fontRenderer, imageRenderer));
        this.setRenderer(ComboBox.class, new ComboBoxRenderer(shapeRenderer, toolbox, fontRenderer, imageRenderer));
        this.setRenderer(Frame.class, true, new FrameRenderer(shapeRenderer, toolbox, fontRenderer, imageRenderer));
        this.setRenderer(Image.class, true, new com.branwilliams.bundi.gui.impl.render.ImageRenderer(shapeRenderer, toolbox, fontRenderer, imageRenderer));
        this.setRenderer(Button.class, new ButtonRenderer(shapeRenderer, toolbox, fontRenderer, imageRenderer));

    }

    public FontRenderer getFontRenderer() {
        return fontRenderer;
    }

    public ImageRenderer getImageRenderer() {
        return imageRenderer;
    }

    public Toolbox getToolbox() {
        return toolbox;
    }
}
