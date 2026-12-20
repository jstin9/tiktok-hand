package com.jstn9.tiktokmod.browser;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

// Only local stdin carries input. Fixed-size messages (plus length-prefixed cookies), no text logs.
public record BrowserEvent(int kind, int a, int b, int c, int d, int e, int f) {
    public static final int SHOW = 1, HIDE = 2, TAP_KEY = 3, KEY = 4, TEXT = 5,
            MOUSE = 6, WHEEL = 7, BLUR = 8, FOCUS = 9, RELOAD = 10, IMPORT_COOKIES = 11, VOLUME = 12;
    public static final int MAX_COOKIE_PAYLOAD = 2 * 1024 * 1024;
    public BrowserEvent(int kind, int value) { this(kind, value, 0, 0, 0, 0, 0); }
    public void write(DataOutputStream out) throws IOException {
        out.writeInt(kind); out.writeInt(a); out.writeInt(b); out.writeInt(c);
        out.writeInt(d); out.writeInt(e); out.writeInt(f);
    }
    public static void writeCookies(DataOutputStream out, byte[] jsonUtf8) throws IOException {
        if (jsonUtf8.length > MAX_COOKIE_PAYLOAD) throw new IOException("Cookie payload too large");
        new BrowserEvent(IMPORT_COOKIES, jsonUtf8.length).write(out);
        out.write(jsonUtf8);
    }
    static BrowserEvent read(DataInputStream in) throws IOException {
        return new BrowserEvent(in.readInt(), in.readInt(), in.readInt(), in.readInt(),
                in.readInt(), in.readInt(), in.readInt());
    }
}
