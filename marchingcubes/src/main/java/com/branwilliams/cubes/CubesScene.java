package com.branwilliams.cubes;

import com.branwilliams.bundi.engine.core.*;
import com.branwilliams.bundi.engine.core.pipeline.HdrRenderContext;
import com.branwilliams.bundi.engine.core.pipeline.RenderPipeline;
import com.branwilliams.bundi.engine.core.pipeline.passes.BeginHdrSceneRenderPass;
import com.branwilliams.bundi.engine.core.pipeline.passes.DisableWireframeRenderPass;
import com.branwilliams.bundi.engine.core.pipeline.passes.EnableWireframeRenderPass;
import com.branwilliams.bundi.engine.core.pipeline.passes.ToneMappingRenderPass;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.material.Material;
import com.branwilliams.bundi.engine.material.SurfaceInputs;
import com.branwilliams.cubes.terrain.*;
import com.branwilliams.bundi.engine.shader.*;
import com.branwilliams.bundi.engine.shader.modular.EntityRenderableSource;
import com.branwilliams.bundi.engine.shader.modular.ModularRenderPass;
import com.branwilliams.bundi.engine.shader.modular.Renderable;
import com.branwilliams.bundi.engine.shader.modular.RenderableSource;
import com.branwilliams.bundi.engine.shader.modular.OutputTarget;
import com.branwilliams.bundi.engine.shader.modular.ShadingModel;
import com.branwilliams.bundi.engine.shader.modular.ShadingModels;
import com.branwilliams.bundi.engine.shader.modular.features.FogFeature;
import com.branwilliams.bundi.engine.shader.modular.features.LightingFeature;
import com.branwilliams.bundi.engine.systems.DebugCameraMoveSystem;
import com.branwilliams.bundi.engine.texture.TextureLoader;
import com.branwilliams.cubes.builder.GlSectionMeshUploader;
import com.branwilliams.cubes.builder.MarchingCubesMeshBuilder;
import com.branwilliams.cubes.lighting.LightingRules;
import com.branwilliams.cubes.lighting.WorldLighting;
import com.branwilliams.cubes.pipeline.WaterDebugRenderPass;
import com.branwilliams.cubes.terrain.TerrainChunkData;
import com.branwilliams.cubes.terrain.WetnessFeature;
import com.branwilliams.cubes.water.FarOcean;
import com.branwilliams.cubes.water.SprayParticles;
import com.branwilliams.cubes.water.SprayRenderPass;
import com.branwilliams.cubes.water.WetnessVolume;
import com.branwilliams.cubes.water.RippleField;
import com.branwilliams.cubes.water.WaterBudget;
import com.branwilliams.cubes.water.WaterDebugMode;
import com.branwilliams.cubes.water.UnderwaterRenderPass;
import com.branwilliams.cubes.water.WaterRenderPass;
import com.branwilliams.cubes.water.WaterSimulation;
import com.branwilliams.cubes.water.WaterView;
import com.branwilliams.cubes.water.WakeField;
import com.branwilliams.cubes.water.WorldWaterAccess;
import com.branwilliams.cubes.world.GridKey;
import com.branwilliams.cubes.gui.LoadingScreen;
import com.branwilliams.cubes.gui.PauseScreen;
import com.branwilliams.bundi.gui.pipeline.GuiRenderPass;
import com.branwilliams.bundi.gui.screen.GuiScreen;
import com.branwilliams.bundi.gui.screen.GuiScreenManager;
import com.branwilliams.cubes.save.GeneratorSettings;
import com.branwilliams.cubes.save.PlayerData;
import com.branwilliams.cubes.save.RegionWorldStore;
import com.branwilliams.cubes.save.WorldHeader;
import com.branwilliams.cubes.save.WorldLockedException;
import com.branwilliams.cubes.save.WorldSave;
import com.branwilliams.cubes.math.RaycastResult;
import com.branwilliams.cubes.grass.GrassCatalog;
import com.branwilliams.cubes.grass.GrassField;
import com.branwilliams.cubes.grass.GrassRenderPass;
import com.branwilliams.cubes.grass.GrassView;
import com.branwilliams.cubes.pipeline.BrushRenderPass;
import com.branwilliams.cubes.pipeline.DebugRenderPass;
import com.branwilliams.cubes.pipeline.RaycastResultRenderPass;
import com.branwilliams.cubes.player.AvatarModel;
import com.branwilliams.cubes.player.CameraMode;
import com.branwilliams.cubes.player.CollisionWorld;
import com.branwilliams.cubes.player.GooseRig;
import com.branwilliams.cubes.player.Player;
import com.branwilliams.cubes.player.PlayerAvatar;
import com.branwilliams.cubes.player.PlayerBody;
import com.branwilliams.cubes.player.WorldCollision;
import com.branwilliams.cubes.system.PlayerControlSystem;
import com.branwilliams.cubes.system.PlayerInteractSystem;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.NormalMode;
import com.branwilliams.cubes.world.ChunkJobs;
import com.branwilliams.cubes.world.ChunkStreamer;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import org.joml.Vector3f;
import org.joml.Vector3i;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static com.branwilliams.bundi.engine.util.ColorUtils.*;
import static org.lwjgl.glfw.GLFW.*;

