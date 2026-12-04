package com.branwilliams.cubes.system;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.window.KeyListener;
import com.branwilliams.bundi.engine.core.window.MouseListener;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.ecs.AbstractSystem;
import com.branwilliams.bundi.engine.ecs.EntitySystemManager;
import com.branwilliams.bundi.engine.ecs.matchers.ClassComponentMatcher;
import com.branwilliams.bundi.engine.shader.Transformable;
import com.branwilliams.cubes.CubesScene;
import com.branwilliams.cubes.PlayerState;
import com.branwilliams.cubes.math.RaycastResult;
import com.branwilliams.cubes.terrain.BrushShape;
import com.branwilliams.cubes.terrain.TerrainMaterial;
import com.branwilliams.cubes.terrain.TerrainBrush;
import com.branwilliams.cubes.terrain.TerrainChunkData;
import com.branwilliams.cubes.water.WaterSimulation;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.lwjgl.glfw.GLFW.*;

/**
 * Edits the terrain where the player is looking.
 * <ul>
 *     <li>Sculpt: left click adds terrain of the selected material, right click removes terrain. Each material's
 *     edit strength scales the rate, so e.g. rock changes in smaller steps than sand.</li>
 *     <li>Paint: left click paints the selected material onto solid terrain, right click picks the material under the
 *     cursor.</li>
 *     <li>Water: left click pours water, right click drains it. It aims at the water's surface as well as the
 *     terrain.</li>
 *     <li>Smooth: either button rounds off the terrain in the brush.</li>
 *     <li>Flatten: left click levels the terrain to a level plane at the height where the click started, right click
 *     to the plane of the slope there. The plane stays put until the button is released.</li>
 * </ul>
 * The brush ({@link BrushShape}: N cycles sphere, cube and cylinder) is centered on the exact hit point and its effect
 * fades towards its edge. T/Y resize it, the mouse wheel changes its strength. Nothing happens while a screen (pause,
 * loading) is open.
 * <br/><br/>
 * The world's iso level can't be changed here: changing it rebuilds every mesh and floods the water simulation.
 *
 * @author Brandon
 * @since January 25, 2020
 */
public class PlayerInteractSystem extends AbstractSystem implements KeyListener, MouseListener {

    private final CubesScene scene;

    private final Supplier<Float> raycastDistance;

    /** The mouse button held down, or -1. Starts at -1 so edit mode does not begin editing by itself. */
    private int pressed = -1;

    private boolean shouldEdit;

    private long lastRippleNanos;

    private final Supplier<PlayerState> playerState;

    public PlayerInteractSystem(CubesScene scene, Supplier<Float> raycastDistance) {
        super(new ClassComponentMatcher(Transformable.class));
        this.scene = scene;
        this.scene.addMouseListener(this);
        this.scene.addKeyListener(this);
        this.raycastDistance = raycastDistance;
        this.playerState = scene::getPlayerState;
    }

    @Override
    public void init(Engine engine, EntitySystemManager entitySystemManager, Window window) {

    }

