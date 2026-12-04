package com.branwilliams.cubes.save;

import java.io.IOException;

/**
 * A world is already open, by this process or another one.
 */
public class WorldLockedException extends IOException {

    public WorldLockedException(String message) {
        super(message);
    }
}
