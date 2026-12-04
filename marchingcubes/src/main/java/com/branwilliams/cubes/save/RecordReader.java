package com.branwilliams.cubes.save;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads a file header and tagged records (see {@link SaveFormat}). A truncated record is an error, never a partial
 * read.
 */
public final class RecordReader {

    /** Payloads larger than this are treated as corruption rather than allocated. */
    private static final int MAX_PAYLOAD = 64 << 20;

    /**
     * One record.
     * */
    public record Record(String tag, byte[] payload) {

        /**
         * @return A stream over the payload.
         * */
        public DataInputStream data() {
            return new DataInputStream(new ByteArrayInputStream(payload));
        }
    }

    /**
     * The file header.
     * */
    public record Header(int version, int flags) {}

    private final DataInputStream in;

    public RecordReader(InputStream in) {
        this.in = in instanceof DataInputStream data ? data : new DataInputStream(in);
    }

    /**
     * Reads the file header.
     *
     * @throws SaveFormatException if the magic is wrong or the version is newer than this code understands.
     * */
    public Header header(String expectedMagic, int maxVersion) throws IOException {
        byte[] magic = new byte[4];
        try {
            in.readFully(magic);
            int version = in.readUnsignedShort();
            int flags = in.readUnsignedShort();
            if (!SaveFormat.tagString(magic).equals(expectedMagic)) {
                throw new SaveFormatException("Expected a " + expectedMagic + " file, found "
                        + SaveFormat.tagString(magic));
            }
            if (version < 1 || version > maxVersion) {
                throw new SaveFormatException("Unsupported " + expectedMagic + " version " + version
                        + " (this build reads up to " + maxVersion + ")");
            }
            return new Header(version, flags);
        } catch (EOFException e) {
            throw new SaveFormatException("The file ends inside its header", e);
        }
    }

    /**
     * @return The next record, or null at the end of the stream.
     * @throws SaveFormatException if the stream ends inside a record.
     * */
    public Record next() throws IOException {
        byte[] tag = new byte[4];
        int first = in.read();
        if (first < 0) {
            return null;
        }
        tag[0] = (byte) first;
        try {
            in.readFully(tag, 1, 3);
            int length = in.readInt();
            if (length < 0 || length > MAX_PAYLOAD) {
                throw new SaveFormatException("Record " + SaveFormat.tagString(tag) + " has a bad length " + length);
            }
            byte[] payload = new byte[length];
            in.readFully(payload);
            return new Record(SaveFormat.tagString(tag), payload);
        } catch (EOFException e) {
            throw new SaveFormatException("Truncated record " + SaveFormat.tagString(tag), e);
        }
    }

    /**
     * @return Every remaining record, in order.
     * */
    public List<Record> readAll() throws IOException {
        List<Record> records = new ArrayList<>();
        Record record;
        while ((record = next()) != null) {
            records.add(record);
        }
        return records;
    }

    /**
     * @return The first record with the tag.
     * @throws SaveFormatException if there is none.
     * */
    public static Record require(List<Record> records, String tag) throws SaveFormatException {
        Record record = find(records, tag);
        if (record == null) {
            throw new SaveFormatException("Missing required record " + tag);
        }
        return record;
    }

    /**
     * @return The first record with the tag, or null.
     * */
    public static Record find(List<Record> records, String tag) {
        for (Record record : records) {
            if (record.tag().equals(tag)) {
                return record;
            }
        }
        return null;
    }

    /**
     * Reads a payload's record version.
     *
     * @throws SaveFormatException if it is newer than this code understands.
     * */
    public static int recordVersion(DataInputStream data, String tag, int maxVersion) throws IOException {
        int version = data.readUnsignedByte();
        if (version < 1 || version > maxVersion) {
            throw new SaveFormatException("Unsupported " + tag + " record version " + version);
        }
        return version;
    }
}
