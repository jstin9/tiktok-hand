package com.jstn9.tiktokmod.client;

import com.jstn9.tiktokmod.browser.ChromeLogin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
//? if >=26.3 {
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.system.MemoryUtil;
//?} else {
/*import org.lwjgl.util.tinyfd.TinyFileDialogs;*/
//?}
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Path;

final class ChromeSetupScreen extends Screen {
    private static long nextRequest;
    //? if >=26.3 {
    // One native callback for the client lifetime. SDL may call it on another thread.
    private static final SDL_DialogFileCallback FILE_CHOSEN = SDL_DialogFileCallback.create((request, files, filter) -> {
        long first = files == 0 ? 0 : MemoryUtil.memGetAddress(files);
        // Copy the selected path before returning because SDL owns the file list.
        String selected = first == 0 ? null : MemoryUtil.memUTF8(first);
        finishDialog(request, selected, files == 0);
    });
    //?}

    private static void finishDialog(long request, String selected, boolean failed) {
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> {
            if (!(TiktokmodClient.currentScreen(client) instanceof ChromeSetupScreen setup) || setup.pendingRequest != request) return;
            setup.pendingRequest = 0;
            setup.browse.active = true;
            if (selected != null) {
                setup.path.setValue(selected);
                setup.error = null;
            } else if (failed) {
                setup.error = Component.translatable("tiktokmod.dialog_error");
            }
        });
    }
    private long pendingRequest;
    private Button browse;
    private final Path dir;
    private final PhoneKeys action;
    private final boolean editing;
    private EditBox path;
    private Component error;

    ChromeSetupScreen(Path dir, PhoneKeys action) {
        this(dir, action, false);
    }

    ChromeSetupScreen(Path dir, PhoneKeys action, boolean editing) {
        super(Component.translatable("tiktokmod.setup"));
        this.dir = dir;
        this.action = action;
        this.editing = editing;
    }

    @Override protected void init() {
        int w = Math.min(width - 16, 400);
        int x = (width - w) / 2;
        int y = fieldY(w);
        String previous = path == null ? initialPath() : path.getValue();
        path = addRenderableWidget(new EditBox(font, x, y, w - 84, 20, Component.translatable("tiktokmod.path")));
        path.setMaxLength(4096);
        path.setValue(previous);
        setInitialFocus(path);
        browse = addRenderableWidget(Button.builder(Component.translatable("tiktokmod.browse"), button -> {
            pendingRequest = ++nextRequest;
            button.active = false;
            //? if >=26.3 {
            SDLDialog.SDL_ShowOpenFileDialog(FILE_CHOSEN, pendingRequest, minecraft.getWindow().handle(),
                    null, path.getValue(), false);
            //?} else {
            /*long request = pendingRequest;
            String initial = path.getValue();
            String title = getTitle().getString();
            Thread.startVirtualThread(() -> {
                try {
                    String selected = TinyFileDialogs.tinyfd_openFileDialog(title, initial, null, null, false);
                    finishDialog(request, selected, false);
                } catch (Throwable failure) {
                    finishDialog(request, null, true);
                }
            });*/
            //?}
        }).bounds(x + w - 80, y, 80, 20).build());
        browse.active = pendingRequest == 0;
        addRenderableWidget(Button.builder(Component.translatable("tiktokmod.use"), b -> confirm())
                .bounds(x, y + 26, w / 2 - 2, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> onClose())
                .bounds(x + w / 2 + 2, y + 26, w / 2 - 2, 20).build());
    }

    private String initialPath() {
        try {
            String saved = ChromeLogin.savedPath(dir);
            if (!saved.isEmpty()) return saved;
        } catch (IOException unreadable) {
            error = Component.translatable("tiktokmod.path_read_error");
        }
        return ChromeLogin.suggestedPath();
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void onClose() {
        if (editing) TiktokmodClient.openScreen(minecraft, new PhoneScreen());
        else super.onClose();
    }

    private void confirm() {
        Path selected = ChromeLogin.executable(path.getValue().strip());
        if (selected == null) {
            error = ChromeLogin.isFlatpak() && !ChromeLogin.canSpawnOnHost()
                    ? Component.translatable("tiktokmod.flatpak_permission")
                    : Component.translatable("tiktokmod.runtime");
            return;
        }
        if (editing) {
            TiktokmodClient.changeChrome(minecraft, dir, selected);
            return;
        }
        try {
            ChromeLogin.savePath(dir, selected);
        } catch (IOException e) {
            error = Component.translatable("tiktokmod.save_error");
            return;
        }
        onClose();
        TiktokmodClient.activate(minecraft, action);
    }

    private Component hints() {
        return Component.translatable("tiktokmod.disclosure").append("\n\n")
                .append(Component.translatable("tiktokmod.path_hints"));
    }

    private int textHeight(int w) {
        return font.split(hints(), w).size() * font.lineHeight;
    }

    private int fieldY(int w) {
        return Math.max(24 + textHeight(w), (height + textHeight(w) - 40) / 2);
    }

    //? if >=26.4 {
    /*@Override public void extractRenderState(GuiGraphicsExtractor g) {
        super.extractRenderState(g);*/
    //?} else {
    @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float tick) {
        super.extractRenderState(g, x, y, tick);
    //?}
        int w = Math.min(width - 16, 400);
        int left = (width - w) / 2;
        int field = fieldY(w);
        int top = field - textHeight(w) - 6;
        g.textWithWordWrap(font, getTitle(), left, top - 14, w, -1, true);
        g.textWithWordWrap(font, hints(), left, top, w, -1, true);
        if (error != null) g.textWithWordWrap(font, error, left, field + 50, w, 0xffff9999, true);
    }
}
