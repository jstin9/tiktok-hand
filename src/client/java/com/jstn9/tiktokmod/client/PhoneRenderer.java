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
    private static final float Y = .21f;
    private static final float SCALE = 2 * Y / BODY_HEIGHT_MM;
    private static final float X = BODY_WIDTH_MM * SCALE / 2, DEPTH = -DEPTH_MM * SCALE;
    private static final float SCREEN_Y = Y - BEZEL_MM * SCALE;
    private static final float SCREEN_X = SCREEN_Y * WIDTH / HEIGHT;

    public static void submit(PoseStack stack, SubmitNodeCollector nodes) {
        stack.pushPose();
        stack.translate(-.32f, -.14f, -.74f);
        stack.rotateDegrees(Axis.YP, 12);
        stack.rotateDegrees(Axis.XP, -4);
        nodes.submitCustomGeometry(stack, RenderTypes.text(WHITE), (p, v) -> {
            face(p,v,-X,-Y,X,Y,0,0xff242830);
            vertex(p,v, X,Y,DEPTH,0,0,0xff333740); vertex(p,v,X,-Y,DEPTH,0,1,0xff333740);
            vertex(p,v,-X,-Y,DEPTH,1,1,0xff333740); vertex(p,v,-X,Y,DEPTH,1,0,0xff333740);
            edge(p,v,-X,Y,X,Y,0xff717780);
            edge(p,v,X,Y,X,-Y,0xff454a54);
            edge(p,v,X,-Y,-X,-Y,0xff31343d);
            edge(p,v,-X,-Y,-X,Y,0xff555962);
            face(p,v,-.010f,Y-.0034f,.010f,Y-.0016f,.0004f,0xff0f1115);
        });
        // Draw the F9 screen texture on the front face of the phone.
        boolean ready = TiktokmodClient.updateTexture();
        nodes.submitCustomGeometry(stack, RenderTypes.text(ready ? PhoneTexture.ID : WHITE),
                (p,v) -> face(p,v,-SCREEN_X,-SCREEN_Y,SCREEN_X,SCREEN_Y,.001f,ready ? -1 : 0xff121418));
        stack.popPose();
    }

    private static void edge(PoseStack.Pose p, VertexConsumer v, float x1, float y1, float x2, float y2, int color) {
        vertex(p,v,x1,y1,0,0,0,color); vertex(p,v,x2,y2,0,1,0,color);
        vertex(p,v,x2,y2,DEPTH,1,1,color); vertex(p,v,x1,y1,DEPTH,0,1,color);
    }
    private static void face(PoseStack.Pose p, VertexConsumer v, float l, float b, float r, float t, float z, int c) {
        vertex(p,v,l,t,z,0,0,c); vertex(p,v,l,b,z,0,1,c); vertex(p,v,r,b,z,1,1,c); vertex(p,v,r,t,z,1,0,c);
    }
    private static void vertex(PoseStack.Pose p, VertexConsumer v, float x, float y, float z, float u, float w, int c) {
        v.addVertex(p,x,y,z).setColor(c).setUv(u,w).setLight(0xf000f0);
    }
    private PhoneRenderer() {}
}
