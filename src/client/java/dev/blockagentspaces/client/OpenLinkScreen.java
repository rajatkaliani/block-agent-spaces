package dev.blockagentspaces.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.net.URI;

/** Shows a web address in full before the browser opens it, so a link written by an agent cannot take you somewhere unseen. */
final class OpenLinkScreen extends UiScreen {
    private final Screen from;
    private final String address, host;
    private String note = "";

    OpenLinkScreen(Screen from, String address) {
        super(Component.literal("Open link"));
        this.from = from;
        this.address = address;
        String found;
        try { found = URI.create(address).getHost(); } catch (RuntimeException e) { found = ""; }
        this.host = found == null ? "" : found;
    }

    private int panelW() { return Math.min(380, width - 16); }

    @Override protected void init() {
        int w = panelW(), x = (width - w) / 2, y = height / 2 + 22;
        addRenderableWidget(new FlatButton(x + 10, y, (w - 28) / 3, 18, "Open in browser", b -> open()));
        addRenderableWidget(new FlatButton(x + 14 + (w - 28) / 3, y, (w - 28) / 3, 18, "Copy", b -> copy()));
        addRenderableWidget(new FlatButton(x + 18 + 2 * ((w - 28) / 3), y, (w - 28) / 3, 18, "Back", b -> onClose()));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        arrive(g);
        int w = panelW(), x = (width - w) / 2, y = height / 2 - 62;
        Ui.panel(g, x, y, w, 124);
        Ui.text(g, font, "OPEN THIS IN YOUR BROWSER?", x + 10, y + 9, Ui.BRASS);
        Ui.text(g, font, "It goes to", x + 10, y + 25, Ui.DIM);
        Ui.text(g, font, Ui.clip(font, host, w - 30 - Ui.width(font, "It goes to")), x + 14 + Ui.width(font, "It goes to"), y + 25, Ui.TEXT);
        Ui.wrapped(g, font, address, x + 10, y + 39, w - 20, Ui.FAINT, 4);
        if (!note.isEmpty()) Ui.text(g, font, Ui.clip(font, note, w - 20), x + 10, y + 108, Ui.DIM);
        else {
            int kx = Ui.key(g, font, "Enter", "Open", x + 10, y + 108);
            kx = Ui.key(g, font, "C", "Copy", kx, y + 108);
            Ui.key(g, font, "Esc", "Back", kx, y + 108);
        }
        super.extractRenderState(g, mx, my, delta);
        settle(g);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (event.isConfirmation()) { open(); return true; }
        if (event.key() == InputConstants.KEY_C) { copy(); return true; }
        return super.keyPressed(event);
    }

    private void open() {
        if (Opener.openWeb(address)) onClose();
        else note = "Could not start a browser here. Copy the address instead.";
    }

    private void copy() {
        minecraft.keyboardHandler.setClipboard(address);
        note = "Copied.";
    }

    @Override public void onClose() { minecraft.setScreenAndShow(from); }
}
