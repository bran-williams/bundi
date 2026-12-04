package com.branwilliams.bundi.voxel.system.player;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.ecs.AbstractSystem;
import com.branwilliams.bundi.engine.ecs.EntitySystemManager;
import com.branwilliams.bundi.engine.ecs.IEntity;
import com.branwilliams.bundi.engine.ecs.matchers.ClassComponentMatcher;
import com.branwilliams.bundi.engine.shader.Transformable;
import com.branwilliams.bundi.voxel.components.MovementComponent;
import com.branwilliams.bundi.voxel.math.AABB;
import com.branwilliams.bundi.voxel.scene.VoxelPlayGameScene;
import com.branwilliams.bundi.voxel.components.PlayerState;
import com.branwilliams.bundi.voxel.system.world.PhysicsSystem;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * @author Brandon
 * @since August 12, 2019
 */
public class PlayerCollisionSystem extends AbstractSystem {

    private Logger log = LoggerFactory.getLogger(getClass());

    private final VoxelPlayGameScene scene;

    public PlayerCollisionSystem(VoxelPlayGameScene scene) {
        super(new ClassComponentMatcher(Transformable.class, MovementComponent.class, PlayerState.class));
        this.scene = scene;
        this.scene.getEventManager().subscribe(PhysicsSystem.EntityMoveEvent.class, this::onEntityMove);
    }

    @Override
    public void init(Engine engine, EntitySystemManager entitySystemManager, Window window) {
    }

    @Override
    public void update(Engine engine, EntitySystemManager entitySystemManager, double deltaTime) {

    }

    @Override
    public void fixedUpdate(Engine engine, EntitySystemManager entitySystemManager, double deltaTime) {
        for (IEntity entity : entitySystemManager.getEntities(this)) {
            Transformable transformable = entity.getComponent(Transformable.class);
            PlayerState playerState = entity.getComponent(PlayerState.class);
            playerState.updateBoundingBox(transformable);
        }
    }

    protected void onEntityMove(PhysicsSystem.EntityMoveEvent event) {
        if (this.getMatcher().matches(event.getEntity())) {
            // TODO update velocity/acceleration based on collision
            MovementComponent movementComponent = event.getEntity().getComponent(MovementComponent.class);
            PlayerState playerState = event.getEntity().getComponent(PlayerState.class);
            if (playerState.isNoClip()) {
                return;
            }

            AABB playerAABB = playerState.getBoundingBox();

            List<AABB> voxels = scene.getVoxelWorld().getVoxelsWithinAABB(playerAABB.expand(event.getMovement()),
                    (v) -> !v.isAir() && v.isCollideable());

            Vector3f collidedMovement = event.getMovement();
            Vector3f originalMovement = new Vector3f(event.getMovement());


            // move in the y direction
            for (AABB aabb : voxels) {
                collidedMovement.y = aabb.clipYCollide(playerAABB, collidedMovement.y);
            }
            playerAABB.move(0.0F, collidedMovement.y, 0.0F);
            boolean hasCollidedWithGround = originalMovement.y != collidedMovement.y;


            // player touches the ground!
            if (collidedMovement.y < 0 && hasCollidedWithGround && !playerState.isOnGround()) {
                collidedMovement.y = 0F;
                playerState.setOnGround(true);
                movementComponent.getVelocity().y = 0;
                movementComponent.getAcceleration().y = 0;
            }

            if (originalMovement.y < 0 && collidedMovement.y == 0 && playerState.isOnGround()) {
                movementComponent.getVelocity().y = 0;
            }

//            else if (collidedMovement.y < 0 && playerState.isOnGround()) {
//                playerState.setOnGround(false);
//            }

            // move in the x direction
            for (AABB aabb : voxels) {
                collidedMovement.x = aabb.clipXCollide(playerAABB, collidedMovement.x);
            }
            playerAABB.move(collidedMovement.x, 0.0F, 0.0F);
            if (originalMovement.x != collidedMovement.x) {
                collidedMovement.x = 0F;
            }

            // move in the z direction
            for (AABB aabb : voxels) {
                collidedMovement.z = aabb.clipZCollide(playerAABB, collidedMovement.z);
            }
            playerAABB.move(0.0F, 0.0F, collidedMovement.z);
            if (originalMovement.z != collidedMovement.z) {
                collidedMovement.z = 0F;
            }
        }
    }

    // Stolen step logic from Minecraft!

//    protected Vec3d adjustMovementForSneaking(Vec3d movement, MovementType type) {
//        if (!this.abilities.flying && (type == MovementType.SELF || type == MovementType.PLAYER) && this.clipAtLedge() && this.method_30263()) {
//            double d = movement.x;
//            double e = movement.z;
//            double f = 0.05;
//            while (d != 0.0 && this.world.isSpaceEmpty(this, this.getBoundingBox().offset(d, -this.stepHeight, 0.0))) {
//                if (d < 0.05 && d >= -0.05) {
//                    d = 0.0;
//                    continue;
//                }
//                if (d > 0.0) {
//                    d -= 0.05;
//                    continue;
//                }
//                d += 0.05;
//            }
//            while (e != 0.0 && this.world.isSpaceEmpty(this, this.getBoundingBox().offset(0.0, -this.stepHeight, e))) {
//                if (e < 0.05 && e >= -0.05) {
//                    e = 0.0;
//                    continue;
//                }
//                if (e > 0.0) {
//                    e -= 0.05;
//                    continue;
//                }
//                e += 0.05;
//            }
//            while (d != 0.0 && e != 0.0 && this.world.isSpaceEmpty(this, this.getBoundingBox().offset(d, -this.stepHeight, e))) {
//                d = d < 0.05 && d >= -0.05 ? 0.0 : (d > 0.0 ? (d -= 0.05) : (d += 0.05));
//                if (e < 0.05 && e >= -0.05) {
//                    e = 0.0;
//                    continue;
//                }
//                if (e > 0.0) {
//                    e -= 0.05;
//                    continue;
//                }
//                e += 0.05;
//            }
//            movement = new Vec3d(d, movement.y, e);
//        }
//        return movement;
//    }
//
//    default public boolean isSpaceEmpty(@Nullable Entity entity, Box box) {
//        for (VoxelShape voxelShape : this.getBlockCollisions(entity, box)) {
//            if (voxelShape.isEmpty()) continue;
//            return false;
//        }
//        if (!this.getEntityCollisions(entity, box).isEmpty()) {
//            return false;
//        }
//        if (entity != null) {
//            VoxelShape voxelShape2 = this.getWorldBorderCollisions(entity, box);
//            return voxelShape2 == null || !VoxelShapes.matchesAnywhere(voxelShape2, VoxelShapes.cuboid(box), BooleanBiFunction.AND);
//        }
//        return true;
//    }
//
//
//    private boolean method_30263() {
//        return this.onGround || this.fallDistance < this.stepHeight && !this.world.isSpaceEmpty(this, this.getBoundingBox().offset(0.0, this.fallDistance - this.stepHeight, 0.0));
//    }
}
