package com.jstn9.tiktokmod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;

/** Drives smooth pull-out/put-away, walk bobbing, camera sway, swipe nudge, and like feedback animations. */
public final class PhoneAnimator {
    private static final float PULL_OUT_SECONDS = 0.24f;
    private static final float PUT_AWAY_SECONDS = 0.21f;
    private static final float SWIPE_SECONDS = 0.17f;
    private static final float LIKE_SECONDS = 0.16f;

    private static boolean targetVisible;
    private static float rawProgress;
    private static long lastStepNs;
    private static long swipeStartNs;
    private static int swipeDirection;
    private static long likeStartNs;

    private PhoneAnimator() {}

    public static void setTarget(boolean visible) {
        if (visible && !targetVisible && rawProgress <= 0f) {
            lastStepNs = System.nanoTime();
        }
        targetVisible = visible;
    }

    public static void resetHidden() {
        targetVisible = false;
        rawProgress = 0f;
        lastStepNs = 0L;
        swipeStartNs = 0L;
        likeStartNs = 0L;
    }

    public static void triggerSwipe(int direction) {
        swipeDirection = direction >= 0 ? 1 : -1;
        swipeStartNs = System.nanoTime();
    }

    public static void triggerLike() {
        likeStartNs = System.nanoTime();
    }

    public static void step() {
        long now = System.nanoTime();
        float dt = lastStepNs == 0L ? 0.016f : Math.clamp((now - lastStepNs) / 1_000_000_000f, 0f, 0.05f);
        lastStepNs = now;
        if (targetVisible) {
            rawProgress = Math.min(1f, rawProgress + dt / PULL_OUT_SECONDS);
        } else {
            rawProgress = Math.max(0f, rawProgress - dt / PUT_AWAY_SECONDS);
        }
    }

    public static boolean isShowing() {
        return targetVisible || rawProgress > 0.001f;
    }

    public static float easedProgress() {
        float inv = 1f - rawProgress;
        return 1f - inv * inv * inv;
    }

    /** Applies synchronized hand + phone transform (pull-out/put-away, user offset, sway, swipe, like). */
    public static void applyHandPose(PoseStack pose, PlayerRenderState player,
                                     FirstPersonHandsAndItemsRenderState hands, boolean stabilized) {
        step();
        float drop = 1f - easedProgress();
        float x = PhoneSettings.handOffsetX();
        float y = PhoneSettings.handOffsetY() - 0.52f * drop;
        float z = 0.14f * drop;
        float pitch = -30f * drop;
        float yaw = 0f;
        float roll = 12f * drop;

        // When optical stabilization is ON, vanilla bobView & bobHurt are cancelled cleanly.
        // Keep only a tiny silky gimbal follow on camera turns so video stays rock-steady while sprinting.
        if (stabilized) {
            float swayPitch = Math.clamp((hands.viewXRot - hands.xBob) * 0.025f, -0.9f, 0.9f);
            float swayYaw = Math.clamp((hands.viewYRot - hands.yBob) * 0.025f, -1.1f, 1.1f);
            pitch += swayPitch;
            yaw += swayYaw;
        } else {
            float swayPitch = Math.clamp((hands.viewXRot - hands.xBob) * 0.055f, -2.0f, 2.0f);
            float swayYaw = Math.clamp((hands.viewYRot - hands.yBob) * 0.055f, -2.4f, 2.4f);
            x -= swayYaw * 0.0035f;
            y += swayPitch * 0.0025f;
            pitch += swayPitch;
            yaw += swayYaw;
        }

        // Short damped nod when switching videos with Mouse 4 / Mouse 5.
        long now = System.nanoTime();
        if (swipeStartNs != 0L) {
            float u = (now - swipeStartNs) / (SWIPE_SECONDS * 1_000_000_000f);
            if (u >= 1f) {
                swipeStartNs = 0L;
            } else {
                float curve = (float) Math.sin(Math.PI * u) * (1f - 0.30f * u);
                pitch += swipeDirection * 3.2f * curve;
                y += swipeDirection * 0.011f * curve;
            }
        }

        // Subtle roll kick on Like.
        if (likeStartNs != 0L) {
            float u = (now - likeStartNs) / (LIKE_SECONDS * 1_000_000_000f);
            if (u >= 1f) {
                likeStartNs = 0L;
            } else {
                roll -= 2.2f * (float) Math.sin(Math.PI * u);
            }
        }

        pose.translate(x, y, z);
        if (yaw != 0f) pose.rotateDegrees(Axis.YP, yaw);
        if (pitch != 0f) pose.rotateDegrees(Axis.XP, pitch);
        if (roll != 0f) pose.rotateDegrees(Axis.ZP, roll);
    }

    public static float likeScale() {
        if (likeStartNs == 0L) return 1f;
        float u = (System.nanoTime() - likeStartNs) / (LIKE_SECONDS * 1_000_000_000f);
        if (u >= 1f) {
            likeStartNs = 0L;
            return 1f;
        }
        return 1f + 0.032f * (float) Math.sin(Math.PI * u);
    }
}
