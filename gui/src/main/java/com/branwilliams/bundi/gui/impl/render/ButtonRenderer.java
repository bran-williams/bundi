package com.branwilliams.bundi.gui.impl.render;

import com.branwilliams.bundi.engine.font.FontRenderer;
import com.branwilliams.bundi.engine.util.ColorUtils;
import com.branwilliams.bundi.gui.api.Toolbox;
import com.branwilliams.bundi.gui.api.components.Button;
import com.branwilliams.bundi.gui.api.render.ImageRenderer;
import com.branwilliams.bundi.gui.impl.AbstractComponentRenderer;

import java.awt.*;

import static com.branwilliams.bundi.gui.impl.Pointers.COLOR_DEFAULT_BUTTON_ACTIVE;
import static com.branwilliams.bundi.gui.impl.Pointers.COLOR_DEFAULT_BUTTON_INACTIVE;
import static com.branwilliams.bundi.gui.impl.Pointers.COLOR_HIGHLIGHT;

/**
 * Draws a button's background, brighter while hovered and darker while pressed. An inactive button gets no hover or
 * press effects and is dimmed, contents included; a selected button is outlined in the highlight color. <br/>
 * Created by Brandon Williams on 2/19/2017.
 */
public class ButtonRenderer extends AbstractComponentRenderer<Button> {

    /** The outline width of a selected button, in pixels. */
    private static final int SELECTION_OUTLINE = 2;

    /** How much of an inactive button shows through the dimming over it. */
    private static final int INACTIVE_DIM_ALPHA = 140;

    public ButtonRenderer(ShapeRenderer shapeRenderer, Toolbox toolbox, FontRenderer fontRenderer, ImageRenderer imageRenderer) {
        super(shapeRenderer, toolbox, fontRenderer, imageRenderer);
    }

    @Override
    public void render(Button button) {
        Color backgroundColor;
        if (button.getBackgroundColor() != null) {
            backgroundColor = button.getBackgroundColor();
        } else if (button.isActive()) {
            backgroundColor = toolbox.get(COLOR_DEFAULT_BUTTON_ACTIVE);
        } else {
            backgroundColor = toolbox.get(COLOR_DEFAULT_BUTTON_INACTIVE);
        }
        if (button.isActive()) {
            backgroundColor = ColorUtils.getColorWithEffects(backgroundColor, button.isHovered(), button.isPressed());
        }
        if (button.isSelected()) {
            backgroundColor = backgroundColor.brighter();
        }
        shapeRenderer.drawRect(button.getArea(), backgroundColor.getRGB());
    }

    @Override
    public void post(Button button) {
        int x = button.getX(), y = button.getY();
        int x1 = x + button.getWidth(), y1 = y + button.getHeight();
        if (!button.isActive()) {
            // Over the contents too, so labels read as disabled.
            shapeRenderer.drawRect(x, y, x1, y1, new Color(30, 30, 30, INACTIVE_DIM_ALPHA));
        }
        if (button.isSelected()) {
            Color outline = toolbox.get(COLOR_HIGHLIGHT);
            shapeRenderer.drawRect(x, y, x1, y + SELECTION_OUTLINE, outline);
            shapeRenderer.drawRect(x, y1 - SELECTION_OUTLINE, x1, y1, outline);
            shapeRenderer.drawRect(x, y, x + SELECTION_OUTLINE, y1, outline);
            shapeRenderer.drawRect(x1 - SELECTION_OUTLINE, y, x1, y1, outline);
        }
    }
}
