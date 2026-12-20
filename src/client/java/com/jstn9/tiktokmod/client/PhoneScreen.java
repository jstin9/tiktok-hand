package com.jstn9.tiktokmod.client;

import com.jstn9.tiktokmod.browser.BrowserEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

import static com.jstn9.tiktokmod.browser.PhoneConfig.*;
import static com.mojang.blaze3d.platform.InputConstants.*;
import static java.awt.event.KeyEvent.*;

final class PhoneScreen extends Screen {
    private static final Component SIGN_IN = Component.translatable("tiktokmod.sign_in");
    private static final Component CANCEL_LOGIN = Component.translatable("tiktokmod.login_cancel");
    private static final Component PANEL_TITLE = Component.translatable("tiktokmod.panel_title");
    private static final Component SETTINGS_OPEN = Component.translatable("tiktokmod.settings");
    private static final Component SETTINGS_CLOSE = Component.translatable("tiktokmod.settings_close");

    private int left, top, w, h, bezel, buttons, mouseX, mouseY;
    private int panelX, panelY, panelW, panelH;
    private boolean widePanel, settingsOverlayOpen, settingsDirty;
    private Button login, clearSession, chromePath, reload, decoder, settingsToggle, stabilizeButton, caseButton, resetHand;
    private PhoneSlider volumeSlider, scaleSlider, offsetXSlider, offsetYSlider;
    private List<PhoneSlider> sliders = List.of();
    private PhoneSlider activeSlider;
    private boolean hovering;
    private String cachedStatus = "";
    private Component cachedStatusText;
    private final Set<Integer> shortcuts = new HashSet<>();
    private final Set<Integer> heldKeys = new HashSet<>();

    PhoneScreen() { super(Component.translatable("key.category.tiktokmod.phone")); }

