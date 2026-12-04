package com.branwilliams.bundi.gui.api.render;

/**
 * A container whose children are drawn only inside an area of it, e.g. a scrollable container's viewport. The
 * {@link RenderManager} clips them there.
 */
public interface ClipsChildren {

    /**
     * @return The area children may draw in: x, y, width and height in screen (UI) coordinates.
     * */
    int[] getClipArea();
}
