package com.branwilliams.cubes.save;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Writes a file header and tagged records (see {@link SaveFormat}). With {@link RecordReader}, the only code that
 * knows the framing.
 */
public final class RecordWriter {

    /**
     * Writes a record's payload.
     * */
    @FunctionalInterface
    public interface Payload {
        void write(DataOutputStream out) throws IOException;
    }

    private final DataOutputStream out;

    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream(256);

    public RecordWriter(OutputStream out) {
        this.out = out instanceof DataOutputStream data ? data : new DataOutputStream(out);
    }

    /**
     * Writes the file header: magic, format version and flags.
     * */
    public RecordWriter header(String magic, int version, int flags) throws IOException {
        out.write(SaveFormat.tagBytes(magic));
        out.writeShort(version);
        out.writeShort(flags);
        return this;
    }

    /**
     * Writes one record: its tag, the payload's length, and the payload.
     * */
    public RecordWriter record(String tag, Payload payload) throws IOException {
        buffer.reset();
        DataOutputStream data = new DataOutputStream(buffer);
        payload.write(data);
        data.flush();
        out.write(SaveFormat.tagBytes(tag));
        out.writeInt(buffer.size());
        buffer.writeTo(out);
        return this;
    }

    public void flush() throws IOException {
        out.flush();
    }
}
