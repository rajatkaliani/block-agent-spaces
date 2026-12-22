package dev.blockagentspaces.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.blockagentspaces.network.TeamPayloads;
import dev.blockagentspaces.team.Looks;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Give an agent work without remembering a command: type what should be done, press Enter.
 * The arrow keys or Tab choose who; a free agent is suggested, and new agents are one row away.
 */
final class GiveWorkScreen extends Screen {
    private static final int ROW = 13, TAB_KEY = InputConstants.KEY_TAB;

    private record Target(String agentId, String provider, String label, String note, String icon, int colour, boolean ready) { }

    private final String preferredAgent;
    private EditBox task;
    private List<Target> targets = List.of();
    private int selected = -1;
    private int scroll;
    private String refusal = "";

    GiveWorkScreen(String preferredAgent) {
        super(Component.literal("Give work"));
        this.preferredAgent = preferredAgent == null ? "" : preferredAgent;
    }

    private int panelW() { return Math.min(380, width - 16); }
    private int panelX() { return (width - panelW()) / 2; }
    private int panelY() { return Math.max(6, height / 2 - 112); }
    private int listTop() { return panelY() + 62; }
    private int visibleRows() { return Math.max(2, Math.min(targets.size(), (height - listTop() - 34) / ROW)); }

    @Override protected void init() {
        String typed = task == null ? "" : task.getValue();
        task = new EditBox(font, panelX() + 10, panelY() + 24, panelW() - 20, 18, Component.literal("What should be done"));
        task.setMaxLength(400);
        task.setHint(Component.literal("What should be done? e.g. Fix the failing login test"));
        task.setValue(typed);
        addRenderableWidget(task);
        setInitialFocus(task);
        rebuildTargets();
    }

    /** Free agents first, then busy ones, then the two ways to start a new agent. */
    private void rebuildTargets() {
        String keep = selected >= 0 && selected < targets.size() ? key(targets.get(selected)) : "";
        List<Target> list = new ArrayList<>();
        TeamPayloads.Status status = ClientTeam.status();
        if (status != null) {
            for (int pass = 0; pass < 2; pass++) for (TeamPayloads.Member member : status.members()) {
                if (member.known().equals("EXAMPLE")) continue;
                boolean free = member.state().equals("IDLE") || member.state().equals("COMPLETE");
                if (free != (pass == 0)) continue;
                String note = free ? "free" : Ui.stateLine(member, ClientTeam.staleSeconds()) + (member.taskTitle().isBlank() ? "" : ": " + member.taskTitle());
                list.add(new Target(member.id(), "", member.name(), note + (free ? "" : " (will queue behind it)"), Ui.icon(member), Ui.colour(member), true));
            }
        }
        for (String provider : new String[] {"claude", "codex"}) {
            String check = "";
            if (status != null) for (TeamPayloads.Check c : status.checks()) if (c.name().equals(provider)) check = c.result();
            boolean ready = check.isEmpty() || check.startsWith("ok");
            String label = "New " + (provider.equals("claude") ? "Claude" : "Codex") + " agent";
            list.add(new Target("", provider, label, ready ? "starts in its own copy of the repo" : "not set up: " + check.replaceFirst("^[a-z]+: ?", ""), Looks.icon("STAR"), ready ? Ui.TEAL : Ui.STONE, ready));
        }
        targets = list;
        selected = -1;
        for (int i = 0; i < list.size(); i++) if (key(list.get(i)).equals(keep)) selected = i;
        if (selected < 0 && !preferredAgent.isEmpty()) for (int i = 0; i < list.size(); i++) if (list.get(i).agentId().equals(preferredAgent)) selected = i;
        if (selected < 0) for (int i = 0; i < list.size(); i++) if (list.get(i).note().equals("free")) { selected = i; break; }
        if (selected < 0) for (int i = 0; i < list.size(); i++) if (list.get(i).agentId().isEmpty() && list.get(i).ready()) { selected = i; break; }
        if (selected < 0) selected = 0;
    }

    private static String key(Target target) { return target.agentId() + "|" + target.provider(); }

