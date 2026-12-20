package com.jstn9.tiktokmod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;

import static com.jstn9.tiktokmod.browser.PhoneConfig.*;

public final class PhoneRenderer {
    private static final Identifier WHITE = Identifier.fromNamespaceAndPath("tiktokmod", "textures/white.png");
    private static final int FULL_BRIGHT = 0xf000f0;
    private static final float Y = .21f;
    private static final float SCALE = 2 * Y / BODY_HEIGHT_MM;
    private static final float X = BODY_WIDTH_MM * SCALE / 2, DEPTH = -DEPTH_MM * SCALE;
    private static final float SCREEN_Y = Y - BEZEL_MM * SCALE;
    private static final float SCREEN_X = SCREEN_Y * WIDTH / HEIGHT;

    public static void submit(PoseStack stack, SubmitNodeCollector nodes, int light) {
        stack.pushPose();
        stack.translate(-.32f, -.14f, -.74f);
        //? if >=26.3 {
        stack.rotateDegrees(Axis.YP, 12);
        stack.rotateDegrees(Axis.XP, -4);
        //?} else {
        /*stack.mulPose(Axis.YP.rotationDegrees(12));
        stack.mulPose(Axis.XP.rotationDegrees(-4));*/
        //?}
        float scale = PhoneSettings.handScale() * PhoneAnimator.likeScale();
        if (scale != 1f) stack.scale(scale, scale, scale);

        var style = PhoneSettings.caseStyle();
        int edgeLight = style.neonAccent ? FULL_BRIGHT : light;

        // Phone body uses real world light; only the screen (and Neon accent trim) stays full-bright.
        nodes.submitCustomGeometry(stack, RenderTypes.text(WHITE), (p, v) -> {
            // Outer metallic frame rim and dark glass front face.
            face(p, v, -X, -Y, X, Y, 0, style.rim, light);
            float rim = 0.0018f;
            face(p, v, -X + rim, -Y + rim, X - rim, Y - rim, 0.00025f, style.frontGlass, light);

            // Neon case: razor-thin glowing cyan (top+left) & hot pink (bottom+right) TikTok rim lines on front.
            if (style.neonAccent) {
                float glow = 0.0022f;
                face(p, v, -X, Y - glow, X, Y, 0.00035f, 0xff25f4ee, FULL_BRIGHT);
                face(p, v, -X, -Y, -X + glow, Y, 0.00035f, 0xff25f4ee, FULL_BRIGHT);
                face(p, v, -X, -Y, X, -Y + glow, 0.00035f, 0xfffe2c55, FULL_BRIGHT);
                face(p, v, X - glow, -Y, X, Y, 0.00035f, 0xfffe2c55, FULL_BRIGHT);
            }

            // Back plate.
            vertex(p, v, X, Y, DEPTH, 0, 0, style.back, light);
            vertex(p, v, X, -Y, DEPTH, 0, 1, style.back, light);
            vertex(p, v, -X, -Y, DEPTH, 1, 1, style.back, light);
            vertex(p, v, -X, Y, DEPTH, 1, 0, style.back, light);

            // Metallic / accent side edges.
            edge(p, v, -X, Y, X, Y, style.edgeTop, edgeLight);
            edge(p, v, X, Y, X, -Y, style.edgeRight, edgeLight);
            edge(p, v, X, -Y, -X, -Y, style.edgeBottom, edgeLight);
            edge(p, v, -X, -Y, -X, Y, style.edgeLeft, edgeLight);

            // Top bezel: earpiece speaker grille + front selfie camera lens (strictly above SCREEN_Y).
            float bezelTop = Y - 0.0014f;
            float bezelBottom = Math.max(SCREEN_Y + 0.0008f, Y - 0.0036f);
            face(p, v, -.013f, bezelBottom, .013f, bezelTop, 0.0005f, 0xff090b0f, light);
            float camSize = (bezelTop - bezelBottom) * 0.95f;
            float camCenterX = 0.024f;
            float camCenterY = (bezelTop + bezelBottom) * 0.5f;
            face(p, v, camCenterX - camSize * 0.55f, camCenterY - camSize * 0.55f,
                    camCenterX + camSize * 0.55f, camCenterY + camSize * 0.55f, 0.0005f, 0xff080a0f, light);
            face(p, v, camCenterX - camSize * 0.28f, camCenterY - camSize * 0.28f,
                    camCenterX + camSize * 0.28f, camCenterY + camSize * 0.28f, 0.00065f, 0xff244a5e, light);

            // Right-edge hardware buttons (power button + volume up/down buttons).
            float btnZ1 = DEPTH * 0.26f, btnZ2 = DEPTH * 0.74f;
            float btnOut = 0.0024f;
            sideButton(p, v, X, 0.015f, 0.048f, btnZ1, btnZ2, btnOut, style.buttonBright, style.buttonDark, edgeLight); // Power
            sideButton(p, v, X, 0.068f, 0.095f, btnZ1, btnZ2, btnOut, style.buttonBright, style.buttonDark, edgeLight); // Vol -
            sideButton(p, v, X, 0.102f, 0.129f, btnZ1, btnZ2, btnOut, style.buttonBright, style.buttonDark, edgeLight); // Vol +

            // Bottom edge: USB-C port + speaker slots (visible while tilting during pull-out animation).
            bottomDetail(p, v, -0.011f, 0.011f, DEPTH * 0.34f, DEPTH * 0.66f, 0xff111318, light);
            bottomDetail(p, v, 0.022f, 0.042f, DEPTH * 0.40f, DEPTH * 0.60f, 0xff15181e, light);
            bottomDetail(p, v, -0.042f, -0.022f, DEPTH * 0.40f, DEPTH * 0.60f, 0xff15181e, light);
        });

        // Screen stays full-bright so it glows naturally in caves and at night.
        boolean ready = TiktokmodClient.updateTexture();
        nodes.submitCustomGeometry(stack, RenderTypes.text(ready ? PhoneTexture.ID : WHITE),
                (p, v) -> face(p, v, -SCREEN_X, -SCREEN_Y, SCREEN_X, SCREEN_Y, .001f,
                        ready ? -1 : 0xff121418, FULL_BRIGHT));
        stack.popPose();
    }