/**
 * Editable marching cubes terrain made of materials (grass, rock, ...), rendered with physically based shading into
 * an HDR buffer. P switches the terrain between the PBR and Blinn-Phong shading models.
 * <br/><br/>
 * The world has no bounds in X and Z: a {@link ChunkStreamer} loads columns around the camera and unloads them
 * behind it, generating and meshing them on worker threads. Light levels are baked into the terrain (sky light and
 * colored light from glowing materials); L switches baked light off for comparison, and V shows the light itself.
 * <br/><br/>
 * The world is saved under {@code <assets>/cubes/saves/<world>/}: every generated column, the seed and generator
 * settings, and the player. It autosaves every two minutes, on F5, and when the scene closes.
 * <br/><br/>
 * Grass grows on grassy materials near the camera ({@link GrassField}, drawn by {@link GrassRenderPass}); H switches
 * it off for comparison.
 * <br/><br/>
 * A loading screen covers the world until the terrain around the player is ready. Escape opens the pause screen,
 * which freezes the player (not the world) and can save and quit to the {@link CubesMenuScene}. F1 shows the
 * controls, F3 the debug readout.
 *
 * @author Brandon
 * @since November 30, 2019
 */
public class CubesScene extends AbstractScene implements WaterView, GrassView {

    private static final Logger log = LoggerFactory.getLogger(CubesScene.class);

    /** The sky, as an sRGB color. Fog fades into the same color so distant terrain meets the horizon. */
    public static final Color SKY_COLOR = fromHex("#87CEEB");

    // play vars
    private static final float RAYCAST_DISTANCE  = 256F;

    /** Sections per column: the world is this many sections tall. */
    private static final int NUM_SECTIONS_Y = 4;

    private static final int MIN_RENDER_RADIUS = 2;

    private static final int MAX_RENDER_RADIUS = 16;

    // world vars

    private static final int CUBE_SIZE = 1;

    private static final int CHUNK_SIZE = 32;

    private static final float ISO_LEVEL = 0F;

    /** The terrain materials, a classpath resource; their textures are resources too. */
    private static final String TERRAIN_MATERIALS = "cubes/terrain_materials.json";

    /** The kinds of grass that grow on the materials (see {@link com.branwilliams.cubes.grass.GrassType}). */
    private static final String GRASS_TYPES = "cubes/grass_types.json";

    /** Where worlds are saved, relative to the asset directory. */
    public static final String SAVES_DIRECTORY = "cubes/saves";

    /** The world opened until there is a world list to choose from. */
    public static final String DEFAULT_WORLD = "world";

    /** Seconds between autosaves. */
    private static final double AUTOSAVE_INTERVAL = 120.0;

    /** How sharply the triplanar projections of terrain textures blend. */
    private static final float TERRAIN_BLEND_SHARPNESS = 4F;

    /** How strongly height maps decide the blend between terrain materials; 0 blends by weight alone. */
    private static final float TERRAIN_HEIGHT_BLEND_CONTRAST = TerrainMaterialFeature.DEFAULT_HEIGHT_BLEND_CONTRAST;

    /** How tall the goose stands, head included, in world units. */
    private static final float PLAYER_HEIGHT = 1F;

    /** Mouse sensitivity of both cameras, in degrees per pixel. */
    private static final float MOUSE_SENSITIVITY = 0.08F;

    /** How far around the player's feet grass is pushed aside, in world units. */
    private static final float GRASS_PUSH_RADIUS = 0.6F;

    private final DirectionalLight sun = new DirectionalLight(
            new Vector3f(-0.4F, -1F, -0.3F),
            new Vector3f(1F, 0.96F, 0.88F),
            3.5F);

    private final PointLight playerLight = new PointLight(new Vector3f(),
            new Vector3f(1F, 0.85F, 0.6F),
            3F,
            new LinearAttenuation(1F, 0.045F, 0.0075F));

    private final Environment environment = new Environment(
            new Fog(0.003F, toVector4(SKY_COLOR)),
            new PointLight[] {
                    playerLight
            },
            new DirectionalLight[] {
                    sun
            }, null);

    /** Linear radiance of the sky, used to clear the HDR buffer. */
    private final Vector3f skyRadiance = new Vector3f();

    private TextureLoader textureLoader;

    /** The free flying camera of {@link CameraMode#DEBUG}. */
    private Camera debugCamera;

    private CameraMode cameraMode = CameraMode.FOLLOW;

    private Player player;

    /** The goose. A GL resource, so it is created with the scene and reused by each world played; null if its model
     * could not be loaded. */
    private PlayerAvatar playerAvatar;

    private CollisionWorld collision;

    private RaycastResult raycast;

    private boolean wireframe;

    /** Null when the context has no tessellation (OpenGL below 4.0). */
    private TerrainDisplacementSettings displacement;

    private boolean displacementEnabled = true;

    private PlayerState playerState;

    private MarchingCubeWorld world;

    private TerrainMaterialRegistry materialRegistry;

    private TerrainTextureArrays terrainTextures;

    private Material terrainMaterial;

    private ChunkStreamer streamer;

    /** The folder name of the world to open, under the saves directory. */
    private final String worldFolderName;

    private WorldSave worldSave;

    private double secondsSinceSave;