    @Override protected void init() {
        float scale = Math.min((width - 4) / BODY_WIDTH_MM, (height - 66) / BODY_HEIGHT_MM);
        bezel = Math.max(1, Math.round(scale * BEZEL_MM));
        h = Math.max(1, Math.round(scale * (BODY_HEIGHT_MM - 2 * BEZEL_MM)));
        w = Math.max(1, Math.round(h * (float) WIDTH / HEIGHT));
        left = (width - w) / 2;
        top = 62 + (height - 62 - h) / 2;

        int rightSpace = width - (left + w + bezel);
        widePanel = rightSpace >= 134;
        if (widePanel) settingsOverlayOpen = false;

        int buttonWidth = Math.min((width - 12) / 2, 150);
        int start = (width - 2 * buttonWidth - 4) / 2;
        int right = start + buttonWidth + 4;
        login = Button.builder(SIGN_IN, button -> {
            var browser = TiktokmodClient.BROWSER;
            if (browser.loggingIn()) browser.cancelLogin();
            else browser.openLogin();
        }).bounds(start, 2, buttonWidth, 18).build();
        clearSession = Button.builder(Component.translatable("tiktokmod.session_clear"), button -> confirmClearSession())
                .bounds(right, 2, buttonWidth, 18).build();
        chromePath = Button.builder(Component.translatable("tiktokmod.path_button"), button -> {
            var dir = FabricLoader.getInstance().getGameDir().resolve("tiktokmod");
            TiktokmodClient.openScreen(minecraft, new ChromeSetupScreen(dir, PhoneKeys.INTERACT, true));
        }).bounds(start, 22, buttonWidth, 18).build();
        reload = Button.builder(Component.translatable("tiktokmod.reload"),
                button -> send(new BrowserEvent(BrowserEvent.RELOAD, 0))).bounds(right, 22, buttonWidth, 18).build();
        if (widePanel) {
            decoder = Button.builder(decoderLabel(), button -> TiktokmodClient.BROWSER.toggleDecoder(
                    FabricLoader.getInstance().getGameDir().resolve("tiktokmod")))
                    .bounds(start, 42, 2 * buttonWidth + 4, 18).build();
            settingsToggle = null;
        } else {
            int toggleW = Math.min(84, buttonWidth);
            int decW = 2 * buttonWidth + 4 - toggleW - 4;
            decoder = Button.builder(decoderLabel(), button -> TiktokmodClient.BROWSER.toggleDecoder(
                    FabricLoader.getInstance().getGameDir().resolve("tiktokmod")))
                    .bounds(start, 42, decW, 18).build();
            settingsToggle = Button.builder(settingsOverlayOpen ? SETTINGS_CLOSE : SETTINGS_OPEN,
                    button -> settingsOverlayOpen = !settingsOverlayOpen)
                    .bounds(start + decW + 4, 42, toggleW, 18).build();
        }

        panelH = 166;
        if (widePanel) {
            panelW = Math.min(148, rightSpace - 12);
            panelX = left + w + bezel + 8;
            panelY = Math.max(64, top + (h - panelH) / 2);
        } else {
            panelW = Math.min(172, width - 16);
            panelX = (width - panelW) / 2;
            panelY = Math.max(64, top + (h - panelH) / 2);
        }

        int sx = panelX + 6;
        int sw = panelW - 12;
        int sy = panelY + 18;
        volumeSlider = new PhoneSlider(sx, sy, sw, 18, PhoneSettings.volume() / 100.0,
                v -> Component.translatable("tiktokmod.volume", Math.round(v * 100)),
                v -> {
                    int pct = (int) Math.round(v * 100);
                    if (pct != PhoneSettings.volume()) {
                        PhoneSettings.setVolume(pct);
                        settingsDirty = true;
                        send(new BrowserEvent(BrowserEvent.VOLUME, pct));
                    }
                });
        scaleSlider = new PhoneSlider(sx, sy + 20, sw, 18,
                norm(PhoneSettings.handScale(), PhoneSettings.MIN_SCALE, PhoneSettings.MAX_SCALE),
                v -> Component.translatable("tiktokmod.hand_scale",
                        Math.round(denorm(v, PhoneSettings.MIN_SCALE, PhoneSettings.MAX_SCALE) * 100)),
                v -> {
                    PhoneSettings.setHandScale(denorm(v, PhoneSettings.MIN_SCALE, PhoneSettings.MAX_SCALE));
                    settingsDirty = true;
                });
        offsetXSlider = new PhoneSlider(sx, sy + 40, sw, 18,
                norm(PhoneSettings.handOffsetX(), PhoneSettings.MIN_OFFSET_X, PhoneSettings.MAX_OFFSET_X),
                v -> Component.translatable("tiktokmod.hand_x",
                        formatOffset(denorm(v, PhoneSettings.MIN_OFFSET_X, PhoneSettings.MAX_OFFSET_X))),
                v -> {
                    PhoneSettings.setHandOffsetX(denorm(v, PhoneSettings.MIN_OFFSET_X, PhoneSettings.MAX_OFFSET_X));
                    settingsDirty = true;
                });
        offsetYSlider = new PhoneSlider(sx, sy + 60, sw, 18,
                norm(PhoneSettings.handOffsetY(), PhoneSettings.MIN_OFFSET_Y, PhoneSettings.MAX_OFFSET_Y),
                v -> Component.translatable("tiktokmod.hand_y",
                        formatOffset(denorm(v, PhoneSettings.MIN_OFFSET_Y, PhoneSettings.MAX_OFFSET_Y))),
                v -> {
                    PhoneSettings.setHandOffsetY(denorm(v, PhoneSettings.MIN_OFFSET_Y, PhoneSettings.MAX_OFFSET_Y));
                    settingsDirty = true;
                });
        stabilizeButton = Button.builder(stabilizeLabel(), button -> {
            PhoneSettings.setStabilize(!PhoneSettings.stabilize());
            PhoneSettings.save();
            button.setMessage(stabilizeLabel());
        }).bounds(sx, sy + 82, sw, 18).build();
        caseButton = Button.builder(caseLabel(), button -> {
            PhoneSettings.setCaseStyle(PhoneSettings.caseStyle().next());
            PhoneSettings.save();
            button.setMessage(caseLabel());
        }).bounds(sx, sy + 102, sw, 18).build();
        resetHand = Button.builder(Component.translatable("tiktokmod.hand_reset"), button -> {
            PhoneSettings.resetHand();
            settingsDirty = false;
            scaleSlider.syncValue(norm(PhoneSettings.handScale(), PhoneSettings.MIN_SCALE, PhoneSettings.MAX_SCALE));
            offsetXSlider.syncValue(norm(PhoneSettings.handOffsetX(), PhoneSettings.MIN_OFFSET_X, PhoneSettings.MAX_OFFSET_X));
            offsetYSlider.syncValue(norm(PhoneSettings.handOffsetY(), PhoneSettings.MIN_OFFSET_Y, PhoneSettings.MAX_OFFSET_Y));
        }).bounds(sx, sy + 124, sw, 18).build();
        sliders = List.of(volumeSlider, scaleSlider, offsetXSlider, offsetYSlider);
        activeSlider = null;

        minecraft.onTextInputFocusChange(this, true);
        send(new BrowserEvent(BrowserEvent.FOCUS, 0));
    }

