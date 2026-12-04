package com.branwilliams.cubes.save;

import java.io.IOException;

/**
 * Saved data that can't be read: a bad magic, an unsupported version, a missing required record, or a truncated or
 * malformed payload.
 */
public class SaveFormatException extends IOException {

    public SaveFormatException(String message) {
        super(message);
    }

    public SaveFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}