    private int renderRadius = ChunkStreamer.DEFAULT_RENDER_RADIUS;

    private boolean bakedLightEnabled = true;

    private boolean lightDebugView;

    private WaterDebugMode waterDebugMode = WaterDebugMode.OFF;

    /** The grass of the open world, or null. */
    private GrassField grass;

    /** The kinds of grass, loaded with the terrain materials. */
    private GrassCatalog grassCatalog;

    private boolean grassEnabled = true;

    private GrassRenderPass grassRenderPass;

    /** Whether the HUD shows the controls (F1) and the debug readout (F3). */
    private boolean controlsShown;

    private boolean debugShown;

    /** Locked while a screen is open: the player (camera, edits) is frozen; the world keeps streaming. */
    private final Lockable pauseState = new Lock(true);

    private GuiScreenManager<CubesScene> guiScreenManager;

    private Engine engine;

    private Window window;

    /** The loading screen while the terrain around the player loads, or null once playing. */
    private LoadingScreen loadingScreen;

    private boolean quitToTitle;

    /** How long the water may simulate each frame: 1.5 ms, more when it falls behind and the frame has room. */
    private final WaterBudget waterBudget = new WaterBudget();

    /** How long the water simulation took last frame. */
    private long lastWaterNanos;

    private WaterSimulation waterSimulation;

    private final RippleField ripples = new RippleField();

    /** The waves the player makes: its wake and splashes. */
    private final WakeField wake = new WakeField();

    private final FarOcean farOcean = new FarOcean();

    private final SprayParticles spray = new SprayParticles();

    /** How wet the terrain around the camera is; created with the renderer (it is a GL texture). */
    private WetnessVolume wetness;

    /** Seconds since the world opened: animates the water. */
    private float time;

    private boolean underwater;

    /** The surface of the water the camera is in (world y). */
    private float surfaceHeight;

    private float cameraSkyLight = 1F;

    /** When each 2 x 2 area last rippled from a splash, keyed by GridKey of (x / 2, y, z / 2). */
    private final Map<Long, Float> splashRipples = new HashMap<>();

    /** The shortest time between splash ripples in one area, in seconds. */
    private static final float SPLASH_RIPPLE_INTERVAL = 0.5F;

    /** Columns within this many columns of the player must be ready before the loading screen closes. */
    private static final int SPAWN_RADIUS = 2;

    /**
     * Opens the default world, creating it with a random seed the first time.
     * */
    public CubesScene() {
        this(DEFAULT_WORLD);
    }

    /**
     * @param worldFolderName The world to open: its folder under the saves directory. It is created with a random
     *                        seed if it doesn't exist.
     * */
    public CubesScene(String worldFolderName) {
        super("cubes");
        this.worldFolderName = worldFolderName;
        environment.setAmbient(new Vector3f(0.12F, 0.15F, 0.2F));
        Vector3f sky = toVector3(SKY_COLOR);
        skyRadiance.set(srgbToLinear(sky.x), srgbToLinear(sky.y), srgbToLinear(sky.z));
    }

    private static float srgbToLinear(float value) {
        return (float) Math.pow(value, 2.2);
    }