    private boolean panelVisible() { return widePanel || settingsOverlayOpen; }

    private static double norm(float value, float min, float max) {
        return Math.clamp((value - min) / (max - min), 0f, 1f);
    }

    private static float denorm(double unit, float min, float max) {
        return (float) (min + unit * (max - min));
    }

    private static String formatOffset(float value) {
        int units = Math.round(value * 100f);
        return units > 0 ? "+" + units : Integer.toString(units);
    }

    private static final class PhoneSlider extends AbstractSliderButton {
        private final Function<Double, Component> labeler;
        private final Consumer<Double> applier;

        PhoneSlider(int x, int y, int width, int height, double initial,
                    Function<Double, Component> labeler, Consumer<Double> applier) {
            super(x, y, width, height, labeler.apply(initial), initial);
            this.labeler = labeler;
            this.applier = applier;
        }

        void syncValue(double newValue) {
            this.value = Math.clamp(newValue, 0.0, 1.0);
            updateMessage();
        }

        @Override protected void updateMessage() { setMessage(labeler.apply(this.value)); }
        @Override protected void applyValue() { applier.accept(this.value); }
    }
    private static final Component CPU_LABEL = Component.translatable("tiktokmod.decoder_cpu");
    private static final Component AUTO_LABEL = Component.translatable("tiktokmod.decoder_auto");
    private static final Component STABILIZE_ON = Component.translatable("tiktokmod.stabilize_on");
    private static final Component STABILIZE_OFF = Component.translatable("tiktokmod.stabilize_off");

    private Component decoderLabel() {
        return TiktokmodClient.BROWSER.softwareDecode() ? CPU_LABEL : AUTO_LABEL;
    }

    private static Component stabilizeLabel() {
        return PhoneSettings.stabilize() ? STABILIZE_ON : STABILIZE_OFF;
    }

    private static Component caseLabel() {
        return Component.translatable("tiktokmod.case",
                Component.translatable("tiktokmod.case." + PhoneSettings.caseStyle().key));
    }

    private void confirmClearSession() {
        TiktokmodClient.openScreen(minecraft, new ConfirmScreen(confirmed -> {
            TiktokmodClient.openScreen(minecraft, new PhoneScreen());
            if (confirmed) TiktokmodClient.clearSession(minecraft);
        }, Component.translatable("tiktokmod.session_clear"),
                Component.translatable("tiktokmod.session_confirm"),
                Component.translatable("tiktokmod.session_clear"), Component.translatable("gui.cancel")) {
            @Override public boolean isPauseScreen() { return false; }
        });
    }

    @Override public boolean isPauseScreen() { return false; }
    //? if >=26.3 {
    @Override public boolean isInputCaptured() { return true; }
    //?}

    //? if >=26.4 {
    /*private static void drawWidget(AbstractWidget widget, GuiGraphicsExtractor g, int x, int y, float tick) {
        widget.extractRenderState(g);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g) {
        renderPhone(g, 0, 0, 0f);
    }*/
    //?} else {
    private static void drawWidget(AbstractWidget widget, GuiGraphicsExtractor g, int x, int y, float tick) {
        widget.extractRenderState(g, x, y, tick);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float tick) {
        renderPhone(g, x, y, tick);
    }
    //?}

