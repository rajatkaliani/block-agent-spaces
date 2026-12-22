package dev.blockagentspaces.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** A button drawn in our own style: a rounded surface that lightens under the pointer, with a ring when it has focus. */
final class FlatButton extends Button {
    FlatButton(int x, int y, int w, int h, String label, OnPress onPress) {
        super(x, y, w, h, Component.literal(label), onPress, DEFAULT_NARRATION);
    }

    @Override protected void extractContents(GuiGraphicsExtractor g, int mx, int my, float delta) {
        var font = net.minecraft.client.Minecraft.getInstance().font;
        boolean lit = active && isHoveredOrFocused();
        Ui.card(g, getX(), getY(), getWidth(), getHeight(), !active ? 0x0CFFFFFF : lit ? 0x38FFFFFF : 0x1CFFFFFF);
        Ui.frame(g, getX(), getY(), getWidth(), getHeight(), isFocused() ? 0xB0C9A24A : Ui.EDGE);
        String label = Ui.clip(font, getMessage().getString(), getWidth() - 8);
        Ui.text(g, font, label, getX() + (getWidth() - Ui.width(font, label)) / 2, getY() + (getHeight() - 8) / 2, active ? Ui.TEXT : Ui.FAINT);
    }
}