    @Override
    public void init(Engine engine, Window window) throws Exception {
        super.init(engine, window);
        this.engine = engine;
        this.window = window;
        guiScreenManager = CubesMenuScene.createGuiScreenManager(this, engine, window);

        // The debug camera flies only in its own mode; the player is controlled only while the camera follows it.
        es.addSystem(new DebugCameraMoveSystem(this,
                Lockable.ofImmutable(() -> pauseState.isLocked() || cameraMode != CameraMode.DEBUG),
                this::getDebugCamera, MOUSE_SENSITIVITY, 16F, true));
        es.addSystem(new PlayerControlSystem(this, MOUSE_SENSITIVITY));
        es.addSystem(new PlayerInteractSystem(this, this::getRaycastDistance));
        es.initSystems(engine, window);

        Projection worldProjection = new Projection(window, 70, 0.01F, 1000F);
        HdrRenderContext renderContext = new HdrRenderContext(worldProjection);

        RenderPipeline<HdrRenderContext> renderPipeline = new RenderPipeline<>(renderContext);
        renderPipeline.addLast(new BeginHdrSceneRenderPass<>(() -> skyRadiance));
        renderPipeline.addLast(new EnableWireframeRenderPass<>(this::isWireframe));
        // Displacement mapping tessellates the terrain, which needs OpenGL 4.0.
        displacement = GL.getCapabilities().OpenGL40 ? TerrainDisplacementSettings.defaults(CUBE_SIZE) : null;
        if (displacement == null) {
            log.warn("OpenGL 4.0 is not available; the terrain is drawn without displacement mapping");
        }
        // Terrain sections come from the streamer; ES entities (e.g. debug meshes) and the player draw alongside them.
        // Baked light provides the terrain's ambient term, so LightingFeature leaves it out.
        RenderableSource terrainSource = this::forEachTerrainSection;
        RenderableSource playerSource = this::forEachPlayerPart;
        renderPipeline.addLast(new ModularRenderPass<>(List.of(terrainSource, EntityRenderableSource.of(this),
                playerSource),
                this::getCamera, OutputTarget.HDR,
                new LightingFeature(this::getEnvironment).ambient(false),
                new BakedLightFeature(this::getEnvironment)
                        .setEnabled(this::isBakedLightEnabled)
                        .setDebugView(this::isLightDebugView),
                new FogFeature(this::getEnvironment),
                new TerrainMaterialFeature(this::getTerrainTextures, TERRAIN_BLEND_SHARPNESS,
                        TERRAIN_HEIGHT_BLEND_CONTRAST, displacement)
                        .setDisplacementEnabled(this::isDisplacementEnabled),
                new WetnessFeature(this::getWetness, CUBE_SIZE).setTime(this::getTime)));
        // Grass is opaque too: after the terrain it grows on, before the water that refracts it.
        grassRenderPass = new GrassRenderPass(this);
        renderPipeline.addLast(grassRenderPass);
        // Water goes after the opaque terrain (it refracts it), then the view under it.
        renderPipeline.addLast(new WaterRenderPass(this));
        renderPipeline.addLast(new SprayRenderPass(this, () -> spray));
        renderPipeline.addLast(new UnderwaterRenderPass(this));
        renderPipeline.addLast(new WaterDebugRenderPass<>(this, this::getCamera));
        renderPipeline.addLast(new BrushRenderPass(this));
        renderPipeline.addLast(new RaycastResultRenderPass<>(this, this::getCamera));
        renderPipeline.addLast(new DisableWireframeRenderPass<>(this::isWireframe));
        renderPipeline.addLast(new DebugRenderPass<>(this, this::getCamera, DebugRenderPass.Layer.WORLD));
        renderPipeline.addLast(new ToneMappingRenderPass<HdrRenderContext>(
                context -> context.getSceneBuffer().getColor(), () -> 1F)
                .setOperator(ToneMappingRenderPass.Operator.ACES));
        renderPipeline.addLast(new DebugRenderPass<>(this, this::getCamera, DebugRenderPass.Layer.HUD));
        // Screens (pause, loading) go over everything.
        renderPipeline.addLast(new GuiRenderPass<>(this, this::getGuiScreenManager));
        CubesRenderer renderer = new CubesRenderer(this, renderPipeline);
        setRenderer(renderer);

        textureLoader = new TextureLoader(engine.getContext());
        materialRegistry = TerrainMaterialRegistry.loadResource(TERRAIN_MATERIALS);
        terrainTextures = new TerrainTextureArrays(materialRegistry, textureLoader,
                TerrainTextureArrays.DEFAULT_RESOLUTION);
        grassCatalog = GrassCatalog.load(GRASS_TYPES, materialRegistry);
        try {
            AvatarModel model = AvatarModel.loadResource(GooseRig.MODEL, PLAYER_HEIGHT);
            playerAvatar = new PlayerAvatar(model);
            log.info("Loaded the player model {}: {} parts, {} joints, clips {}", GooseRig.MODEL,
                    model.getParts().size(), model.getSkeleton().size(), model.getClips().keySet());
        } catch (IOException e) {
            // The world is still playable; the player just can't be seen.
            log.error("Unable to load the player model {}", GooseRig.MODEL, e);
        }
    }

    @Override
    public void play(Engine engine) {
        closeWorld();
        playerState = new PlayerState();
        terrainMaterial = createTerrainMaterial();

        Path savesDirectory = engine.getContext().getAssetDirectory().resolve(SAVES_DIRECTORY);
        try {
            worldSave = openOrCreateWorld(savesDirectory);
        } catch (IOException e) {
            throw new IllegalStateException("Unable to open the world " + worldFolderName + " in " + savesDirectory,
                    e);
        }
        WorldHeader header = worldSave.getHeader();
        GeneratorSettings settings = header.getGenerator();

        // The world reproduces its own generator from its seed and settings, whatever today's defaults are.
        TerrainGenerator generator = settings.create(header.getSeed(), materialRegistry, header.getIsoLevel());
        int grassMaterial = materialRegistry.get(settings.getString("grassMaterial")).getId();
        MarchingCubesMeshBuilder meshBuilder = new MarchingCubesMeshBuilder(NormalMode.GRADIENT);

        world = new MarchingCubeWorld(header.toProperties(), generator);
        world.setDefaultMaterial(grassMaterial);
        world.setGeneratorVersion(settings.version());
        world.setTerrainMaterial(terrainMaterial);
        world.setRaycastNormalMode(meshBuilder.getNormalMode());
        world.setLighting(new WorldLighting(world, LightingRules.from(materialRegistry, header.getIsoLevel())));
        // Worlds from before water have no sea level, and keep their dry unexplored terrain.
        if (settings.has("seaLevel")) {
            world.getColumnGenerator().setSeaLevel(settings.getInt("seaLevel"));
        }
        waterSimulation = new WaterSimulation(new WorldWaterAccess(world));
        world.setWater(waterSimulation);
        collision = new WorldCollision(world);
        time = 0F;

        RegionWorldStore store;
        try {
            store = worldSave.openStore(materialRegistry, grassMaterial, null);
        } catch (IOException e) {
            throw new IllegalStateException("Unable to open the world's regions", e);
        }
        streamer = new ChunkStreamer(world, ChunkJobs.forThisMachine(), meshBuilder, new GlSectionMeshUploader(),
                renderRadius);
        streamer.setStore(store);
        this.grass = new GrassField(world, streamer.getJobs(), grassCatalog.getPalette(),
                meshBuilder.getNormalMode());

        restorePlayer(header.getPlayer(), settings);
        quitToTitle = false;
        loadingScreen = new LoadingScreen(this, "Loading " + header.getName());
        openScreen(loadingScreen);
        secondsSinceSave = 0;
        log.info("Opened world '{}' (seed {}) from {}", header.getName(), header.getSeed(), worldSave.getFolder());
    }