    private void renderPhone(GuiGraphicsExtractor g, int x, int y, float tick) {
        var browser = TiktokmodClient.BROWSER;
        boolean busy = browser.busy();
        boolean loggingIn = browser.loggingIn();
        login.active = !busy || loggingIn;
        Component loginLabel = loggingIn ? CANCEL_LOGIN : SIGN_IN;
        if (login.getMessage() != loginLabel) login.setMessage(loginLabel);
        clearSession.active = !busy;
        chromePath.active = !busy;
        reload.active = !busy;
        decoder.active = !busy;
        Component decoderText = decoderLabel();
        if (decoder.getMessage() != decoderText) decoder.setMessage(decoderText);
        drawWidget(decoder, g, x, y, tick);
        if (settingsToggle != null) {
            Component toggleText = settingsOverlayOpen ? SETTINGS_CLOSE : SETTINGS_OPEN;
            if (settingsToggle.getMessage() != toggleText) settingsToggle.setMessage(toggleText);
            drawWidget(settingsToggle, g, x, y, tick);
        }
        drawWidget(login, g, x, y, tick);
        drawWidget(clearSession, g, x, y, tick);
        drawWidget(chromePath, g, x, y, tick);
        drawWidget(reload, g, x, y, tick);
        var style = PhoneSettings.caseStyle();
        if (style.neonAccent) {
            int outer = bezel + 1;
            g.fill(left - outer, top - outer, left + w + outer, top + h + outer, 0xff161920);
            g.fill(left - outer, top - outer, left + w + outer, top - outer + 2, 0xff25f4ee);
            g.fill(left - outer, top - outer, left - outer + 2, top + h + outer, 0xff25f4ee);
            g.fill(left - outer, top + h + outer - 2, left + w + outer, top + h + outer, 0xfffe2c55);
            g.fill(left + w + outer - 2, top - outer, left + w + outer, top + h + outer, 0xfffe2c55);
        } else {
            g.fill(left - bezel, top - bezel, left + w + bezel, top + h + bezel, style.rim);
        }
        g.fill(left, top, left + w, top + h, 0xff15171e);
        boolean frame = TiktokmodClient.updateTexture();
        if (frame && !loggingIn) g.blit(PhoneTexture.ID, left, top, left+w, top+h, 0, 1, 0, 1);
        var status = browser.status();
        if ((!frame || !status.equals("loading")) && !status.isEmpty()) {
            if (frame && !loggingIn) g.fill(left, top, left + w, top + h, 0xcc15171e);
            if (!status.equals(cachedStatus)) {
                cachedStatus = status;
                cachedStatusText = Component.translatable("tiktokmod." + status);
            }
            g.textWithWordWrap(font, cachedStatusText,
                    left+5, height/2-10, Math.max(1, w-10), -1, true);
        }
        if (panelVisible()) {
            int bg = widePanel ? 0xb81a1d24 : 0xeb1a1d24;
            g.fill(panelX - 1, panelY - 1, panelX + panelW + 1, panelY + panelH + 1, 0xff343840);
            g.fill(panelX, panelY, panelX + panelW, panelY + panelH, bg);
            g.textWithWordWrap(font, PANEL_TITLE, panelX + 6, panelY + 5, panelW - 12, -1, true);
            for (var slider : sliders) drawWidget(slider, g, x, y, tick);
            drawWidget(stabilizeButton, g, x, y, tick);
            drawWidget(caseButton, g, x, y, tick);
            drawWidget(resetHand, g, x, y, tick);
        }
    }

    @Override public boolean keyPressed(KeyEvent key) {
        if (key.key() == KEY_ESCAPE) { onClose(); return true; }
        var buffer = TiktokmodClient.BROWSER.frames();
        //? if >=26.3 {
        boolean typing = buffer != null && buffer.editing() && key.keycode() >= 32 && key.keycode() < 0x40000000;
        //?} else {
        /*boolean typing = buffer != null && buffer.editing() && key.key() >= 32 && key.key() < 256;*/
        //?}
        for (var action : PhoneKeys.values()) {
            if (action.binding.matches(key) && !typing) {
                if (shortcuts.add(key.key())) TiktokmodClient.activate(minecraft, action);
                return true;
            }
        }
        int code = awtKey(key);
        if (code != VK_UNDEFINED) {
            heldKeys.add(code);
            send(new BrowserEvent(BrowserEvent.KEY, KEY_PRESSED, code, modifiers(key.modifiers()), 0, 0, 0));
        }
        return true;
    }

