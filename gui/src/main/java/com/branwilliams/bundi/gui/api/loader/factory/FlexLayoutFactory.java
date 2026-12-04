package com.branwilliams.bundi.gui.api.loader.factory;

import com.branwilliams.bundi.gui.api.Toolbox;
import com.branwilliams.bundi.gui.api.layouts.FlexLayout;
import com.branwilliams.bundi.gui.api.loader.UIElementFactory;
import com.branwilliams.bundi.gui.api.loader.UIElementType;
import com.branwilliams.bundi.gui.util.XmlUtils;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

/**
 * Creates a {@link FlexLayout}. Children use the 'weight' attribute to share the remaining space.
 */
public class FlexLayoutFactory implements UIElementFactory<FlexLayout> {

    @Override
    public FlexLayout createElement(Toolbox toolbox, Node node, NamedNodeMap attributes, int parentWidth, int parentHeight) {
        boolean vertical = XmlUtils.getAttributeBoolean(attributes, "vertical", true);
        int padding = XmlUtils.getAttributeInt(attributes, "padding", 0);
        int componentPadding = XmlUtils.getAttributeInt(attributes, "componentpadding", padding);
        boolean stretch = XmlUtils.getAttributeBoolean(attributes, "stretch", true);
        return new FlexLayout(vertical, padding, componentPadding, stretch);
    }

    @Override
    public UIElementType getType() {
        return UIElementType.LAYOUT;
    }

    @Override
    public String getName() {
        return "flexlayout";
    }
}
