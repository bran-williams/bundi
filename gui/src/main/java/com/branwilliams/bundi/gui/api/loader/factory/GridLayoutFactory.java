package com.branwilliams.bundi.gui.api.loader.factory;

import com.branwilliams.bundi.gui.api.Toolbox;
import com.branwilliams.bundi.gui.api.layouts.GridLayout;
import com.branwilliams.bundi.gui.api.loader.UIElementFactory;
import com.branwilliams.bundi.gui.api.loader.UIElementType;
import com.branwilliams.bundi.gui.util.XmlUtils;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

/**
 * Created by Brandon Williams on 10/1/2019.
 */
public class GridLayoutFactory implements UIElementFactory<GridLayout> {

    @Override
    public GridLayout createElement(Toolbox toolbox, Node node, NamedNodeMap attributes, int parentWidth, int parentHeight) {
        int rows = XmlUtils.getAttributeInt(attributes, "rows", 0);
        int columns = XmlUtils.getAttributeInt(attributes, "columns", 0);

        // Padding is used whenever horizontal and vertical padding are not defined.
        int padding = XmlUtils.getAttributeInt(attributes, "padding", 0);
        int horizontalPadding = XmlUtils.getAttributePos(attributes, "horizontalpadding", padding, parentWidth);
        int verticalPadding = XmlUtils.getAttributePos(attributes, "verticalpadding", padding, parentHeight);

        // Padding is also used for component padding whenever it is not defined.
        int componentPadding = XmlUtils.getAttributeInt(attributes, "componentpadding", padding);

        boolean forcedSize = XmlUtils.getAttributeBoolean(attributes, "forcedsize", true);

        // Uniform grids divide the container into equally sized cells.
        boolean uniform = XmlUtils.getAttributeBoolean(attributes, "uniform", false);

        GridLayout gridLayout = new GridLayout(rows, columns, verticalPadding, horizontalPadding, componentPadding,
                forcedSize);
        gridLayout.setUniform(uniform);
        return gridLayout;
    }

    @Override
    public UIElementType getType() {
        return UIElementType.LAYOUT;
    }

    @Override
    public String getName() {
        return "gridlayout";
    }
}
