package com.jstn9.tiktokmod.client;

import com.jstn9.tiktokmod.browser.BrowserEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.components.Button;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.HashSet;
import java.util.Set;

import static com.jstn9.tiktokmod.browser.PhoneConfig.*;
import static com.mojang.blaze3d.platform.InputConstants.*;
import static java.awt.event.KeyEvent.*;

final class PhoneScreen extends Screen {
    private static final Component SIGN_IN = Component.translatable("tiktokmod.sign_in");
    private static final Component CANCEL_LOGIN = Component.translatable("tiktokmod.login_cancel");

    private int left, top, w, h, bezel, buttons, mouseX, mouseY;
    private Button login, clearSession, chromePath, reload, decoder;
    private boolean hovering;
    private String cachedStatus = "";
    private Component cachedStatusText;
    private final Set<Integer> shortcuts = new HashSet<>();
    private final Set<Integer> heldKeys = new HashSet<>();

    PhoneScreen() { super(Component.translatable("key.category.tiktokmod.phone")); }

    @Override protected void init() {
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
            minecraft.gui.setScreen(new ChromeSetupScreen(dir, PhoneKeys.INTERACT, true));
        }).bounds(start, 22, buttonWidth, 18).build();
        reload = Button.builder(Component.translatable("tiktokmod.reload"),
                button -> send(new BrowserEvent(BrowserEvent.RELOAD, 0))).bounds(right, 22, buttonWidth, 18).build();
        decoder = Button.builder(decoderLabel(), button -> TiktokmodClient.BROWSER.toggleDecoder(
                FabricLoader.getInstance().getGameDir().resolve("tiktokmod")))
                .bounds(start, 42, 2 * buttonWidth + 4, 18).build();
        float scale = Math.min((width - 4) / BODY_WIDTH_MM, (height - 66) / BODY_HEIGHT_MM);
        bezel = Math.max(1, Math.round(scale * BEZEL_MM));
        h = Math.max(1, Math.round(scale * (BODY_HEIGHT_MM - 2 * BEZEL_MM)));
        w = Math.max(1, Math.round(h * (float) WIDTH / HEIGHT));
        left = (width - w) / 2;
        top = 62 + (height - 62 - h) / 2;
        minecraft.onTextInputFocusChange(this, true);
        send(new BrowserEvent(BrowserEvent.FOCUS, 0));
    }
    private static final Component CPU_LABEL = Component.translatable("tiktokmod.decoder_cpu");
    private static final Component AUTO_LABEL = Component.translatable("tiktokmod.decoder_auto");

    private Component decoderLabel() {
        return TiktokmodClient.BROWSER.softwareDecode() ? CPU_LABEL : AUTO_LABEL;
    }

    private void confirmClearSession() {
        minecraft.gui.setScreen(new ConfirmScreen(confirmed -> {
            minecraft.gui.setScreen(new PhoneScreen());
            if (confirmed) TiktokmodClient.clearSession(minecraft);
        }, Component.translatable("tiktokmod.session_clear"),
                Component.translatable("tiktokmod.session_confirm"),
                Component.translatable("tiktokmod.session_clear"), Component.translatable("gui.cancel")) {
            @Override public boolean isPauseScreen() { return false; }
        });
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean isInputCaptured() { return true; }
    @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float tick) {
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
        decoder.extractRenderState(g, x, y, tick);
        login.extractRenderState(g, x, y, tick);
        clearSession.extractRenderState(g, x, y, tick);
        chromePath.extractRenderState(g, x, y, tick);
        reload.extractRenderState(g, x, y, tick);
        g.fill(left-bezel, top-bezel, left+w+bezel, top+h+bezel, 0xff343840);
        g.fill(left, top, left+w, top+h, 0xff15171e);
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
    }

    @Override public boolean keyPressed(KeyEvent key) {
        if (key.key() == KEY_ESCAPE) { onClose(); return true; }
        var buffer = TiktokmodClient.BROWSER.frames();
        boolean typing = buffer != null && buffer.editing() && key.keycode() >= 32 && key.keycode() < 0x40000000;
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
            case KEY_LGUI, KEY_RGUI -> VK_META;
            default -> {
                if (key.key() >= KEY_F1 && key.key() <= KEY_F12) yield VK_F1 + key.key() - KEY_F1;
                yield Character.isValidCodePoint(key.keycode()) ? getExtendedKeyCodeForChar(key.keycode()) : VK_UNDEFINED;
            }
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
        if (!TiktokmodClient.BROWSER.busy()
                && (clearSession.mouseClicked(mouse, twice) || chromePath.mouseClicked(mouse, twice)
                    || decoder.mouseClicked(mouse, twice) || reload.mouseClicked(mouse, twice))) return true;
        for (var action : PhoneKeys.values()) {
            if (action.binding.matchesMouse(mouse)) { TiktokmodClient.activate(minecraft, action); return true; }
        }
        if (!inside(mouse.x(), mouse.y()) || mouse.button() < 1 || mouse.button() > 3) return true;
        buttons |= InputEvent.getMaskForButton(mouse.button());
        mouse(MouseEvent.MOUSE_PRESSED, mouse, twice ? 2 : 1);
        return true;
    }

    @Override public boolean mouseReleased(MouseButtonEvent mouse) {
        if (mouse.button() < 1 || mouse.button() > 3) return true;
        int mask = InputEvent.getMaskForButton(mouse.button());
        if ((buttons & mask) != 0) {
            buttons &= ~mask;
            mouse(MouseEvent.MOUSE_RELEASED, mouse, 1);
        }
        return true;
    }

    private void mouse(int type, MouseButtonEvent mouse, int count) {
        locate(mouse.x(), mouse.y());
        send(new BrowserEvent(BrowserEvent.MOUSE, type, mouseX, mouseY, mouse.button(),
                buttons | modifiers(mouse.modifiers()), count));
    }

    @Override public void mouseMoved(double x, double y) {
        if (buttons != 0) return; // Minecraft also sends mouseDragged with the active button.
        boolean inside = inside(x, y);
        if (inside || hovering) {
            locate(x, y);
            int type = inside ? MouseEvent.MOUSE_MOVED : MouseEvent.MOUSE_EXITED;
            send(new BrowserEvent(BrowserEvent.MOUSE, type, mouseX, mouseY, 0, buttons, 0));
        }
        hovering = inside;
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        int button = event.button();
        if (button >= 1 && button <= 3 && (buttons & InputEvent.getMaskForButton(button)) != 0) {
            mouse(MouseEvent.MOUSE_DRAGGED, event, 0);
            hovering = inside(event.x(), event.y());
        }
        return true;
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (inside(x,y) && dy != 0) {
            locate(x, y);
            int amount = (int) -Math.copySign(Math.max(1, Math.round(Math.abs(dy))), dy);
            send(new BrowserEvent(BrowserEvent.WHEEL, mouseX, mouseY, amount, buttons, 0, 0));
        }
        return true;
    }
    private boolean inside(double x, double y) { return x >= left && x < left+w && y >= top && y < top+h; }
    private void locate(double x, double y) {
        mouseX = Math.clamp((int)((x-left)*VIEW_WIDTH/w), 0, VIEW_WIDTH-1);
        mouseY = Math.clamp((int)((y-top)*VIEW_HEIGHT/h), 0, VIEW_HEIGHT-1);
    }
    private static void send(BrowserEvent e) { TiktokmodClient.BROWSER.send(e); }

    @Override public void removed() {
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
