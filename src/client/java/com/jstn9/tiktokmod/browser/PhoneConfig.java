package com.jstn9.tiktokmod.browser;

public final class PhoneConfig {
    // Unfolded body, in portrait orientation. The 2 mm bezel is a model choice.
    public static final float BODY_WIDTH_MM = 123.9f, BODY_HEIGHT_MM = 161.4f, DEPTH_MM = 4.5f;
    public static final float BEZEL_MM = 2f;
    public static final int VIEW_WIDTH = 549, VIEW_HEIGHT = 720;
    public static final float DEVICE_SCALE = 1f;
    // CDP downsamples the captured page; input coordinates stay in CSS pixels.
    public static final int WIDTH = 488, HEIGHT = 640;
    public static final int FPS = 60;
    public static final String HOME = "https://www.tiktok.com/";
    private PhoneConfig() {}
}
