package dev.blockagentspaces.client;

import dev.blockagentspaces.links.Links;
import dev.blockagentspaces.team.Looks;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The things in a piece of text that can be opened, as a row of chips to click. A file is only offered when it is
 * really there on this computer, so a chip never promises something that will not open.
 */
final class LinkRow {
    private record Item(Links.Link link, Path file, String label) { }

    static final int HEIGHT = 15;
    private String text, agentId;
    private List<Item> items = List.of();
    private final List<int[]> boxes = new ArrayList<>();
    private String said = "";

    /** Looks through the text once; asking again with the same text costs nothing. */
    void set(String text, String agentId) {
        if (text == null) text = "";
        if (text.equals(this.text) && java.util.Objects.equals(agentId, this.agentId)) return;
        this.text = text;
        this.agentId = agentId;
        List<Item> found = new ArrayList<>();
        for (Links.Link link : Links.find(text, Opener.repoWeb())) {
            if (found.size() >= 4) break;
            if (link.web()) found.add(new Item(link, null, link.label().replaceFirst("^https?://(www\\.)?", "")));
            else {
                Optional<Path> file = Opener.file(link.target(), agentId);
                if (file.isPresent() && found.stream().noneMatch(item -> file.get().equals(item.file()))) found.add(new Item(link, file.get(), link.label()));
            }
        }
        items = found;
    }

    boolean isEmpty() { return items.isEmpty(); }
    /** True when the whole thing is one file that is really here, so the chip can stand in for its name. */
    boolean onlyFile() { return items.size() == 1 && items.getFirst().file() != null; }
    String said() { return said; }

    /** Draws the chips from x, never past x + width. */
    void draw(GuiGraphicsExtractor g, Font font, int x, int y, int width, int mx, int my) {
        boxes.clear();
        int at = x;
        for (Item item : items) {
            String icon = Looks.icon(item.file() == null ? "LINK" : "FILE");
            int room = x + width - at - 20;
            if (room < 40) break;
            String label = Ui.clip(font, item.label(), Math.min(220, room));
            int w = Ui.width(font, label) + 20;
            boolean over = mx >= at && mx < at + w && my >= y && my < y + 13;
            Ui.card(g, at, y, w, 13, over ? 0x38FFFFFF : Ui.SURFACE);
            Ui.frame(g, at, y, w, 13, over ? Ui.alpha(Ui.TEAL, 0.8f) : Ui.EDGE);
            Ui.text(g, font, icon, at + 5, y + 3, Ui.TEAL);
            Ui.text(g, font, label, at + 15, y + 3, over ? Ui.TEXT : Ui.DIM);
            boxes.add(new int[] {at, y, w});
            at += w + 4;
        }
    }

    boolean click(double mx, double my, Screen from) {
        for (int i = 0; i < boxes.size(); i++) {
            int[] box = boxes.get(i);
            if (mx >= box[0] && mx < box[0] + box[2] && my >= box[1] && my < box[1] + 13) { open(i, from); return true; }
        }
        return false;
    }

    /** Opens the first one; the keyboard's way in. */
    boolean openFirst(Screen from) {
        if (items.isEmpty()) return false;
        open(0, from);
        return true;
    }

    private void open(int index, Screen from) {
        Item item = items.get(index);
        if (item.file() != null) said = Opener.openFile(item.file(), item.link().line());
        else Opener.askToOpen(from, item.link().target());
    }
}
