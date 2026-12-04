package com.branwilliams.cubes.player.model;

import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The joints of a skin: their hierarchy, rest transforms and inverse bind matrices.
 * <br/><br/>
 * Joint transforms are evaluated in the model file's scene space (for a glTF, what the skinned vertices come out in):
 * root joints include the transforms of the nodes above them, such as an armature's rotation and scale.
 */
public final class Skeleton {

    private final String[] names;

    /** The parent joint of each joint, or -1. */
    private final int[] parents;

    /** For root joints: the scene-space transform of the nodes above them. Null for other joints. */
    private final Matrix4f[] rootParents;

    private final Pose rest;

    private final Matrix4f[] inverseBind;

    /** The joints, parents before children. */
    private final int[] order;

    private final Matrix4f local = new Matrix4f();

    public Skeleton(String[] names, int[] parents, Matrix4f[] rootParents, Pose rest, Matrix4f[] inverseBind) {
        this.names = names;
        this.parents = parents;
        this.rootParents = rootParents;
        this.rest = rest;
        this.inverseBind = inverseBind;
        this.order = sortParentsFirst(parents);
    }

    private static int[] sortParentsFirst(int[] parents) {
        int[] order = new int[parents.length];
        boolean[] placed = new boolean[parents.length];
        int count = 0;
        while (count < parents.length) {
            int before = count;
            for (int i = 0; i < parents.length; i++) {
                if (!placed[i] && (parents[i] < 0 || placed[parents[i]])) {
                    placed[i] = true;
                    order[count++] = i;
                }
            }
            if (count == before) {
                throw new IllegalArgumentException("The joint hierarchy has a cycle");
            }
        }
        return order;
    }

    /**
     * Evaluates a pose.
     *
     * @param globals Receives each joint's scene-space transform.
     * */
    public void computeGlobals(Pose pose, Matrix4f[] globals) {
        for (int i : order) {
            local.translationRotateScale(pose.translations[i], pose.rotations[i], pose.scales[i]);
            Matrix4f parent = parents[i] >= 0 ? globals[parents[i]] : rootParents[i];
            globals[i].set(parent).mul(local);
        }
    }

    /**
     * @return True if {@code joint} is {@code ancestor} or below it.
     * */
    public boolean isInSubtree(int joint, int ancestor) {
        for (int j = joint; j >= 0; j = parents[j]) {
            if (j == ancestor) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return The joint's index, or -1.
     * */
    public int indexOf(String name) {
        return Arrays.asList(names).indexOf(name);
    }

    public int size() {
        return names.length;
    }

    public String getName(int joint) {
        return names[joint];
    }

    public int getParent(int joint) {
        return parents[joint];
    }

    /**
     * @return For a root joint, the scene-space transform of the nodes above it (its local transform is relative to
     * this); null for other joints.
     * */
    public Matrix4f getRootParent(int joint) {
        return rootParents[joint];
    }

    public Pose getRestPose() {
        return rest;
    }

    public Matrix4f getInverseBind(int joint) {
        return inverseBind[joint];
    }

    /**
     * @return Matrices to hold {@link #computeGlobals} results.
     * */
    public Matrix4f[] newMatrices() {
        Matrix4f[] matrices = new Matrix4f[size()];
        for (int i = 0; i < matrices.length; i++) {
            matrices[i] = new Matrix4f();
        }
        return matrices;
    }

    public List<Integer> getChildren(int joint) {
        List<Integer> children = new ArrayList<>();
        for (int i = 0; i < parents.length; i++) {
            if (parents[i] == joint) {
                children.add(i);
            }
        }
        return children;
    }
}
