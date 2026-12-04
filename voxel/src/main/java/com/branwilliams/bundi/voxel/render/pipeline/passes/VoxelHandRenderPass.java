package com.branwilliams.bundi.voxel.render.pipeline.passes;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.mesh.MeshRenderer;
import com.branwilliams.bundi.engine.shader.*;
import com.branwilliams.bundi.engine.shader.dynamic.DynamicShaderProgram;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.bundi.voxel.scene.VoxelPlayGameScene;
import com.branwilliams.bundi.voxel.inventory.Item;
import com.branwilliams.bundi.voxel.inventory.VoxelItem;
import com.branwilliams.bundi.voxel.render.pipeline.VoxelRenderContext;
import com.branwilliams.bundi.voxel.voxels.Voxel;
import com.branwilliams.bundi.voxel.voxels.Voxels;
import org.joml.Vector3f;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;

/**
 * @author Brandon
 * @since August 10, 2019
 */
public class VoxelHandRenderPass extends RenderPass<VoxelRenderContext> {

//    private final Camera staticCamera = new Camera();

    private final Transformable transformable = new Transformation();

    private final VoxelPlayGameScene scene;

    private DynamicShaderProgram shaderProgram;

//    private ModularShaderProgram shaderProgram;
//
//    private Environment environment = new Environment(new Fog(0.025F),
//            new PointLight[]{}, new DirectionalLight[] {
//            new DirectionalLight(
//                    new Vector3f(-0.2F, -1.0F, -0.3F),// direction
//                    new Vector3f(0.2F),                     // ambient
//                    new Vector3f(0.4F),                     // diffuse
//                    new Vector3f(0.5F))                     // specular
//    }, new SpotLight[]{});


    private Mesh cubeMesh;

    private Voxel currentVoxel = Voxels.dirt;

    public VoxelHandRenderPass(VoxelPlayGameScene scene) {
        this.scene = scene;
    }

    @Override
    public void init(VoxelRenderContext renderContext, Engine engine, Window window) throws InitializationException {
        try {
//            EnvironmentShaderModule environmentShaderModule = new EnvironmentShaderModule(() -> environment,
//                    VertexFormat.POSITION_UV_NORMAL, MaterialFormat.DIFFUSE_SAMPLER2D);
//            shaderProgram = new ModularShaderProgram(VertexFormat.POSITION_UV_NORMAL, MaterialFormat.DIFFUSE_SAMPLER2D,
//                    Collections.singletonList(environmentShaderModule));
            shaderProgram = new DynamicShaderProgram(VertexFormat.POSITION_UV);
        } catch (ShaderInitializationException | ShaderUniformException e) {
            e.printStackTrace();
        }

        transformable.rotateFromEuler(0F, 0, 0.1F);

        float minX = -0.25F;
        float maxX = 0.25F;

        float minY = -0.25F;
        float maxY = 0.25F;

        float minZ = -0.25F;
        float maxZ = 0.25F;
        cubeMesh = scene.getVoxelMeshBuilder().buildVoxelMesh(currentVoxel, minX, maxX, minY, maxY, minZ, maxZ);
    }

    @Override
    public void render(VoxelRenderContext renderContext, Engine engine, Window window, double deltaTime) {
        Vector3f handPos = new Vector3f(0.6F, -0.55F, -0.75F); // 0.6F, -0.55F, 0.5F for ModularShaderProgram
        Item heldItem = scene.getPlayerState().getInventory().getHeldItem();

        if (heldItem instanceof VoxelItem) {
            glDisable(GL_DEPTH_TEST);
            glDepthMask(false);

            Voxel voxel = ((VoxelItem) heldItem).getVoxel();
            shaderProgram.bind();
//            shaderProgram.update(renderContext.getProjection(), staticCamera);
            shaderProgram.setProjectionMatrix(renderContext.getProjection());
            shaderProgram.setModelMatrix(transformable.position(handPos));


            updateCubeMesh(voxel);
            MeshRenderer.render(cubeMesh, scene.getTexturePack().getMaterial());

            ShaderProgram.unbind();
            glActiveTexture(GL_TEXTURE0);

            glEnable(GL_DEPTH_TEST);
            glDepthMask(true);
        }
    }

    private void updateCubeMesh(Voxel voxel) {
        if (currentVoxel == voxel) {
            return;
        }
        currentVoxel = voxel;

        float minX = -0.25F;
        float maxX = 0.25F;

        float minY = -0.25F;
        float maxY = 0.25F;

        float minZ = -0.25F;
        float maxZ = 0.25F;

        scene.getVoxelMeshBuilder().rebuildVoxelMesh(currentVoxel, minX, maxX, minY, maxY, minZ, maxZ, cubeMesh);
    }

    @Override
    public void destroy() {
        super.destroy();
        this.shaderProgram.destroy();
        this.cubeMesh.destroy();
    }
}
