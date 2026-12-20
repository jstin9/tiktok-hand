package com.jstn9.tiktokmod.client;

import com.jstn9.tiktokmod.browser.FrameBuffer;
import net.minecraft.client.Minecraft;
//? if >=26.4 {
/*import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;*/
//?} elif >=26.2 {
import net.minecraft.client.renderer.texture.DynamicTexture;
//?} else {
/*import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;*/
//?}
import net.minecraft.resources.Identifier;
import static com.jstn9.tiktokmod.browser.PhoneConfig.*;

final class PhoneTexture {
    static final Identifier ID = Identifier.fromNamespaceAndPath("tiktokmod", "phone/screen");
    //? if >=26.4 {
    /*private TextureResources texture;*/
    //?} else {
    private DynamicTexture texture;
    //?}
    private FrameBuffer source;
    private java.nio.ByteBuffer staging;
    private long sampleStart, lastUpdate;
    private int receivedStart, decodedStart, uploads;
    private long lastUpload, maxGap, maxUploadNanos;
    private boolean ready;

    boolean update(FrameBuffer frames) {
        if (frames == null) return false;
        if (frames != source) {
            close();
            source = frames;
            lastUpdate = 0;
        }
        long now = System.nanoTime();
        sample(frames, now);
        // The hand model and F9 screen share this texture across frames.
        if (texture == null) {
            //? if >=26.4 {
            /*try (var pixels = new NativeImage(WIDTH, HEIGHT, true)) {
                texture = TextureResources.from2dImage(ID::toString, pixels);
            }
            staging = java.nio.ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4);
            Minecraft.getInstance().getTextureManager().registerProvider(ID, new ExternalTextureProvider(texture));*/
            //?} elif >=26.2 {
            texture = new DynamicTexture(ID::toString, WIDTH, HEIGHT, true);
            staging = texture.getPixels().getPixelBytes();
            Minecraft.getInstance().getTextureManager().register(ID, texture);
            //?} else {
            /*texture = new DynamicTexture(ID::toString, WIDTH, HEIGHT, true);
            staging = java.nio.ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4);
            Minecraft.getInstance().getTextureManager().register(ID, texture);*/
            //?}
        }
        long uploadStart = System.nanoTime();
        var region = frames.copyChanges(staging);
        if (region != null) {
            //? if >=26.4 {
            /*com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().writeToTexture(
                    texture.texture(), staging, 0, 0, region.x(), region.y(), region.width(), region.height());*/
            //?} elif >=26.2 {
            com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().writeToTexture(
                    texture.getTexture(), staging, 0, 0, region.x(), region.y(), region.width(), region.height());
            //?} else {
            /*com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().writeToTexture(
                    texture.getTexture(), staging, NativeImage.Format.RGBA, 0, 0, region.x(), region.y(), region.width(), region.height());*/
            //?}
            maxUploadNanos = Math.max(maxUploadNanos, System.nanoTime() - uploadStart);
            uploads++;
            if (lastUpload != 0) maxGap = Math.max(maxGap, now - lastUpload);
            lastUpload = now;
            ready = true;
        }
        return ready;
    }

    private void sample(FrameBuffer frames, long now) {
        boolean interrupted = now - lastUpdate > 1_000_000_000L;
        lastUpdate = now;
        if (!interrupted && now - sampleStart < 10_000_000_000L) return;
        int received = frames.receivedCount(), decoded = frames.decodedCount();
        int streamGap = frames.drainStreamGapMs();
        if (!interrupted && sampleStart != 0) {
            double seconds = (now - sampleStart) / 1e9;
            com.mojang.logging.LogUtils.getLogger().info("Phone FPS chrome={} changed={} texture={} maxGapMs={} chromeGapMs={} maxUploadUs={}",
                    Math.round((received - receivedStart) / seconds),
                    Math.round((decoded - decodedStart) / seconds), Math.round(uploads / seconds), maxGap / 1_000_000L, streamGap, maxUploadNanos / 1_000L);
        }
        receivedStart = received;
        decodedStart = decoded;
        uploads = 0;
        maxGap = 0;
        maxUploadNanos = 0;
        if (interrupted) lastUpload = 0;
        sampleStart = now;
    }

    void close() {
        if (texture != null) {
            Minecraft.getInstance().getTextureManager().release(ID);
            //? if >=26.4 {
            /*texture.close();*/
            //?}
        }
        source = null;
        staging = null;
        texture = null;
        ready = false;
    }
}
