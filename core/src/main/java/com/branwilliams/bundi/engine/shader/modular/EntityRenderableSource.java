package com.branwilliams.bundi.engine.shader.modular;

import com.branwilliams.bundi.engine.core.Scene;
import com.branwilliams.bundi.engine.ecs.EntitySystemManager;
import com.branwilliams.bundi.engine.ecs.IComponentMatcher;
import com.branwilliams.bundi.engine.ecs.IEntity;
import com.branwilliams.bundi.engine.material.Material;
import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.shader.Transformable;
import com.branwilliams.bundi.engine.shape.AABB3f;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * Draws the entities of an {@link EntitySystemManager} that have a {@link Transformable}, a {@link Mesh} and a
 * {@link Material}. Entities that also have an {@link AABB3f} are frustum culled by it.
 * <br/><br/>
 * Each entity is adapted to a {@link Renderable} by a small object that is cached while the entity exists. The
 * adapter reads the entity's components on every call, so replacing a component takes effect immediately.
 */
public class EntityRenderableSource implements RenderableSource {

    private final EntitySystemManager es;

    private final IComponentMatcher matcher;

    private final Map<IEntity, EntityRenderable> adapters = new WeakHashMap<>();

    public EntityRenderableSource(EntitySystemManager es) {
        this.es = es;
        this.matcher = es.matcher(Transformable.class, Mesh.class, Material.class);
    }

    /**
     * @return A source over the scene's entities: what a {@link ModularRenderPass} draws by default.
     * */
    public static EntityRenderableSource of(Scene scene) {
        return new EntityRenderableSource(scene.getEs());
    }

    @Override
    public void forEach(Consumer<? super Renderable> visitor) {
        for (IEntity entity : es.getEntities(matcher)) {
            visitor.accept(adapters.computeIfAbsent(entity, EntityRenderable::new));
        }
    }

    private record EntityRenderable(IEntity entity) implements Renderable {

        @Override
        public Transformable getTransform() {
            return entity.getComponent(Transformable.class);
        }

        @Override
        public Mesh getMesh() {
            return entity.getComponent(Mesh.class);
        }

        @Override
        public Material getMaterial() {
            return entity.getComponent(Material.class);
        }

        @Override
        public AABB3f getBounds() {
            return entity.getComponent(AABB3f.class);
        }

        // Identity semantics: two adapters are equal only if they are the same object (records default to
        // component equality, and entities may define equals by name).
        @Override
        public boolean equals(Object o) {
            return this == o;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }
    }
}