    @Override public boolean keyReleased(KeyEvent key) {
        if (shortcuts.remove(key.key())) return true;
        int code = awtKey(key);
        if (heldKeys.remove(code)) send(new BrowserEvent(BrowserEvent.KEY, KEY_RELEASED, code, modifiers(key.modifiers()), 0, 0, 0));
        return true;
    }

    @Override public boolean charTyped(CharacterEvent text) {
        if (shortcuts.isEmpty() && !Character.isISOControl(text.codepoint())) send(new BrowserEvent(BrowserEvent.TEXT, text.codepoint()));
        return true;
    }

    private static int awtKey(KeyEvent key) {
        return switch (key.key()) {
            case KEY_RETURN, KEY_NUMPADENTER -> VK_ENTER;
            case KEY_TAB -> VK_TAB;
            case KEY_LEFT -> VK_LEFT;
            case KEY_RIGHT -> VK_RIGHT;
            case KEY_UP -> VK_UP;
            case KEY_DOWN -> VK_DOWN;
            case KEY_BACKSPACE -> VK_BACK_SPACE;
            case KEY_DELETE -> VK_DELETE;
            case KEY_HOME -> VK_HOME;
            case KEY_END -> VK_END;
            case KEY_PAGEUP -> VK_PAGE_UP;
            case KEY_PAGEDOWN -> VK_PAGE_DOWN;
            case KEY_LCONTROL, KEY_RCONTROL -> VK_CONTROL;
            case KEY_LSHIFT, KEY_RSHIFT -> VK_SHIFT;
            case KEY_LALT, KEY_RALT -> VK_ALT;
            //? if >=26.3 {
            case KEY_LGUI, KEY_RGUI -> VK_META;
            default -> {
                if (key.key() >= KEY_F1 && key.key() <= KEY_F12) yield VK_F1 + key.key() - KEY_F1;
                yield Character.isValidCodePoint(key.keycode()) ? getExtendedKeyCodeForChar(key.keycode()) : VK_UNDEFINED;
            }
            //?} else {
            /*case KEY_LSUPER, KEY_RSUPER -> VK_META;
            default -> {
                if (key.key() >= KEY_F1 && key.key() <= KEY_F12) yield VK_F1 + key.key() - KEY_F1;
                yield key.key() >= 32 && key.key() < 256 ? getExtendedKeyCodeForChar(key.key()) : VK_UNDEFINED;
            }*/
            //?}
        };
    }

    private static int modifiers(int mod) {
        int result = 0;
        if ((mod & MOD_SHIFT) != 0) result |= InputEvent.SHIFT_DOWN_MASK;
        if ((mod & MOD_CONTROL) != 0) result |= InputEvent.CTRL_DOWN_MASK;
        if ((mod & MOD_ALT) != 0) result |= InputEvent.ALT_DOWN_MASK;
        if ((mod & MOD_SUPER) != 0) result |= InputEvent.META_DOWN_MASK;
        return result;
    }

    @Override public boolean mouseClicked(MouseButtonEvent mouse, boolean twice) {
        if (login.mouseClicked(mouse, twice)) return true;
        if (settingsToggle != null && settingsToggle.mouseClicked(mouse, twice)) return true;
        if (!TiktokmodClient.BROWSER.busy()
                && (clearSession.mouseClicked(mouse, twice) || chromePath.mouseClicked(mouse, twice)
                    || decoder.mouseClicked(mouse, twice) || reload.mouseClicked(mouse, twice))) return true;
        if (panelVisible()) {
            if (stabilizeButton.mouseClicked(mouse, twice)
                    || caseButton.mouseClicked(mouse, twice)
                    || resetHand.mouseClicked(mouse, twice)) return true;
            for (var slider : sliders) {
                if (slider.mouseClicked(mouse, twice)) {
                    activeSlider = slider;
                    return true;
                }
            }
            if (!widePanel && insidePanel(mouse.x(), mouse.y())) return true;
        }
        for (var action : PhoneKeys.values()) {
            if (action.binding.matchesMouse(mouse)) { TiktokmodClient.activate(minecraft, action); return true; }
        }
        int button = awtButton(mouse.button());
        if (!inside(mouse.x(), mouse.y()) || button == 0) return true;
        buttons |= InputEvent.getMaskForButton(button);
        mouse(MouseEvent.MOUSE_PRESSED, mouse, button, twice ? 2 : 1);
        return true;
    }

