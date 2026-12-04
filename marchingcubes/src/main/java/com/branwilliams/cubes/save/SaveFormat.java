package com.branwilliams.cubes.save;

/**
 * Constants of the save format: file magics, record tags and versions.
 * <br/><br/>
 * Every file is a header (magic, format version, flags) followed by tagged records (tag, payload length, payload).
 * Readers skip tags they don't know, so data can be added without breaking older readers. The first field of every
 * payload is a {@code u8} record version, raised when the meaning of a record changes. Values are big-endian, as
 * {@link java.io.DataOutputStream} writes them; strings use {@code writeUTF}.
 */
public final class SaveFormat {

    /** The version of the file framing (header and records). */
    public static final int FORMAT_VERSION = 1;

    public static final String WORLD_MAGIC = "MCWD";

    public static final String REGION_MAGIC = "MCRG";

    // world.dat
    public static final String META = "META";

    public static final String SEED = "SEED";

    public static final String GENERATOR = "GENR";

    public static final String GRID = "GRID";

    public static final String MATERIALS = "MATS";

    public static final String PLAYER = "PLYR";

    // Column payloads
    public static final String COLUMN_HEADER = "COLH";

    public static final String SECTION = "SECT";

    public static final String WATER = "WATR";

    /** Springs: water sources refilled every tick. */
    public static final String SPRINGS = "SRCS";

    /** Region files hold this many columns along X and Z. */
    public static final int REGION_SIZE = 32;

    public static final int REGION_SHIFT = 5;

    public static final int SECTOR_SIZE = 4096;

    public static final int COMPRESSION_NONE = 0;

    public static final int COMPRESSION_DEFLATE = 1;

    private SaveFormat() {}

    /**
     * @return A tag or magic as 4 ASCII bytes.
     * */
    static byte[] tagBytes(String tag) {
        if (tag.length() != 4) {
            throw new IllegalArgumentException("Tags are 4 ASCII characters: " + tag);
        }
        byte[] bytes = new byte[4];
        for (int i = 0; i < 4; i++) {
            char c = tag.charAt(i);
            if (c > 127) {
                throw new IllegalArgumentException("Tags are ASCII: " + tag);
            }
            bytes[i] = (byte) c;
        }
        return bytes;
    }

    static String tagString(byte[] bytes) {
        char[] chars = new char[4];
        for (int i = 0; i < 4; i++) {
            chars[i] = (char) (bytes[i] & 0x7F);
        }
        return new String(chars);
    }
}