    private static void sideButton(PoseStack.Pose p, VertexConsumer v, float x, float y1, float y2,
                                   float zFront, float zBack, float out, int bright, int dark, int light) {
        float x2 = x + out;
        // Outer face (+X)
        vertex(p, v, x2, y2, zFront, 0, 0, bright, light);
        vertex(p, v, x2, y1, zFront, 0, 1, bright, light);
        vertex(p, v, x2, y1, zBack, 1, 1, bright, light);
        vertex(p, v, x2, y2, zBack, 1, 0, bright, light);
        // Front face (+Z)
        vertex(p, v, x, y2, zFront, 0, 0, dark, light);
        vertex(p, v, x, y1, zFront, 0, 1, dark, light);
        vertex(p, v, x2, y1, zFront, 1, 1, dark, light);
        vertex(p, v, x2, y2, zFront, 1, 0, dark, light);
        // Top cap (+Y)
        vertex(p, v, x, y2, zBack, 0, 0, bright, light);
        vertex(p, v, x, y2, zFront, 0, 1, bright, light);
        vertex(p, v, x2, y2, zFront, 1, 1, bright, light);
        vertex(p, v, x2, y2, zBack, 1, 0, bright, light);
        // Bottom cap (-Y)
        vertex(p, v, x, y1, zFront, 0, 0, dark, light);
        vertex(p, v, x, y1, zBack, 0, 1, dark, light);
        vertex(p, v, x2, y1, zBack, 1, 1, dark, light);
        vertex(p, v, x2, y1, zFront, 1, 0, dark, light);
    }

    private static void bottomDetail(PoseStack.Pose p, VertexConsumer v, float x1, float x2,
                                     float zFront, float zBack, int color, int light) {
        float y = -Y - 0.00025f;
        vertex(p, v, x1, y, zFront, 0, 0, color, light);
        vertex(p, v, x1, y, zBack, 0, 1, color, light);
        vertex(p, v, x2, y, zBack, 1, 1, color, light);
        vertex(p, v, x2, y, zFront, 1, 0, color, light);
    }

    private static void edge(PoseStack.Pose p, VertexConsumer v, float x1, float y1, float x2, float y2, int color, int light) {
        vertex(p, v, x1, y1, 0, 0, 0, color, light);
        vertex(p, v, x2, y2, 0, 1, 0, color, light);
        vertex(p, v, x2, y2, DEPTH, 1, 1, color, light);
        vertex(p, v, x1, y1, DEPTH, 0, 1, color, light);
    }

    private static void face(PoseStack.Pose p, VertexConsumer v, float l, float b, float r, float t, float z, int c, int light) {
        vertex(p, v, l, t, z, 0, 0, c, light);
        vertex(p, v, l, b, z, 0, 1, c, light);
        vertex(p, v, r, b, z, 1, 1, c, light);
        vertex(p, v, r, t, z, 1, 0, c, light);
    }

    private static void vertex(PoseStack.Pose p, VertexConsumer v, float x, float y, float z, float u, float w, int c, int light) {
        v.addVertex(p, x, y, z).setColor(c).setUv(u, w).setLight(light);
    }

    private PhoneRenderer() {}
}