    @Override
    public void update(Engine engine, EntitySystemManager entitySystemManager, double deltaTime) {
        if (scene.isPaused()) {
            // A screen is open: no brush, and a click that closed the screen doesn't carry into an edit.
            scene.setRaycast(null);
            pressed = -1;
            return;
        }
        if (!shouldEdit) {
            scene.setRaycast(null);
            return;
        }
        PlayerState state = playerState.get();
        RaycastResult raycast = scene.getWorld().raycast(scene.getCamera().getPosition(),
                scene.getCamera().getFacingDirection(), raycastDistance.get());
        if (state.getTool() == PlayerState.Tool.WATER) {
            // The water tool also aims at the water's surface, so lakes can be drained.
            RaycastResult water = scene.getWorld().raycastWater(scene.getCamera().getPosition(),
                    scene.getCamera().getFacingDirection(), raycastDistance.get());
            if (water != null && (raycast == null || water.distance < raycast.distance)) {
                raycast = water;
            }
        }
        scene.setRaycast(raycast);
        state.setApplying(pressed != -1 && raycast != null);
        if (pressed == -1) {
            state.clearFlattenPlane();
        }
        if (raycast == null || pressed == -1) {
            return;
        }

        if (state.getTool() == PlayerState.Tool.SCULPT) {
            sculpt(raycast.position, state, pressed == GLFW_MOUSE_BUTTON_LEFT, (float) deltaTime);
            if (scene.getWorld().getWaterFraction(scene.getWorld().toNearestGrid(raycast.position.x),
                    scene.getWorld().toNearestGrid(raycast.position.y + 0.5F),
                    scene.getWorld().toNearestGrid(raycast.position.z)) > 0F) {
                ripple(raycast.position, 0.5F);
            }
        } else if (state.getTool() == PlayerState.Tool.WATER) {
            water(raycast.position, state, pressed == GLFW_MOUSE_BUTTON_LEFT, (float) deltaTime);
            ripple(raycast.position, 0.6F);
        } else if (state.getTool() == PlayerState.Tool.SMOOTH) {
            TerrainBrush.smooth(scene.getWorld(), raycast.position, brushRadius(state), state.getBrushShape(),
                    state.getEditRate() * (float) deltaTime);
        } else if (state.getTool() == PlayerState.Tool.FLATTEN) {
            flatten(raycast, state, pressed == GLFW_MOUSE_BUTTON_LEFT, (float) deltaTime);
        } else if (pressed == GLFW_MOUSE_BUTTON_LEFT) {
            paint(raycast.position, state);
        } else if (raycast.material != 0) {
            state.setSelectedMaterial(raycast.material);
        }
    }

    /**
     * Levels the terrain in the brush to the plane fixed when the button went down: level at the hit's height (left),
     * or along the surface there (right).
     * */
    private void flatten(RaycastResult raycast, PlayerState state, boolean level, float deltaTime) {
        MarchingCubeWorld world = scene.getWorld();
        if (state.getFlattenPoint() == null) {
            Vector3f normal = level ? new Vector3f(0F, 1F, 0F) : new Vector3f(raycast.normal);
            state.setFlattenPlane(raycast.position, normal, TerrainBrush.densityGradient(world, raycast.position));
        }
        TerrainBrush.flatten(world, raycast.position, brushRadius(state), state.getBrushShape(),
                state.getFlattenPoint(), state.getFlattenNormal(), state.getFlattenGradient(),
                state.getEditRate() * deltaTime);
    }

    /**
     * Pours water into the empty points in the brush (left button), or drains it (right button), most at the center.
     * */
    private void water(Vector3f center, PlayerState state, boolean pour, float deltaTime) {
        WaterSimulation simulation = scene.getWorld().getWater();
        if (simulation == null) {
            return;
        }
        float rate = state.getEditRate() * deltaTime * TerrainChunkData.WATER_FULL * 3F;
        TerrainBrush.forEachPoint(scene.getWorld(), center, brushRadius(state), state.getBrushShape(),
                (x, y, z, falloff) -> {
            int amount = Math.max(1, Math.round(rate * falloff));
            if (pour) {
                simulation.pour(x, y, z, amount);
            } else {
                simulation.drain(x, y, z, amount);
            }
        });
    }

    /**
     * Starts a ripple at the point, at most a few times a second.
     * */
    private void ripple(Vector3f point, float strength) {
        long now = System.nanoTime();
        if (now - lastRippleNanos > 250_000_000L) {
            lastRippleNanos = now;
            scene.addRipple(point.x, point.y, point.z, strength);
        }
    }

    private void sculpt(Vector3f center, PlayerState state, boolean add, float deltaTime) {
        TerrainBrush.sculpt(scene.getWorld(), scene.getMaterialRegistry(), center, brushRadius(state),
                state.getBrushShape(), add, state.getEditRate() * deltaTime, state.getSelectedMaterial());
    }

    private void paint(Vector3f center, PlayerState state) {
        if (scene.getMaterialRegistry().get(state.getSelectedMaterial()) != null) {
            TerrainBrush.paint(scene.getWorld(), center, brushRadius(state), state.getBrushShape(),
                    state.getSelectedMaterial());
        }
    }

