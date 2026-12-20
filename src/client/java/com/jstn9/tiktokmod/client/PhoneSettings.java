package com.jstn9.tiktokmod.client;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Persists user-facing phone preferences (volume, stabilization, case style, and hand transform). */
public final class PhoneSettings {
    public enum CaseStyle {
        GRAPHITE("graphite", 0xff3b404a, 0xff161920, 0xff2a2e36, 0xff7a808b, 0xff494e59, 0xff30343d, 0xff5a5f69, 0xff626875, 0xff444954, false),
        OBSIDIAN("obsidian", 0xff20232b, 0xff0d0f14, 0xff15171e, 0xff383c47, 0xff242730, 0xff171920, 0xff2c303a, 0xff3a3e4a, 0xff23262e, false),
        SILVER("silver", 0xffd2d7df, 0xff181b22, 0xffb9c0ca, 0xffeef1f5, 0xffc2c8d2, 0xff949ca8, 0xffd5dae2, 0xffd8dde6, 0xff9ea6b2, false),
        GOLD("gold", 0xffe3bf4c, 0xff191a1f, 0xffc79e2e, 0xfff8de7e, 0xffd4aa38, 0xff9e781c, 0xffe6c456, 0xfff0d066, 0xffb58d26, false),
        DIAMOND("diamond", 0xff5ce6e0, 0xff121921, 0xff3abbb8, 0xff9ef7f2, 0xff49ccc8, 0xff258c8f, 0xff6cebe5, 0xff8af4ef, 0xff36a8a8, false),
        NEON("neon", 0xff1a1d24, 0xff0d0f14, 0xff15171e, 0xff25f4ee, 0xfffe2c55, 0xfffe2c55, 0xff25f4ee, 0xfffe2c55, 0xffb81c3c, true);

        public final String key;
        public final int rim, frontGlass, back, edgeTop, edgeRight, edgeBottom, edgeLeft, buttonBright, buttonDark;
        public final boolean neonAccent;

        CaseStyle(String key, int rim, int frontGlass, int back, int edgeTop, int edgeRight, int edgeBottom,
                  int edgeLeft, int buttonBright, int buttonDark, boolean neonAccent) {
            this.key = key;
            this.rim = rim;
            this.frontGlass = frontGlass;
            this.back = back;
            this.edgeTop = edgeTop;
            this.edgeRight = edgeRight;
            this.edgeBottom = edgeBottom;
            this.edgeLeft = edgeLeft;
            this.buttonBright = buttonBright;
            this.buttonDark = buttonDark;
            this.neonAccent = neonAccent;
        }

        public CaseStyle next() {
            CaseStyle[] all = values();
            return all[(ordinal() + 1) % all.length];
        }

        static CaseStyle fromKey(String raw) {
            if (raw != null) {
                for (CaseStyle style : values()) {
                    if (style.key.equalsIgnoreCase(raw.strip())) return style;
                }
            }
            return GRAPHITE;
        }
    }

    public static final float MIN_SCALE = 0.60f, MAX_SCALE = 1.40f, DEFAULT_SCALE = 1.00f;
    public static final float MIN_OFFSET_X = -0.35f, MAX_OFFSET_X = 0.35f, DEFAULT_OFFSET_X = 0.00f;
    public static final float MIN_OFFSET_Y = -0.30f, MAX_OFFSET_Y = 0.30f, DEFAULT_OFFSET_Y = 0.00f;

    private static final Logger LOG = LoggerFactory.getLogger("tiktokmod");
    private static volatile int volume = 100;
    private static volatile boolean stabilize = true;
    private static volatile CaseStyle caseStyle = CaseStyle.GRAPHITE;
    private static volatile float handScale = DEFAULT_SCALE;
    private static volatile float handOffsetX = DEFAULT_OFFSET_X;
    private static volatile float handOffsetY = DEFAULT_OFFSET_Y;

    private PhoneSettings() {}

    private static Path file() {
        return FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize()
                .resolve("tiktokmod").resolve("settings.properties");
    }

    public static void load() {
        Path path = file();
        if (!Files.isRegularFile(path)) return;
        var props = new Properties();
        try (InputStream in = Files.newInputStream(path)) {
            props.load(in);
            volume = Math.clamp(parseInt(props.getProperty("volume"), 100), 0, 100);
            stabilize = parseBool(props.getProperty("stabilize"), true);
            caseStyle = CaseStyle.fromKey(props.getProperty("caseStyle"));
            handScale = Math.clamp(parseFloat(props.getProperty("handScale"), DEFAULT_SCALE), MIN_SCALE, MAX_SCALE);
            handOffsetX = Math.clamp(parseFloat(props.getProperty("handOffsetX"), DEFAULT_OFFSET_X), MIN_OFFSET_X, MAX_OFFSET_X);
            handOffsetY = Math.clamp(parseFloat(props.getProperty("handOffsetY"), DEFAULT_OFFSET_Y), MIN_OFFSET_Y, MAX_OFFSET_Y);
        } catch (IOException e) {
            LOG.warn("Could not read phone settings", e);
        }
    }

    public static void save() {
        Path path = file();
        var props = new Properties();
        props.setProperty("volume", Integer.toString(volume));
        props.setProperty("stabilize", Boolean.toString(stabilize));
        props.setProperty("caseStyle", caseStyle.key);
        props.setProperty("handScale", Float.toString(handScale));
        props.setProperty("handOffsetX", Float.toString(handOffsetX));
        props.setProperty("handOffsetY", Float.toString(handOffsetY));
        try {
            Files.createDirectories(path.getParent());
            try (OutputStream out = Files.newOutputStream(path)) {
                props.store(out, "Tiktok Hand settings");
            }
        } catch (IOException e) {
            LOG.warn("Could not save phone settings", e);
        }
    }

    public static int volume() { return volume; }
    public static boolean stabilize() { return stabilize; }
    public static CaseStyle caseStyle() { return caseStyle; }
    public static float handScale() { return handScale; }
    public static float handOffsetX() { return handOffsetX; }
    public static float handOffsetY() { return handOffsetY; }

    public static void setVolume(int percent) { volume = Math.clamp(percent, 0, 100); }
    public static void setStabilize(boolean enabled) { stabilize = enabled; }
    public static void setCaseStyle(CaseStyle style) { caseStyle = style == null ? CaseStyle.GRAPHITE : style; }
    public static void setHandScale(float value) { handScale = Math.clamp(value, MIN_SCALE, MAX_SCALE); }
    public static void setHandOffsetX(float value) { handOffsetX = Math.clamp(value, MIN_OFFSET_X, MAX_OFFSET_X); }
    public static void setHandOffsetY(float value) { handOffsetY = Math.clamp(value, MIN_OFFSET_Y, MAX_OFFSET_Y); }

    public static void resetHand() {
        handScale = DEFAULT_SCALE;
        handOffsetX = DEFAULT_OFFSET_X;
        handOffsetY = DEFAULT_OFFSET_Y;
        save();
    }

    private static boolean parseBool(String raw, boolean fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String clean = raw.strip().toLowerCase(java.util.Locale.ROOT);
        if ("true".equals(clean)) return true;
        if ("false".equals(clean)) return false;
        return fallback;
    }

    private static int parseInt(String raw, int fallback) {
        if (raw == null) return fallback;
        try { return Integer.parseInt(raw.strip()); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    private static float parseFloat(String raw, float fallback) {
        if (raw == null) return fallback;
        try {
            float v = Float.parseFloat(raw.strip());
            return Float.isFinite(v) ? v : fallback;
        } catch (NumberFormatException ignored) { return fallback; }
    }
}