    /**
     * Opens the world's folder, or creates the world there with a random seed. A world whose header can't be read is
     * moved aside, and a new one is created in its place.
     * */
    private WorldSave openOrCreateWorld(Path savesDirectory) throws IOException {
        Path folder = savesDirectory.resolve(worldFolderName);
        if (Files.isRegularFile(folder.resolve(WorldHeader.FILE_NAME))) {
            try {
                return WorldSave.open(folder);
            } catch (WorldLockedException e) {
                throw e;
            } catch (IOException e) {
                Path aside = savesDirectory.resolve(worldFolderName + ".damaged-" + System.currentTimeMillis());
                log.error("The world in {} is damaged; moving it to {} and creating a new one", folder, aside, e);
                Files.move(folder, aside);
            }
        }
        WorldHeader header = newWorldHeader(worldFolderName, WorldSave.seedFromText(null));
        Files.createDirectories(folder.resolve(WorldSave.REGIONS));
        header.writeAtomically(folder.resolve(WorldHeader.FILE_NAME));
        log.info("Created world '{}' with seed {}", worldFolderName, header.getSeed());
        return WorldSave.open(folder);
    }

    /**
     * Puts the player (and the camera behind it) and the editing settings back where they were left, or on the
     * ground for a new world. Worlds saved before the player was a goose saved the camera; the goose starts there,
     * moving up out of any terrain, and falls to the ground.
     * */
    private void restorePlayer(PlayerData saved, GeneratorSettings settings) {
        player = new Player(new PlayerBody(), new Camera(), playerAvatar);
        wake.clear();
        player.setWakeField(wake);
        cameraMode = CameraMode.FOLLOW;
        if (saved == null) {
            float ground = settings.getFloat("groundHeight");
            // Facing (64, 64) from (16, 16); the body is put on the ground once the terrain there is ready.
            player.place(new Vector3f(16, ground + 30, 16), 45F, -20F);
            player.getBody().requestPlacement();
            playerState.setSelectedMaterial(materialRegistry.get(settings.getString("rockMaterial")).getId());
        } else {
            player.place(saved.position(), saved.yaw(), saved.pitch());
            PlayerState.Tool[] tools = PlayerState.Tool.values();
            playerState.setTool(tools[Math.max(0, Math.min(tools.length - 1, saved.tool()))]);
            playerState.setEditRadius(saved.editRadius());
            playerState.setEditRate(saved.editRate());
            materialRegistry.all().stream()
                    .filter(material -> material.getName().equals(saved.selectedMaterial()))
                    .findFirst()
                    .ifPresent(material -> playerState.setSelectedMaterial(material.getId()));
        }
        // Place the camera now: the streamer loads the terrain around it.
        player.updateCamera(collision, 0F);
        debugCamera = copyOf(player.getFollowCamera().getCamera());
    }

    private static Camera copyOf(Camera camera) {
        return new Camera(new Vector3f(camera.getPosition()), camera.getYaw(), camera.getPitch());
    }

    /**
     * Switches between following the player and the free flying debug camera. The debug camera starts where the
     * follow camera is; the follow camera picks up where it left off.
     * */
    public void toggleCameraMode() {
        if (player == null) {
            return;
        }
        if (cameraMode == CameraMode.FOLLOW) {
            debugCamera = copyOf(player.getFollowCamera().getCamera());
        }
        cameraMode = cameraMode.next();
    }

    /**
     * @return The player as saved: the body's position, and the follow camera's angles.
     * */
    private PlayerData currentPlayer() {
        TerrainMaterial selected = materialRegistry.get(playerState.getSelectedMaterial());
        return new PlayerData(player.getBody().getPosition(), player.getFollowCamera().getYaw(),
                player.getFollowCamera().getPitch(), playerState.getTool().ordinal(), playerState.getEditRadius(),
                playerState.getEditRate(), selected == null ? "" : selected.getName());
    }

    /**
     * Saves every loaded column that changed, and the header with the player. Writing happens on the IO thread.
     * */
    public void saveWorld() {
        if (worldSave == null || streamer == null) {
            return;
        }
        int columns = streamer.saveAll();
        WorldHeader header = worldSave.getHeader();
        header.setPlayer(currentPlayer());
        header.setIsoLevel(world.getIsoLevel());
        header.setLastPlayed(System.currentTimeMillis());
        try {
            worldSave.writeHeader();
            log.info("Saved world '{}': {} columns", header.getName(), columns);
        } catch (IOException e) {
            log.error("Unable to save the world's header", e);
        }
        secondsSinceSave = 0;
    }