    /**
     * @return The brush radius in world units.
     * */
    private float brushRadius(PlayerState state) {
        return state.getBrushRadius(scene.getWorld().getCubeSize());
    }

    @Override
    public void fixedUpdate(Engine engine, EntitySystemManager entitySystemManager, double deltaTime) {
    }

    @Override
    public void move(Window window, float newMouseX, float newMouseY, float oldMouseX, float oldMouseY) {

    }

    @Override
    public void press(Window window, float mouseX, float mouseY, int buttonId) {
        if (scene.isPaused()) {
            return;
        }
        PlayerState state = playerState.get();
        if (shouldEdit && state.getTool() == PlayerState.Tool.WATER && (window.isKeyPressed(GLFW_KEY_LEFT_SHIFT)
                || window.isKeyPressed(GLFW_KEY_RIGHT_SHIFT))) {
            // Shift + click: place or remove a spring, once per click.
            spring(buttonId == GLFW_MOUSE_BUTTON_LEFT);
            return;
        }
        pressed = buttonId;
    }

    /**
     * Places a spring at the open point beside where the player is looking, or removes the nearest spring there.
     * */
    private void spring(boolean place) {
        RaycastResult raycast = scene.getRaycast();
        if (raycast == null) {
            return;
        }
        MarchingCubeWorld world = scene.getWorld();
        float cube = world.getCubeSize();
        int x = world.toNearestGrid(raycast.position.x + raycast.normal.x * 0.5F * cube);
        int y = world.toNearestGrid(raycast.position.y + raycast.normal.y * 0.5F * cube);
        int z = world.toNearestGrid(raycast.position.z + raycast.normal.z * 0.5F * cube);
        if (place) {
            world.addSpring(x, y, z);
            return;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (world.removeSpring(x + dx, y + dy, z + dz)) {
                        return;
                    }
                }
            }
        }
    }

    @Override
    public void release(Window window, float mouseX, float mouseY, int buttonId) {
        pressed = -1;
        PlayerState state = playerState.get();
        if (state != null) {
            state.clearFlattenPlane();
        }
    }

    @Override
    public void wheel(Window window, double xoffset, double yoffset) {
        PlayerState playerState = this.playerState.get();
        if (shouldEdit && !scene.isPaused()) {
            if (yoffset > 0) {
                playerState.setEditRate(playerState.getEditRate() + 0.1F);
            } else if (yoffset < 0) {
                playerState.setEditRate(playerState.getEditRate() - 0.1F);
            }
            playerState.setEditRate(Math.max(0.1F, playerState.getEditRate()));
        }
    }

    @Override
    public void keyPress(Window window, int key, int scancode, int mods) {
        if (scene.isPaused()) {
            // Keys go to the open screen, e.g. typing into a text field.
            return;
        }
        PlayerState state = this.playerState.get();
        if (key == GLFW_KEY_T) {
            state.setEditRadius(Math.max(0, state.getEditRadius() - 1));
        }
        if (key == GLFW_KEY_Y) {
            state.setEditRadius(state.getEditRadius() + 1);
        }
        if (key == GLFW_KEY_M) {
            state.setTool(state.getTool().next());
            state.clearFlattenPlane();
        }
        if (key == GLFW_KEY_N) {
            state.setBrushShape(state.getBrushShape().next());
        }
        if (key >= GLFW_KEY_1 && key <= GLFW_KEY_9) {
            // Number keys select materials in id order.
            List<TerrainMaterial> materials = new ArrayList<>(scene.getMaterialRegistry().all());
            int index = key - GLFW_KEY_1;
            if (index < materials.size()) {
                state.setSelectedMaterial(materials.get(index).getId());
            }
        }
        if (key == GLFW_KEY_LEFT_CONTROL || key == GLFW_KEY_RIGHT_CONTROL) {
            shouldEdit = !shouldEdit;
            state.setShouldEdit(shouldEdit);
        }
    }

    @Override
    public void keyRelease(Window window, int key, int scancode, int mods) {

    }
}
