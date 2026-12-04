package com.branwilliams.cubes.player;

import java.util.List;

/**
 * The names the goose model uses for its clips and leg joints. Renaming them in the model means renaming them here.
 */
public final class GooseRig {

    private GooseRig() {}

    /** The model, a classpath resource. */
    public static final String MODEL = "cubes/models/Goose.glb";

    public static final String WALK = "Goose_Walk";

    public static final String RUN = "Goose_Run";

    public static final String SWIM = "Goose_Swim";

    /** Swimming with the run button held. */
    public static final String SWIM_FAST = "Goose_SwimFast";

    /** One jump: a crouch, the takeoff, the flight and the landing. */
    public static final String JUMP = "Goose_Jump";

    /**
     * A leg: the hip joint's bone runs down to the ankle (the goose's visible leg, which stretches by scaling), and
     * the ankle's bone runs along the foot to the toe.
     */
    public record Leg(String hip, String ankle, String toe) {}

    public static final List<Leg> LEGS = List.of(
            new Leg("joint1", "joint2", "joint3"),
            new Leg("joint16", "joint17", "joint18"));
}
