package com.branwilliams.bundi.gui.api.layouts;

import com.branwilliams.bundi.gui.api.Component;
import com.branwilliams.bundi.gui.api.Layout;
import com.branwilliams.bundi.gui.api.Widget;

import java.util.List;

/**
 * Lays out components in a single row or column. Components with a layout weight share the space left over by the
 * components without one, in proportion to their weight. Components without a weight keep their own size. <br/>
 * <pre>
 * &lt;FlexLayout vertical="false" padding="4" componentPadding="8"/&gt;
 * &lt;TextField weight="1"/&gt;              &lt;!-- fills the remaining width --&gt;
 * &lt;Button width="80"/&gt;                 &lt;!-- keeps its width --&gt;
 * </pre>
 * When stretching, every component also fills the container along the other axis.
 */
public class FlexLayout implements Layout<Widget, Component> {

    private final boolean vertical;

    // Padding used between the components and the container.
    private final int padding;

    // Padding used between the components.
    private final int componentPadding;

    // Forces the components to fill the container along the cross axis.
    private final boolean stretch;

    public FlexLayout(boolean vertical) {
        this(vertical, 0, 0, true);
    }

    public FlexLayout(boolean vertical, int padding, int componentPadding, boolean stretch) {
        this.vertical = vertical;
        this.padding = padding;
        this.componentPadding = componentPadding;
        this.stretch = stretch;
    }

    @Override
    public int[] layout(Widget container, List<Component> components) {
        int mainSize = vertical ? container.getHeight() : container.getWidth();
        int crossSize = (vertical ? container.getWidth() : container.getHeight()) - padding * 2;

        // Space left over once the fixed size components and padding are accounted for.
        int remaining = mainSize - padding * 2 - componentPadding * Math.max(0, components.size() - 1);
        float totalWeight = 0F;
        for (Component component : components) {
            if (component.getLayoutWeight() > 0F) {
                totalWeight += component.getLayoutWeight();
            } else {
                remaining -= getMainSize(component);
            }
        }
        remaining = Math.max(0, remaining);

        int mainPosition = (vertical ? container.getY() : container.getX()) + padding;
        int crossPosition = (vertical ? container.getX() : container.getY()) + padding;
        int maxCrossSize = 0;

        // Weighted space is handed out cumulatively so rounding never leaves a gap at the end.
        float weightSoFar = 0F;
        int distributed = 0;

        for (Component component : components) {
            if (component.getLayoutWeight() > 0F) {
                weightSoFar += component.getLayoutWeight();
                int target = Math.round(remaining * (weightSoFar / totalWeight));
                setMainSize(component, target - distributed);
                distributed = target;
            }

            if (stretch) {
                setCrossSize(component, crossSize);
            }

            if (vertical) {
                component.setPosition(crossPosition, mainPosition);
            } else {
                component.setPosition(mainPosition, crossPosition);
            }

            mainPosition += getMainSize(component) + componentPadding;
            maxCrossSize = Math.max(maxCrossSize, vertical ? component.getWidth() : component.getHeight());
        }

        int usedMainSize = mainPosition - (vertical ? container.getY() : container.getX())
                - (components.isEmpty() ? 0 : componentPadding) + padding;
        int usedCrossSize = maxCrossSize + padding * 2;

        return vertical ? new int[] { Math.max(container.getWidth(), usedCrossSize), usedMainSize }
                : new int[] { usedMainSize, Math.max(container.getHeight(), usedCrossSize) };
    }

    private int getMainSize(Widget widget) {
        return vertical ? widget.getHeight() : widget.getWidth();
    }

    private void setMainSize(Widget widget, int size) {
        if (vertical) {
            widget.setHeight(size);
        } else {
            widget.setWidth(size);
        }
    }

    private void setCrossSize(Widget widget, int size) {
        if (vertical) {
            widget.setWidth(size);
        } else {
            widget.setHeight(size);
        }
    }

    public boolean isVertical() {
        return vertical;
    }

    public int getPadding() {
        return padding;
    }

    public int getComponentPadding() {
        return componentPadding;
    }

    public boolean isStretch() {
        return stretch;
    }
}
