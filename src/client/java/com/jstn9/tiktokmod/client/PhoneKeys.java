package com.jstn9.tiktokmod.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

import static com.mojang.blaze3d.platform.InputConstants.*;
import static java.awt.event.KeyEvent.*;

enum PhoneKeys {
    SHOW("show", KEY_F8, 0), INTERACT("interact", KEY_F9, 0),
    NEXT("next", MOUSE_BUTTON_4, VK_DOWN), PREVIOUS("previous", MOUSE_BUTTON_5, VK_UP),
    PLAY("play", KEY_P, VK_SPACE), MUTE("mute", KEY_M, VK_M), LIKE("like", KEY_K, VK_L);

    final String label;
    final int defaultCode, browserKey;
    KeyMapping binding;

    PhoneKeys(String label, int defaultCode, int browserKey) {
        this.label = label;
        this.defaultCode = defaultCode;
        this.browserKey = browserKey;
    }

    static void register() {
        var category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("tiktokmod", "phone"));
        for (var action : values()) {
            //? if >=26.3 {
            var type = action == NEXT || action == PREVIOUS ? InputConstants.Type.MOUSE : InputConstants.Type.KEYBOARD;
            //?} else {
            /*var type = action == NEXT || action == PREVIOUS ? InputConstants.Type.MOUSE : InputConstants.Type.KEYSYM;*/
            //?}
            action.binding = KeyMappingHelper.registerKeyMapping(
                    new KeyMapping("key.tiktokmod." + action.label, type, action.defaultCode, category));
        }
    }
}
