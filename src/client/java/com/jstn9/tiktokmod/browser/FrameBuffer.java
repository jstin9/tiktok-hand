package com.jstn9.tiktokmod.browser;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicInteger;

import static com.jstn9.tiktokmod.browser.PhoneConfig.HEIGHT;
import static com.jstn9.tiktokmod.browser.PhoneConfig.WIDTH;

/** Transfers changed pixels through the helper's stdout. The client retains the latest image in memory. */
public final class FrameBuffer {
    private static final int FRAME = 1, STATUS = 2, EDITING = 3;
    private final byte[] packet = new byte[WIDTH * HEIGHT * 4];
    private final java.nio.IntBuffer transfer;
    private final byte[] image;
    private final DataOutputStream output;
    private final AtomicInteger gapMs = new AtomicInteger();
    private volatile int status, received, decoded;
    private volatile boolean editing;
    private int lastRead;
    private Region pendingRegion;

    public static String codeHash(Class<?> type) throws IOException {
        try (var in = type.getResourceAsStream(type.getSimpleName() + ".class")) {
            if (in == null) throw new IOException("Missing class resource");
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().formatHex(digest.digest(in.readAllBytes()));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    public FrameBuffer() {
        this(null);
    }

    FrameBuffer(DataOutputStream output) {
        this.output = output;
        this.transfer = output == null ? null : ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        this.image = output == null ? new byte[packet.length] : null;
    }

    void writeRgba(int[] rgba, int x, int y, int width, int height) throws IOException {
        transfer.clear();
        if (width == WIDTH) {
            transfer.put(rgba, y * WIDTH, WIDTH * height);
        } else {
            for (int row = 0; row < height; row++) {
                int offset = (y + row) * WIDTH + x;
                transfer.put(rgba, offset, width);
            }
        }
        synchronized (output) {
            output.writeByte(FRAME);
            output.writeInt(x);
            output.writeInt(y);
            output.writeInt(width);
            output.writeInt(height);
            output.writeInt(received);
            output.writeInt(drainStreamGapMs());
            output.write(packet, 0, transfer.position() * Integer.BYTES);
            output.flush();
        }
    }

    public void read(DataInputStream input) throws IOException {
        for (int type; (type = input.read()) != -1;) {
            switch (type) {
                case FRAME -> readFrame(input);
                case STATUS -> status = input.readInt();
                case EDITING -> editing = input.readBoolean();
                default -> throw new IOException("Invalid phone frame packet");
            }
        }
    }

    private void readFrame(DataInputStream input) throws IOException {
        int x = input.readInt(), y = input.readInt(), w = input.readInt(), h = input.readInt();
        int count = input.readInt(), gap = input.readInt();
        if (x < 0 || y < 0 || w < 1 || h < 1 || x >= WIDTH || y >= HEIGHT || w > WIDTH - x || h > HEIGHT - y)
            throw new IOException("Invalid phone frame bounds");
        input.readFully(packet, 0, w * h * 4);
        synchronized (this) {
            // Full rows are contiguous. Partial rows have gaps in the destination image.
            if (w == WIDTH) {
                System.arraycopy(packet, 0, image, y * WIDTH * 4, w * h * 4);
            } else {
                for (int row = 0; row < h; row++)
                    System.arraycopy(packet, row * w * 4, image, ((y + row) * WIDTH + x) * 4, w * 4);
            }
            // Merge pending changes so the next upload covers every updated pixel.
            if (pendingRegion != null) {
                int right = Math.max(x + w, pendingRegion.x + pendingRegion.width);
                int bottom = Math.max(y + h, pendingRegion.y + pendingRegion.height);
                x = Math.min(x, pendingRegion.x);
                y = Math.min(y, pendingRegion.y);
                w = right - x;
                h = bottom - y;
            }
            pendingRegion = new Region(x, y, w, h);
            received = count;
            gapMs.accumulateAndGet(gap, Math::max);
            decoded++;
        }
    }

    public record Region(int x, int y, int width, int height) {}

    public synchronized Region copyChanges(ByteBuffer staging) {
        if (decoded == lastRead) return null;
        Region region = lastRead == 0 ? new Region(0, 0, WIDTH, HEIGHT) : pendingRegion;
        int rowBytes = region.width * 4;
        int base = (region.y * WIDTH + region.x) * 4;
        staging.clear();
        if (region.width == WIDTH) staging.put(0, image, base, rowBytes * region.height);
        else for (int row = 0; row < region.height; row++)
            staging.put(row * rowBytes, image, base + row * WIDTH * 4, rowBytes);
        staging.limit(rowBytes * region.height);
        lastRead = decoded;
        pendingRegion = null;
        return region;
    }

    void observeStreamGap(long nanos) {
        int millis = (int) Math.min(Integer.MAX_VALUE, nanos / 1_000_000);
        gapMs.accumulateAndGet(millis, Math::max);
    }

    public int drainStreamGapMs() { return gapMs.getAndSet(0); }
    void receivedFrame() { received++; }
    public int receivedCount() { return received; }
    public int decodedCount() { return decoded; }
    public int status() { return status; }
    public boolean editing() { return editing; }

    void status(int code) {
        status = code;
        writeState(STATUS, code);
    }
    void editing(boolean editable) { writeState(EDITING, editable ? 1 : 0); }

    private void writeState(int type, int value) {
        synchronized (output) {
            try {
                output.writeByte(type);
                if (type == STATUS) output.writeInt(value);
                else output.writeBoolean(value != 0);
                output.flush();
            } catch (IOException closed) {
                throw new UncheckedIOException(closed);
            }
        }
    }
}
