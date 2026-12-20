package com.jstn9.tiktokmod.mixin.client;

import com.jstn9.tiktokmod.client.PhoneAnimator;
import com.jstn9.tiktokmod.client.PhoneRenderer;
import com.jstn9.tiktokmod.client.PhoneSettings;
import com.jstn9.tiktokmod.client.TiktokmodClient;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.state.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class PhoneHandMixin {
    @Shadow private void renderPlayerArm(PoseStack pose, SubmitNodeCollector nodes, int light,
                             float equip, float swing, HumanoidArm arm, PlayerRenderState player) { throw new AssertionError(); }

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
        PhoneAnimator.applyHandPose(activePose, player, hands, stabilized);
        int light = player.avatarRenderState.lightCoords;
        if (!player.avatarRenderState.isInvisible) {
            activePose.pushPose();
            renderPlayerArm(activePose, nodes, light, 0, 0, HumanoidArm.LEFT, player);
            activePose.popPose();
        }
        PhoneRenderer.submit(activePose, nodes, light);
        activePose.popPose();
    }
}
