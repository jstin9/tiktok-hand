package com.jstn9.tiktokmod.client;

import com.jstn9.tiktokmod.browser.BrowserEvent;
import com.jstn9.tiktokmod.browser.ChromeLogin;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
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
                    if (inWorld && currentScreen(client) == null) activate(client, action);
                }
            }
            if (!visible && PhoneAnimator.isShowing() && !handVisible()) {
                PhoneAnimator.step();
            }
            if (inWorld && (visible || PhoneAnimator.isShowing())) {
                boolean drawn = currentScreen(client) instanceof PhoneScreen
                        || (handVisible() && System.nanoTime() - lastDraw < 250_000_000L);
                setBrowserActive(drawn);
                if (visible) {
                    String status = BROWSER.status();
                    if (!status.isEmpty() && !status.equals(lastStatus))
                        showOverlay(client, Component.translatable("tiktokmod." + status));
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
                    openScreen(client, new ChromeSetupScreen(dir, action));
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
                if (currentScreen(client) instanceof PhoneScreen screen) screen.onClose();
                else openScreen(client, new PhoneScreen());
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
        if (currentScreen(client) instanceof PhoneScreen screen) {
            screen.onClose();
        }
        if (client.player == null || client.level == null || !client.options.getCameraType().isFirstPerson()) {
            PhoneAnimator.resetHidden();
            setBrowserActive(false);
        }
    }
    public static boolean handVisible() {
        Minecraft game = Minecraft.getInstance();
        return PhoneAnimator.isShowing() && game.player != null && currentScreen(game) == null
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
        openScreen(client, new PhoneScreen());
    }

    static void clearSession(Minecraft client) {
        TEXTURE.close();
        BROWSER.clearSession(() -> client.execute(() -> showOverlay(client,
                Component.translatable("tiktokmod.session_cleared"))));
    }

    static boolean updateTexture() {
        if (!(visible || PhoneAnimator.isShowing())
                || !(currentScreen(Minecraft.getInstance()) instanceof PhoneScreen || handVisible())) return false;
        lastDraw = System.nanoTime();
        return TEXTURE.update(BROWSER.frames());
    }

    static Screen currentScreen(Minecraft client) {
        //? if >=26.2 {
        return client.gui.screen();
        //?} else {
        /*return client.screen;*/
        //?}
    }

    static void openScreen(Minecraft client, Screen screen) {
        //? if >=26.2 {
        client.gui.setScreen(screen);
        //?} else {
        /*client.setScreen(screen);*/
        //?}
    }

    static void showOverlay(Minecraft client, Component message) {
        //? if >=26.2 {
        client.gui.hud.setOverlayMessage(message, false);
        //?} else {
        /*client.gui.setOverlayMessage(message, false);*/
        //?}
    }
}
