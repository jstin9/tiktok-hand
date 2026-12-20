package com.jstn9.tiktokmod.mixin.client;

import com.jstn9.tiktokmod.client.PhoneAnimator;
import com.jstn9.tiktokmod.client.PhoneRenderer;
import com.jstn9.tiktokmod.client.PhoneSettings;
import com.jstn9.tiktokmod.client.TiktokmodClient;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import net.minecraft.client.renderer.*;
//? if >=26.3 {
import net.minecraft.client.renderer.state.level.*;
//?} else {
/*import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;*/
//?}
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

//? if >=26.3 {
@Mixin(FirstPersonHandsAndItemsRenderer.class)
//?} else {
/*@Mixin(ItemInHandRenderer.class)*/
//?}
abstract class PhoneHandMixin {
    //? if >=26.4 {
    /*@Shadow private void submitPlayerArm(PoseStack pose, SubmitNodeCollector nodes, int light,
                             float equip, float swing, InteractionHand hand, HumanoidArm arm, PlayerRenderState player) { throw new AssertionError(); }

    private void drawLeftArm(PoseStack pose, SubmitNodeCollector nodes, int light, PlayerRenderState player) {
        submitPlayerArm(pose, nodes, light, 0, 0, null, HumanoidArm.LEFT, player);
    }*/
    //?} elif >=26.3 {
    @Shadow private void renderPlayerArm(PoseStack pose, SubmitNodeCollector nodes, int light,
                             float equip, float swing, HumanoidArm arm, PlayerRenderState player) { throw new AssertionError(); }

    private void drawLeftArm(PoseStack pose, SubmitNodeCollector nodes, int light, PlayerRenderState player) {
        renderPlayerArm(pose, nodes, light, 0, 0, HumanoidArm.LEFT, player);
    }
    //?} else {
    /*@Shadow private void renderPlayerArm(PoseStack pose, SubmitNodeCollector nodes, int light,
                             float equip, float swing, HumanoidArm arm) { throw new AssertionError(); }*/
    //?}

    //? if >=26.3 {
    @Inject(method = "submitArmWithItem", at = @At("HEAD"), cancellable = true)
    private void hideLeftItem(PlayerRenderState player, FirstPersonHandsAndItemsRenderState hands, float delta,
                          float pitch, InteractionHand hand, float swing, ItemStack item, float equip,
                          PoseStack pose, SubmitNodeCollector nodes, int light, CallbackInfo ci) {
        if (!TiktokmodClient.handVisible() || player.avatarRenderState == null) return;
        boolean leftMain = player.avatarRenderState.mainArm == HumanoidArm.LEFT;
        if ((hand == InteractionHand.MAIN_HAND) == leftMain) ci.cancel();
    }

    @Inject(method = "submitHandsWithItems", at = @At("RETURN"))
    private void phone(float delta, PoseStack pose, SubmitNodeCollector nodes, PlayerRenderState player,
                       FirstPersonHandsAndItemsRenderState hands, CallbackInfo ci) {
        if (!TiktokmodClient.handVisible() || player.avatarRenderState == null || hands.isScoping) return;
        boolean stabilized = PhoneSettings.stabilize();
        PoseStack activePose;
        if (stabilized) {
            // Cancel GameRenderer's bobView & bobHurt only for the phone hand while leaving the world & right hand untouched.
            activePose = new PoseStack();
            activePose.mulPose(new Matrix4f(RenderSystem.getModelViewStack()).invert());
        } else {
            activePose = pose;
        }
        activePose.pushPose();
        PhoneAnimator.applyHandPose(activePose, hands.viewXRot - hands.xBob, hands.viewYRot - hands.yBob, stabilized);
        int light = player.avatarRenderState.lightCoords;
        if (!player.avatarRenderState.isInvisible) {
            activePose.pushPose();
            drawLeftArm(activePose, nodes, light, player);
            activePose.popPose();
        }
        PhoneRenderer.submit(activePose, nodes, light);
        activePose.popPose();
    }
    //?}

    //? if =26.2 {
    /*@Inject(method = "submitArmWithItem", at = @At("HEAD"), cancellable = true)*/
    //?} elif <26.2 {
    /*@Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)*/
    //?}
    //? if <26.3 {
    /*private void hideLeftItem(AbstractClientPlayer player, float delta, float pitch, InteractionHand hand,
                          float swing, ItemStack item, float equip, PoseStack pose,
                          SubmitNodeCollector nodes, int light, CallbackInfo ci) {
        if (!TiktokmodClient.handVisible()) return;
        boolean leftMain = player.getMainArm() == HumanoidArm.LEFT;
        if ((hand == InteractionHand.MAIN_HAND) == leftMain) ci.cancel();
    }*/
    //?}

    //? if =26.2 {
    /*@Inject(method = "submitHandsWithItems", at = @At("RETURN"))*/
    //?} elif <26.2 {
    /*@Inject(method = "renderHandsWithItems", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;renderAllFeatures()V"))*/
    //?}
    //? if <26.3 {
    /*private void phone(float delta, PoseStack pose, SubmitNodeCollector nodes, LocalPlayer player,
                       int light, CallbackInfo ci) {
        if (!TiktokmodClient.handVisible() || player.isScoping()) return;
        boolean stabilized = PhoneSettings.stabilize();
        PoseStack activePose;
        if (stabilized) {
            // Cancel GameRenderer's bobView & bobHurt only for the phone hand while leaving the world & right hand untouched.
            activePose = new PoseStack();
            activePose.mulPose(new Matrix4f(RenderSystem.getModelViewStack()).invert());
        } else {
            activePose = pose;
        }
        activePose.pushPose();
        float xBob = Mth.lerp(delta, player.xBobO, player.xBob);
        float yBob = Mth.lerp(delta, player.yBobO, player.yBob);
        PhoneAnimator.applyHandPose(activePose, player.getViewXRot(delta) - xBob, player.getViewYRot(delta) - yBob, stabilized);
        if (!player.isInvisible()) {
            activePose.pushPose();
            renderPlayerArm(activePose, nodes, light, 0, 0, HumanoidArm.LEFT);
            activePose.popPose();
        }
        PhoneRenderer.submit(activePose, nodes, light);
        activePose.popPose();
    }*/
    //?}
}