    @Override public boolean mouseReleased(MouseButtonEvent mouse) {
        if (activeSlider != null) {
            activeSlider.mouseReleased(mouse);
            activeSlider = null;
            if (settingsDirty) {
                PhoneSettings.save();
                settingsDirty = false;
            }
            return true;
        }
        int button = awtButton(mouse.button());
        if (button == 0) return true;
        int mask = InputEvent.getMaskForButton(button);
        if ((buttons & mask) != 0) {
            buttons &= ~mask;
            mouse(MouseEvent.MOUSE_RELEASED, mouse, button, 1);
        }
        return true;
    }

    private static int awtButton(int mcButton) {
        return switch (mcButton) {
            case MOUSE_BUTTON_LEFT -> 1;
            case MOUSE_BUTTON_MIDDLE -> 2;
            case MOUSE_BUTTON_RIGHT -> 3;
            default -> 0;
        };
    }

    private void mouse(int type, MouseButtonEvent mouse, int button, int count) {
        locate(mouse.x(), mouse.y());
        send(new BrowserEvent(BrowserEvent.MOUSE, type, mouseX, mouseY, button,
                buttons | modifiers(mouse.modifiers()), count));
    }

    @Override public void mouseMoved(double x, double y) {
        if (buttons != 0 || activeSlider != null) return; // Minecraft also sends mouseDragged with the active button.
        boolean inside = inside(x, y) && !(!widePanel && settingsOverlayOpen && insidePanel(x, y));
        if (inside || hovering) {
            locate(x, y);
            int type = inside ? MouseEvent.MOUSE_MOVED : MouseEvent.MOUSE_EXITED;
            send(new BrowserEvent(BrowserEvent.MOUSE, type, mouseX, mouseY, 0, buttons, 0));
        }
        hovering = inside;
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (activeSlider != null) {
            activeSlider.mouseDragged(event, dx, dy);
            return true;
        }
        int button = awtButton(event.button());
        if (button != 0 && (buttons & InputEvent.getMaskForButton(button)) != 0) {
            mouse(MouseEvent.MOUSE_DRAGGED, event, button, 0);
            hovering = inside(event.x(), event.y());
        }
        return true;
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (!widePanel && settingsOverlayOpen && insidePanel(x, y)) return true;
        if (inside(x,y) && dy != 0) {
            locate(x, y);
            int amount = (int) -Math.copySign(Math.max(1, Math.round(Math.abs(dy))), dy);
            send(new BrowserEvent(BrowserEvent.WHEEL, mouseX, mouseY, amount, buttons, 0, 0));
        }
        return true;
    }
    private boolean insidePanel(double x, double y) {
        return x >= panelX && x < panelX + panelW && y >= panelY && y < panelY + panelH;
    }
    private boolean inside(double x, double y) { return x >= left && x < left+w && y >= top && y < top+h; }
    private void locate(double x, double y) {
        mouseX = Math.clamp((int)((x-left)*VIEW_WIDTH/w), 0, VIEW_WIDTH-1);
        mouseY = Math.clamp((int)((y-top)*VIEW_HEIGHT/h), 0, VIEW_HEIGHT-1);
    }
    private static void send(BrowserEvent e) { TiktokmodClient.BROWSER.send(e); }

    @Override public void removed() {
        if (settingsDirty) {
            PhoneSettings.save();
            settingsDirty = false;
        }
        for (int key : heldKeys) send(new BrowserEvent(BrowserEvent.KEY, KEY_RELEASED, key, 0, 0, 0, 0));
        for (int i = 1; i <= 3; i++) {
            if ((buttons & InputEvent.getMaskForButton(i)) != 0)
                send(new BrowserEvent(BrowserEvent.MOUSE, MouseEvent.MOUSE_RELEASED, mouseX, mouseY, i, 0, 1));
        }
        minecraft.onTextInputFocusChange(this, false);
        send(new BrowserEvent(BrowserEvent.BLUR, 0));
        super.removed();
    }
}
