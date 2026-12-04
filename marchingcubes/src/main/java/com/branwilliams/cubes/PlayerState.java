package com.branwilliams.cubes;

import com.branwilliams.cubes.terrain.BrushShape;
import org.joml.Vector3f;

/**
 * The player's editing settings.
 */
public class PlayerState {

    /**
     * What the mouse buttons do in edit mode. Saves store the ordinal, so new tools go at the end; {@link #next()}
     * cycles in {@link #ORDER}, the order the toolbar shows.
     */
    public enum Tool {
        /** Left click adds terrain of the selected material, right click removes terrain. */
        SCULPT("Sculpt", "LMB raise  /  RMB dig"),
        /** Left click paints the selected material onto the terrain, right click picks the material under the cursor. */
        PAINT("Paint", "LMB paint  /  RMB pick material"),
        /** Left click pours water, right click drains it. */
        WATER("Water", "LMB pour  /  RMB drain  /  Shift + click spring"),
        /** Either button relaxes the terrain in the brush toward its neighbors, rounding off bumps and edges. */
        SMOOTH("Smooth", "LMB / RMB smooth"),
        /**
         * Levels the terrain in the brush to a plane fixed where the click started: left click a level plane, right
         * click the plane of the slope there.
         */
        FLATTEN("Flatten", "LMB level  /  RMB along the slope");

        /** The toolbar's order. */
        public static final Tool[] ORDER = {SCULPT, SMOOTH, FLATTEN, PAINT, WATER};

        private final String label;

        private final String hint;

        Tool(String label, String hint) {
            this.label = label;
            this.hint = hint;
        }

        /**
         * @return The next tool in toolbar order, wrapping around.
         * */
        public Tool next() {
            for (int i = 0; i < ORDER.length; i++) {
                if (ORDER[i] == this) {
                    return ORDER[(i + 1) % ORDER.length];
                }
            }
            return ORDER[0];
        }

        public String getLabel() {
            return label;
        }

        /**
         * @return What the mouse buttons do, for the toolbar.
         * */
        public String getHint() {
            return hint;
        }
    }

    /** The brush radius, in grid cells. */
    private int editRadius = 2;

    /** How fast sculpting changes density, per second. */
    private float editRate = 1F;

    private boolean shouldEdit;

    private Tool tool = Tool.SCULPT;

    private BrushShape brushShape = BrushShape.SPHERE;

    /** The terrain material id used for sculpting and painting. */
    private int selectedMaterial = 1;

    /** While flattening: a point on the target plane, and its normal. Null otherwise. Not saved. */
    private Vector3f flattenPoint;

    private Vector3f flattenNormal;

    /** While flattening: how fast density changes per world unit across the surface where the click started. */
    private float flattenGradient = 1F;

    /** True while a mouse button is applying the tool. Not saved. */
    private boolean applying;

    public boolean isApplying() {
        return applying;
    }

    public void setApplying(boolean applying) {
        this.applying = applying;
    }

    public int getEditRadius() {
        return editRadius;
    }

    public void setEditRadius(int editRadius) {
        this.editRadius = editRadius;
    }

    /**
     * @return The brush radius in world units. A radius of 0 still reaches the nearest grid points.
     * */
    public float getBrushRadius(float cubeSize) {
        return (editRadius + 0.75F) * cubeSize;
    }

    public float getEditRate() {
        return editRate;
    }

    public void setEditRate(float editRate) {
        this.editRate = editRate;
    }

    public boolean isShouldEdit() {
        return shouldEdit;
    }

    public void setShouldEdit(boolean shouldEdit) {
        this.shouldEdit = shouldEdit;
    }

    public Tool getTool() {
        return tool;
    }

    public void setTool(Tool tool) {
        this.tool = tool;
    }

    public BrushShape getBrushShape() {
        return brushShape;
    }

    public void setBrushShape(BrushShape brushShape) {
        this.brushShape = brushShape;
    }

    public int getSelectedMaterial() {
        return selectedMaterial;
    }

    public void setSelectedMaterial(int selectedMaterial) {
        this.selectedMaterial = selectedMaterial;
    }

    /**
     * Fixes the plane flattening levels to, until {@link #clearFlattenPlane()}.
     * */
    public void setFlattenPlane(Vector3f point, Vector3f normal, float gradient) {
        this.flattenPoint = new Vector3f(point);
        this.flattenNormal = new Vector3f(normal).normalize();
        this.flattenGradient = gradient;
    }

    public void clearFlattenPlane() {
        flattenPoint = null;
        flattenNormal = null;
    }

    /**
     * @return A point on the plane being flattened to, or null when not flattening.
     * */
    public Vector3f getFlattenPoint() {
        return flattenPoint;
    }

    public Vector3f getFlattenNormal() {
        return flattenNormal;
    }

    public float getFlattenGradient() {
        return flattenGradient;
    }
}
