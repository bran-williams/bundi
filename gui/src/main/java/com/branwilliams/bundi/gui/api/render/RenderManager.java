package com.branwilliams.bundi.gui.api.render;

import com.branwilliams.bundi.gui.api.Component;
import com.branwilliams.bundi.gui.api.Container;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Manages the rendering of components. This is separated from the container manager to allow for a 'theme-able' component system. <br/>
 * Created by Brandon Williams on 1/29/2017.
 */
public class RenderManager {

    /**
     * Each component's class is mapped to a renderer. This is used to ensure each component type has it's own renderer.
     * */
    private final Map<ComponentRendererMatcher, ComponentRenderer> renderers = new HashMap<>();

    private PopupRenderer popupRenderer = new EmptyPopupRenderer();

    /**
     * Overlays found while rendering, drawn once everything else has been. Null when overlays are drawn in place.
     * */
    private List<Component> deferredOverlays = null;

    /** The clip areas of the containers being drawn, innermost first: x, y, width and height. */
    private final Deque<int[]> clips = new ArrayDeque<>();

    /**
     * Assigns this renderer to the class specified. Can render subclasses of this class.
     * */
    public <T extends Component> void setRenderer(Class<T> clazz, ComponentRenderer<T> renderer) {
        renderers.put(new ClassMatcher<>(clazz), renderer);
    }

    /**
     * Assigns this renderer to the class specified.
     * @param loose 'Loose-Comparison' - When false exactly matches the class, which may prove problematic with internal classes.
     * */
    public <T extends Component> void setRenderer(Class<T> clazz, boolean loose, ComponentRenderer<T> renderer) {
        renderers.put(new ClassMatcher<>(clazz, loose), renderer);
    }

    /**
     * Assigns this renderer to a class with a tag.
     * */
    public <T extends Component> void setRenderer(Class<T> clazz, boolean loose, String tag, ComponentRenderer<T> renderer) {
        renderers.put(new TagMatcher<>(tag, clazz, loose), renderer);
    }

    /**
     * Assigns this renderer to a class with a tag.
     * */
    public <T extends Component> void setRenderer(Class<T> clazz, String tag, ComponentRenderer<T> renderer) {
        renderers.put(new TagMatcher<>(tag, clazz), renderer);
    }

    /**
     * Renders a component and the components within that component.
     * */
    public void render(Component component) {
        if (component.isVisible()) {
            if (deferredOverlays != null && component.isOverlay()) {
                deferredOverlays.add(component);
                return;
            }

            // Filter the
            // ^ I'm keeping it this way.
            Optional<Map.Entry<ComponentRendererMatcher, ComponentRenderer>> renderer = renderers.entrySet().stream()
                    .max(Comparator.comparingInt(o -> o.getKey().matches(component)));
            if (renderer.isPresent()) {
                renderer.get().getValue().pre(component);
                renderer.get().getValue().render(component);

                // Render the children of this component if it is a container.
                if (component instanceof Container) {
                    boolean clipped = component instanceof ClipsChildren && pushClip(
                            ((ClipsChildren) component).getClipArea());
                    for (Component child : ((Container) component).getComponents()) {
                        if (((Container) component).isComponentInside(child) && insideClip(child.getArea())) {
                            render(child);
                        }
                    }
                    if (clipped) {
                        popClip();
                    }
                }
                renderer.get().getValue().post(component);
            }
        }
    }

    /**
     * Restricts drawing to an area, intersected with the current clip.
     *
     * @return False if clipping isn't supported (see {@link #applyClip}), in which case nothing was pushed.
     * */
    private boolean pushClip(int[] area) {
        int[] clip = clips.isEmpty() ? area.clone() : intersect(clips.peek(), area);
        if (!applyClip(clip)) {
            return false;
        }
        clips.push(clip);
        return true;
    }

    private void popClip() {
        clips.pop();
        applyClip(clips.peek());
    }

    /**
     * @return True if the area is at least partly inside the current clip.
     * */
    private boolean insideClip(int[] area) {
        int[] clip = clips.peek();
        return clip == null || (area[0] < clip[0] + clip[2] && area[0] + area[2] > clip[0]
                && area[1] < clip[1] + clip[3] && area[1] + area[3] > clip[1]);
    }

    private static int[] intersect(int[] a, int[] b) {
        int x = Math.max(a[0], b[0]);
        int y = Math.max(a[1], b[1]);
        int right = Math.min(a[0] + a[2], b[0] + b[2]);
        int bottom = Math.min(a[1] + a[3], b[1] + b[3]);
        return new int[] {x, y, Math.max(0, right - x), Math.max(0, bottom - y)};
    }

    /**
     * Restricts drawing to an area in screen coordinates, or lifts the restriction when the area is null.
     * Implementations that draw with a graphics API override this; the default doesn't clip.
     *
     * @return True if the area is applied.
     * */
    protected boolean applyClip(int[] area) {
        return false;
    }

    /**
     * Overlays rendered after this are deferred until {@link RenderManager#endOverlays()}.
     * */
    public void beginOverlays() {
        deferredOverlays = new ArrayList<>();
    }

    /**
     * Renders the overlays deferred since {@link RenderManager#beginOverlays()}, above everything else.
     * */
    public void endOverlays() {
        List<Component> overlays = deferredOverlays;
        deferredOverlays = null;
        if (overlays != null) {
            for (Component overlay : overlays) {
                render(overlay);
            }
        }
    }

    public void setPopupRenderer(PopupRenderer popupRenderer) {
        if (popupRenderer != null)
            this.popupRenderer = popupRenderer;
    }

    public PopupRenderer getPopupRenderer() {
        return popupRenderer;
    }

    /**
     * Matches a component to a renderer.
     * */
    public interface ComponentRendererMatcher {

        /**
         * @return The 'weight' of qualifiers this component passes from this matcher.
         * */
        int matches(Component component);
    }

    /**
     * Matches a renderer to a class. Can 'loosely' match to a class, meaning the component could also be a subclass of the class specified.
     * */
    public class ClassMatcher <T extends Component> implements ComponentRendererMatcher {

        private final Class<T> clazz;

        private boolean loose;

        private ClassMatcher(Class<T> clazz) {
            this(clazz, true);
        }

        private ClassMatcher(Class<T> clazz, boolean loose) {
            this.clazz = clazz;
            this.loose = loose;
        }

        @Override
        public int matches(Component component) {
            return loose ? (clazz.isAssignableFrom(component.getClass()) ? 1 : 0) :
                           (component.getClass() == clazz ? 3 : 0);
        }
    }

    /**
     * Matches a renderer to class with a tag.
     * */
    public class TagMatcher <T extends Component> extends ClassMatcher <T> {

        private final String tag;

        private TagMatcher(String tag, Class<T> clazz) {
            super(clazz);
            this.tag = tag;
        }

        private TagMatcher(String tag, Class<T> clazz, boolean loose) {
            super(clazz, loose);
            this.tag = tag;
        }

        @Override
        public int matches(Component component) {
            return (super.matches(component) > 0) ? (tag.equals(component.getTag()) ? 2 : 0) : 0;
        }
    }
}
