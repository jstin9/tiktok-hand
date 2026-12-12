package com.jstn9.tiktokmod.client;

import com.jstn9.tiktokmod.browser.BrowserEvent;
import com.jstn9.tiktokmod.browser.ChromeLogin;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Path;

public class TiktokmodClient implements ClientModInitializer {
    static final PhoneBrowser BROWSER = new PhoneBrowser();
    private static final PhoneTexture TEXTURE = new PhoneTexture();
    private static boolean visible, browserActive;
    private static long lastDraw;
    private static String lastStatus = "";

    // Fabric calls this at client startup. Chrome starts when the player first opens the phone.
    @Override public void onInitializeClient() {
        PhoneKeys.register();
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            boolean inWorld = client.player != null && client.level != null;
            if (!inWorld && visible) hide(client);
            for (var action : PhoneKeys.values()) {
                while (action.binding.consumeClick()) {
                    if (inWorld && client.gui.screen() == null) activate(client, action);
                }
            }
            if (inWorld && visible) {
                boolean drawn = client.gui.screen() instanceof PhoneScreen
                        || (handVisible() && System.nanoTime() - lastDraw < 250_000_000L);
                setBrowserActive(drawn);
                String status = BROWSER.status();
                if (!status.isEmpty() && !status.equals(lastStatus))
                    client.gui.hud.setOverlayMessage(Component.translatable("tiktokmod." + status), false);
                lastStatus = status;
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            visible = false;
            BROWSER.close();
            TEXTURE.close();
        });
    }

    static void activate(Minecraft client, PhoneKeys action) {
        if (action == PhoneKeys.SHOW && visible) { hide(client); return; }
        if (action == PhoneKeys.SHOW || action == PhoneKeys.INTERACT) {
            if (!visible) {
                var dir = FabricLoader.getInstance().getGameDir().resolve("tiktokmod");
                Path chrome;
                try {
                    chrome = ChromeLogin.configured(dir);
                } catch (IOException unreadable) {
                    chrome = null;
                }
                if (chrome == null) {
                    client.gui.setScreen(new ChromeSetupScreen(dir, action));
                    return;
                }
                BROWSER.selectChrome(chrome);
                visible = true;
                lastDraw = System.nanoTime();
                setBrowserActive(true);
                lastStatus = "";
            }
            if (action == PhoneKeys.INTERACT) {
                if (client.gui.screen() instanceof PhoneScreen screen) screen.onClose();
                else client.gui.setScreen(new PhoneScreen());
            }
        } else if (visible) {
            BROWSER.send(new BrowserEvent(BrowserEvent.TAP_KEY, action.browserKey));
        }
    }
    private static void hide(Minecraft client) {
        visible = false;
        if (client.gui.screen() instanceof PhoneScreen screen) screen.onClose();
        setBrowserActive(false);
    }
    public static boolean handVisible() {
        Minecraft game = Minecraft.getInstance();
        return visible && game.player != null && game.gui.screen() == null
                && game.options.getCameraType().isFirstPerson() && !game.player.isScoping();
    }
    private static void setBrowserActive(boolean active) {
        if (active == browserActive) return;
        browserActive = active;
        if (active) BROWSER.show();
        else BROWSER.send(new BrowserEvent(BrowserEvent.HIDE, 0));
    }
    static void changeChrome(Minecraft client, Path dir, Path selected) {
        TEXTURE.close();
        BROWSER.changeChrome(dir, selected);
        client.gui.setScreen(new PhoneScreen());
    }

    static void clearSession(Minecraft client) {
        TEXTURE.close();
        BROWSER.clearSession(() -> client.execute(() -> client.gui.hud.setOverlayMessage(
                Component.translatable("tiktokmod.session_cleared"), false)));
    }

    static boolean updateTexture() {
        if (!visible || !(Minecraft.getInstance().gui.screen() instanceof PhoneScreen || handVisible())) return false;
        lastDraw = System.nanoTime();
        return TEXTURE.update(BROWSER.frames());
    }
}
