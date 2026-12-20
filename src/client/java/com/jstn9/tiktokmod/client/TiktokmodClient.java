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
        PhoneSettings.load();
        PhoneKeys.register();
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            boolean inWorld = client.player != null && client.level != null;
            if (!inWorld && (visible || PhoneAnimator.isShowing())) {
                visible = false;
                PhoneAnimator.resetHidden();
                setBrowserActive(false);
            }
            for (var action : PhoneKeys.values()) {
                while (action.binding.consumeClick()) {
                    if (inWorld && client.gui.screen() == null) activate(client, action);
                }
            }
            if (!visible && PhoneAnimator.isShowing() && !handVisible()) {
                PhoneAnimator.step();
            }
            if (inWorld && (visible || PhoneAnimator.isShowing())) {
                boolean drawn = client.gui.screen() instanceof PhoneScreen
                        || (handVisible() && System.nanoTime() - lastDraw < 250_000_000L);
                setBrowserActive(drawn);
                if (visible) {
                    String status = BROWSER.status();
                    if (!status.isEmpty() && !status.equals(lastStatus))
                        client.gui.hud.setOverlayMessage(Component.translatable("tiktokmod." + status), false);
                    lastStatus = status;
                }
            } else if (inWorld) {
                setBrowserActive(false);
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            visible = false;
            PhoneAnimator.resetHidden();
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
                PhoneAnimator.setTarget(true);
                lastDraw = System.nanoTime();
                setBrowserActive(true);
                lastStatus = "";
            }
            if (action == PhoneKeys.INTERACT) {
                if (client.gui.screen() instanceof PhoneScreen screen) screen.onClose();
                else client.gui.setScreen(new PhoneScreen());
            }
        } else if (visible) {
            if (action == PhoneKeys.NEXT) PhoneAnimator.triggerSwipe(1);
            else if (action == PhoneKeys.PREVIOUS) PhoneAnimator.triggerSwipe(-1);
            else if (action == PhoneKeys.LIKE) PhoneAnimator.triggerLike();
            BROWSER.send(new BrowserEvent(BrowserEvent.TAP_KEY, action.browserKey));
        }
    }
    private static void hide(Minecraft client) {
        visible = false;
        PhoneAnimator.setTarget(false);
        if (client.gui.screen() instanceof PhoneScreen screen) {
            screen.onClose();
        }
        if (client.player == null || client.level == null || !client.options.getCameraType().isFirstPerson()) {
            PhoneAnimator.resetHidden();
            setBrowserActive(false);
        }
    }
    public static boolean handVisible() {
        Minecraft game = Minecraft.getInstance();
        return PhoneAnimator.isShowing() && game.player != null && game.gui.screen() == null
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
        if (!(visible || PhoneAnimator.isShowing())
                || !(Minecraft.getInstance().gui.screen() instanceof PhoneScreen || handVisible())) return false;
        lastDraw = System.nanoTime();
        return TEXTURE.update(BROWSER.frames());
    }
}