    @Override public void tick() { super.tick(); rebuildTargets(); }

    @Override public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0x90080B12);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int x = panelX(), y = panelY(), w = panelW();
        int rows = visibleRows();
        scroll = Math.max(0, Math.min(scroll, targets.size() - rows));
        if (selected < scroll) scroll = selected;
        if (selected >= scroll + rows) scroll = selected - rows + 1;
        int h = 62 + rows * ROW + 30;
        Ui.panel(g, x, y, w, h);
        g.text(font, "GIVE WORK", x + 10, y + 8, Ui.BRASS, false);
        TeamPayloads.Status status = ClientTeam.status();
        boolean runner = status != null && status.sourceKind().equals("LIVE") && status.runnerSeen();
        String right = runner ? (status.repo().isBlank() ? "runner connected" : "in " + status.repo()) : "no runner connected: this will wait in the queue";
        g.text(font, Ui.clip(font, right, w - 90), x + w - 10 - font.width(Ui.clip(font, right, w - 90)), y + 8, runner ? Ui.DIM : Ui.ALERT, false);
        g.text(font, "TO", x + 10, y + 49, Ui.FAINT, false);
        for (int i = scroll; i < Math.min(targets.size(), scroll + rows); i++) {
            Target target = targets.get(i);
            int ry = listTop() + (i - scroll) * ROW;
            boolean chosen = i == selected;
            if (chosen) { g.fill(x + 6, ry - 2, x + w - 6, ry + ROW - 2, Ui.PANEL_LIGHT); g.fill(x + 6, ry - 2, x + 8, ry + ROW - 2, Ui.BRASS); }
            g.text(font, target.icon(), x + 13, ry, target.colour(), false);
            int labelX = x + 25 + Ui.badge(g, font, target.agentId(), x + 25, ry);
            g.text(font, target.label(), labelX, ry, chosen ? Ui.TEXT : Ui.DIM, false);
            int noteX = labelX + 6 + font.width(target.label());
            g.text(font, Ui.clip(font, target.note(), x + w - 10 - noteX), noteX, ry, target.ready() ? Ui.FAINT : Ui.ALERT, false);
        }
        if (targets.size() > rows) g.text(font, (scroll + 1) + "-" + Math.min(targets.size(), scroll + rows) + " of " + targets.size(), x + w - 60, y + 49, Ui.FAINT, false);
        int hy = y + h - 16;
        if (!refusal.isEmpty()) g.text(font, Ui.clip(font, refusal, w - 20), x + 10, hy - 12, Ui.ALERT, false);
        int hx = Ui.key(g, font, "Enter", "Send", x + 10, hy);
        hx = Ui.key(g, font, "↑↓", "Choose who", hx, hy);
        Ui.key(g, font, "Esc", "Cancel", hx, hy);
        super.extractRenderState(g, mx, my, delta);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (event.isUp() || event.key() == TAB_KEY && event.hasShiftDown()) { move(-1); return true; }
        if (event.isDown() || event.key() == TAB_KEY) { move(1); return true; }
        if (event.isConfirmation()) { submit(); return true; }
        return super.keyPressed(event);
    }

    private void move(int by) { if (!targets.isEmpty()) selected = Math.floorMod(selected + by, targets.size()); }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int index = scroll + (int) Math.floor((event.y() - listTop() + 2) / ROW);
        if (event.button() == 0 && event.x() >= panelX() && event.x() <= panelX() + panelW() && event.y() >= listTop() - 2 && index >= 0 && index < Math.min(targets.size(), scroll + visibleRows())) {
            selected = index;
            if (doubleClick) submit();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        move(dy > 0 ? -1 : 1);
        return true;
    }

    private void submit() {
        String title = task.getValue().trim();
        if (title.isEmpty()) { refusal = "Say what should be done first."; return; }
        if (selected < 0 || selected >= targets.size()) return;
        Target target = targets.get(selected);
        ClientPlayNetworking.send(new TeamPayloads.GiveWork(target.agentId(), "", target.provider(), title));
        onClose();
    }

    @Override public boolean isPauseScreen() { return false; }
}