    /**
     * Stops streaming, saves everything that changed, waits for the writes to finish, and releases the world.
     * */
    private void closeWorld() {
        if (streamer != null) {
            streamer.shutdown();
            streamer = null;
        }
        if (grass != null) {
            // After the workers stopped: nothing comes back for it.
            grass.destroy();
            grass = null;
        }
        if (worldSave != null) {
            WorldHeader header = worldSave.getHeader();
            if (player != null && playerState != null) {
                header.setPlayer(currentPlayer());
            }
            if (world != null) {
                header.setIsoLevel(world.getIsoLevel());
            }
            try {
                worldSave.close();
                log.info("Closed world '{}'", header.getName());
            } catch (IOException e) {
                log.error("Unable to finish saving the world", e);
            }
            worldSave = null;
        }
    }

    /**
     * Visits the terrain sections to draw: the render source for the terrain.
     * */
    private void forEachTerrainSection(Consumer<? super Renderable> visitor) {
        if (world != null) {
            world.forEachDrawableSection(visitor);
        }
    }

    /**
     * The terrain's surface comes from its materials (see {@link TerrainMaterialFeature}); this material only picks
     * the shading model. The Blinn-Phong values are set so P can switch between the models.
     * */
    private Material createTerrainMaterial() {
        return Material.builder(ShadingModels.PBR)
                .constant(SurfaceInputs.SPECULAR, new Vector3f(0.05F))
                .constant(SurfaceInputs.SHININESS, 16F)
                .build();
    }

    @Override
    public void destroy() {
        super.destroy();
        if (guiScreenManager != null) {
            guiScreenManager.setGuiScreen(null);
        }
        closeWorld();
        if (terrainTextures != null) {
            terrainTextures.destroy();
        }
        if (wetness != null) {
            wetness.destroy();
            wetness = null;
        }
        if (playerAvatar != null) {
            playerAvatar.destroy();
            playerAvatar = null;
        }
    }

    @Override
    public void pause(Engine engine) {

    }

    @Override
    public void update(Engine engine, double deltaTime) {
        super.update(engine, deltaTime);
        if (quitToTitle) {
            // Destroying this scene saves the world.
            engine.setScene(new CubesMenuScene());
            return;
        }
        time += (float) deltaTime;
        // Pause means pause: the water waits too (its shaders keep animating on their own clock).
        if (!isPaused()) {
            int refresh = engine.getWindow().getRefreshRate();
            long target = 1_000_000_000L / (refresh > 0 ? refresh : 60);
            long budget = waterBudget.update(target, (long) (deltaTime * 1e9), engine.getLastFrameWorkNanos(),
                    lastWaterNanos, waterSimulation.isBehind());
            long start = System.nanoTime();
            waterSimulation.update(deltaTime, budget);
            lastWaterNanos = System.nanoTime() - start;
            spray.update(world, waterSimulation, deltaTime);
        }
        // The player holds still while a screen (pause, loading) is open.
        player.update(collision, (float) deltaTime, !isPaused());
        if (cameraMode == CameraMode.FOLLOW) {
            player.updateCamera(collision, (float) deltaTime);
        }
        Camera camera = getCamera();
        streamer.update(camera.getPosition(), camera.getFacingDirection());
        grass.update(camera.getPosition());
        farOcean.update(world, camera.getPosition(), renderRadius, deltaTime);
        if (wetness == null) {
            wetness = new WetnessVolume();
        }
        wetness.update(world, camera.getPosition(), deltaTime);
        updateWaterView();
        playerLight.setPosition(camera.getPosition());
        guiScreenManager.update();
        if (loadingScreen != null) {
            updateLoading();
        }
        secondsSinceSave += deltaTime;
        if (secondsSinceSave >= AUTOSAVE_INTERVAL) {
            saveWorld();
        }
    }

    @Override
    public void keyPress(Window window, int key, int scancode, int mods) {
        // Whether a screen was open before this key reached it: Escape that closes the pause screen mustn't also
        // open it again, and typing into a screen mustn't toggle anything in the game.
        boolean screenOpen = guiScreenManager != null && guiScreenManager.hasGuiScreen();
        super.keyPress(window, key, scancode, mods);
        if (screenOpen) {
            return;
        }
        if (key == GLFW_KEY_R) {
            wireframe = !wireframe;
        }

        if (key == GLFW_KEY_F) {
            toggleCameraMode();
        }

        if (key == GLFW_KEY_P && terrainMaterial != null) {
            ShadingModel next = terrainMaterial.getShadingModel() == ShadingModels.PBR
                    ? ShadingModels.BLINN_PHONG : ShadingModels.PBR;
            terrainMaterial.setShadingModel(next);
        }

        if (key == GLFW_KEY_G) {
            displacementEnabled = !displacementEnabled;
        }

        if (key == GLFW_KEY_F5) {
            saveWorld();
        }

        if (key == GLFW_KEY_L) {
            bakedLightEnabled = !bakedLightEnabled;
        }

        if (key == GLFW_KEY_V) {
            lightDebugView = !lightDebugView;
        }

        if (key == GLFW_KEY_B) {
            waterDebugMode = waterDebugMode.next();
        }

        if (key == GLFW_KEY_H) {
            grassEnabled = !grassEnabled;
        }

        if (key == GLFW_KEY_F1) {
            controlsShown = !controlsShown;
        }

        if (key == GLFW_KEY_F3) {
            debugShown = !debugShown;
        }

        if ((key == GLFW_KEY_LEFT_BRACKET || key == GLFW_KEY_RIGHT_BRACKET) && streamer != null) {
            int step = key == GLFW_KEY_RIGHT_BRACKET ? 1 : -1;
            renderRadius = Math.max(MIN_RENDER_RADIUS, Math.min(MAX_RENDER_RADIUS, renderRadius + step));
            streamer.setRenderRadius(renderRadius);
        }

        if (key == GLFW_KEY_ESCAPE) {
            pauseGame();
        }
    }

