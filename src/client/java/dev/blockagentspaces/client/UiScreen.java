package dev.blockagentspaces.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * What every screen of ours shares: the world blurred and dimmed behind it, and a short settle as it opens,
 * so a screen arrives rather than appears. Nothing here changes what a screen says or does.
 */
public abstract class UiScreen extends Screen {
    private final long opened = System.nanoTime();

    protected UiScreen(Component title) { super(title); }

    protected float arrived() { return Ui.ease(opened, 170f); }

    @Override public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
        // No blur: it is a full-screen effect redrawn every frame, and on a laptop short of memory it was a third of
        // the cost of having a screen open. A darker veil keeps the words just as readable.
        g.fill(0, 0, width, height, Ui.alpha(backdrop(), arrived()));
    }

    /** The veil over the world; a full-screen view asks for a darker one. */
    protected int backdrop() { return Ui.DIMMER; }

    /** Call before drawing: while the screen is arriving, everything drawn until {@link #settle} rises into place. */
    protected void arrive(GuiGraphicsExtractor g) {
        began = System.nanoTime();
        float e = arrived();
        g.pose().pushMatrix();
        if (e < 1f) {
            float scale = 0.965f + 0.035f * e;
            g.pose().translate(width / 2f, height / 2f + (1f - e) * 8f);
            g.pose().scale(scale, scale);
            g.pose().translate(-width / 2f, -height / 2f);
        }
    }

    protected void settle(GuiGraphicsExtractor g) {
        g.pose().popMatrix();
        ownNanos += System.nanoTime() - began;
        ownFrames++;
    }

    private static long began, ownNanos, ownFrames;

    /** Microseconds per frame our own screens spent working out what to draw since this was last asked. For measuring. */
    public static long ownMicrosPerFrame() {
        long each = ownFrames == 0 ? 0 : ownNanos / ownFrames / 1000;
        ownNanos = 0; ownFrames = 0;
        return each;
    }

    @Override public boolean isPauseScreen() { return false; }
}