    // --- Screens

    /**
     * Opens a screen over the game, freezing the player and freeing the cursor.
     * */
    private void openScreen(GuiScreen<CubesScene> screen) {
        guiScreenManager.setGuiScreen(screen);
        pauseState.setLocked(true);
        window.showCursor();
        window.centerCursor();
    }

    /**
     * Opens the pause screen.
     * */
    public void pauseGame() {
        openScreen(new PauseScreen(this));
    }

    /**
     * Closes any screen and gives the player control again.
     * */
    public void resume() {
        guiScreenManager.setGuiScreen(null);
        loadingScreen = null;
        pauseState.setLocked(false);
        window.disableCursor();
    }

    /**
     * Leaves for the main menu at the next update. The world is saved as this scene is destroyed.
     * */
    public void quitToTitle() {
        quitToTitle = true;
    }

    /**
     * @return True while a screen is open over the game, so the player can't act.
     * */
    public boolean isPaused() {
        return guiScreenManager != null && guiScreenManager.hasGuiScreen();
    }

    /**
     * Shows how much of the terrain around the player is ready, and starts play once it all is.
     * */
    private void updateLoading() {
        // Around the player, who must have terrain under it to play.
        Vector3f position = player.getBody().getPosition();
        int cx = world.toColumnX(position.x);
        int cz = world.toColumnZ(position.z);
        int total = (2 * SPAWN_RADIUS + 1) * (2 * SPAWN_RADIUS + 1);
        int ready = streamer.countReadyAround(cx, cz, SPAWN_RADIUS);
        loadingScreen.setProgress("Building terrain " + ready + " / " + total);
        if (ready >= total) {
            resume();
        }
    }

    public GuiScreenManager<CubesScene> getGuiScreenManager() {
        return guiScreenManager;
    }

    /**
     * @return The header of a new world with this scene's grid and today's generator settings.
     * */
    public static WorldHeader newWorldHeader(String name, long seed) {
        long now = System.currentTimeMillis();
        return new WorldHeader(name, now, now, seed, GeneratorSettings.defaults(), ISO_LEVEL, CUBE_SIZE, CHUNK_SIZE,
                NUM_SECTIONS_Y);
    }

    public String getShadingModelName() {
        return terrainMaterial == null ? "-" : terrainMaterial.getShadingModel().id();
    }

    public boolean isDisplacementEnabled() {
        return displacementEnabled;
    }

    public String getDisplacementStatus() {
        if (displacement == null) {
            return "unsupported (needs OpenGL 4.0)";
        }
        return displacementEnabled ? "on" : "off";
    }

    /**
     * @return How far edits reach: never past the loaded columns.
     * */
    public float getRaycastDistance() {
        return Math.min(RAYCAST_DISTANCE, renderRadius * CHUNK_SIZE * CUBE_SIZE);
    }

    /**
     * Notices the camera entering or leaving the water (with a ripple where it crossed), reads the light where the
     * camera is, and makes ripples where falling water lands.
     * */
    private void updateWaterView() {
        Vector3f position = getCamera().getPosition();
        int gx = world.toNearestGrid(position.x), gy = world.toNearestGrid(position.y);
        int gz = world.toNearestGrid(position.z);
        float fill = world.getWaterFraction(gx, gy, gz);
        boolean nowUnderwater = fill >= 1F || (fill > 0F && position.y < gy * world.getCubeSize() - 0.5F + fill);
        if (nowUnderwater != underwater) {
            addRipple(position.x, position.y, position.z, 1F);
            underwater = nowUnderwater;
        }
        if (underwater) {
            // Up through the water to its surface.
            int top = gy;
            while (top < gy + 256 && world.getWater(gx, top + 1, gz) > 0 && world.isWaterOpen(gx, top + 1, gz)) {
                top++;
            }
            surfaceHeight = (top - 0.5F + world.getWaterFraction(gx, top, gz)) * world.getCubeSize();
        }
        int light = world.getLight(gx, gy, gz);
        cameraSkyLight = !bakedLightEnabled || light < 0 ? 1F
                : (float) Math.pow(0.8, 15 - com.branwilliams.bundi.engine.util.PackedLight.sky(light));

        rippleSplashes();
    }

    /**
     * Makes ripples where falling water lands: at most one per 2 x 2 area every half second, so a steady stream makes
     * a steady ring, stronger the more water lands.
     * */
    private void rippleSplashes() {
        float cube = world.getCubeSize();
        for (int i = 0; i < waterSimulation.getSplashCount(); i++) {
            long splash = waterSimulation.getSplashKey(i);
            int x = GridKey.x(splash), y = GridKey.y(splash), z = GridKey.z(splash);
            long area = GridKey.pack(Math.floorDiv(x, 2), y, Math.floorDiv(z, 2));
            Float last = splashRipples.get(area);
            if (last != null && time - last < SPLASH_RIPPLE_INTERVAL) {
                continue;
            }
            splashRipples.put(area, time);
            float surface = (y - 0.5F + world.getWaterFraction(x, y, z)) * cube;
            float strength = 0.2F + 0.6F * Math.min(1F,
                    waterSimulation.getSplashFlow(i) / (float) TerrainChunkData.WATER_FULL);
            addRipple(x * cube, surface, z * cube, strength);
        }
        if (splashRipples.size() > 256) {
            splashRipples.values().removeIf(last -> time - last > SPLASH_RIPPLE_INTERVAL);
        }
    }

    /**
     * Starts a ripple on the water at a world position, on the surface at that height.
     * */
    public void addRipple(float x, float y, float z, float strength) {
        ripples.add(x, y, z, time, strength);
    }

    @Override
    public Vector3f getSkyRadiance() {
        return skyRadiance;
    }

    @Override
    public float getFogDensity() {
        return environment.getFog() == null ? 0F : environment.getFog().getDensity();
    }

    @Override
    public float getTime() {
        return time;
    }

    @Override
    public float getSurfaceHeight() {
        return surfaceHeight;
    }

    public WetnessVolume getWetness() {
        return wetness;
    }

    @Override
    public FarOcean getFarOcean() {
        return farOcean;
    }

    @Override
    public RippleField getRipples() {
        return ripples;
    }

    @Override
    public WakeField getWake() {
        return wake;
    }

    /**
     * Water is displaced along with the terrain: G toggles both.
     * */
    @Override
    public boolean isWaterDisplaced() {
        return displacementEnabled;
    }

    @Override
    public boolean isUnderwater() {
        return underwater;
    }

    @Override
    public float getCameraSkyLight() {
        return cameraSkyLight;
    }

    public WaterSimulation getWaterSimulation() {
        return waterSimulation;
    }

    @Override
    public boolean isBakedLightEnabled() {
        return bakedLightEnabled;
    }

    @Override
    public GrassField getGrass() {
        return grass;
    }

    @Override
    public GrassCatalog getGrassCatalog() {
        return grassCatalog;
    }

    @Override
    public boolean isGrassEnabled() {
        return grassEnabled;
    }

    /**
     * @return The grass pass, for its statistics.
     * */
    public GrassRenderPass getGrassRenderPass() {
        return grassRenderPass;
    }

    @Override
    public boolean getGrassInteractor(Vector4f dest) {
        if (player == null) {
            return false;
        }
        PlayerBody body = player.getBody();
        Vector3f position = body.getPosition();
        dest.set(position.x, position.y - body.getSettings().radius, position.z, GRASS_PUSH_RADIUS);
        return true;
    }

    public boolean isControlsShown() {
        return controlsShown;
    }

    public boolean isDebugShown() {
        return debugShown;
    }

    public WaterBudget getWaterBudget() {
        return waterBudget;
    }

    public WaterDebugMode getWaterDebugMode() {
        return waterDebugMode;
    }

    @Override
    public boolean isLightDebugView() {
        return lightDebugView;
    }

    public ChunkStreamer getStreamer() {
        return streamer;
    }

    /**
     * @return The open world's save, or null.
     * */
    public WorldSave getWorldSave() {
        return worldSave;
    }

    @Override
    public boolean destroyUponReplacement() {
        // Releases GL resources, worker threads and the IO thread, and finishes saving.
        return true;
    }

    public DirectionalLight getSun() {
        return sun;
    }

    /**
     * @return The camera the world is seen through: behind the player, or the debug camera.
     * */
    public Camera getCamera() {
        if (cameraMode == CameraMode.DEBUG || player == null) {
            return debugCamera;
        }
        return player.getFollowCamera().getCamera();
    }

    public Camera getDebugCamera() {
        return debugCamera;
    }

    public CameraMode getCameraMode() {
        return cameraMode;
    }

    /**
     * @return The player, or null before a world is played.
     * */
    public Player getPlayer() {
        return player;
    }

    /**
     * Visits the parts of the player's model: the render source for the player.
     * */
    private void forEachPlayerPart(Consumer<? super Renderable> visitor) {
        if (player != null && playerAvatar != null) {
            playerAvatar.forEach(visitor);
        }
    }

    public boolean isWireframe() {
        return wireframe;
    }

    public MarchingCubeWorld getWorld() {
        return world;
    }

    public TerrainMaterialRegistry getMaterialRegistry() {
        return materialRegistry;
    }

    @Override
    public TerrainTextureArrays getTerrainTextures() {
        return terrainTextures;
    }

    public RaycastResult getRaycast() {
        return raycast;
    }

    public void setRaycast(RaycastResult raycast) {
        this.raycast = raycast;
    }

    @Override
    public Environment getEnvironment() {
        return environment;
    }

    @Override
    public PointLight getPlayerLight() {
        return playerLight;
    }

    public PlayerState getPlayerState() {
        return playerState;
    }

    public void setPlayerState(PlayerState playerState) {
        this.playerState = playerState;
    }
}
