package dev.blockagentspaces.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.blockagentspaces.network.TeamPayloads;
import dev.blockagentspaces.team.Freshness;
import dev.blockagentspaces.team.Looks;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/**
 * Finished work, as the runner reported it: what changed, whether the tests passed, and what to do next.
 * Accepting only marks the run as reviewed. Nothing here merges or pushes.
 */
final class ReviewScreen extends UiScreen {
    private final TeamPayloads.RunDetail run;
    private EditBox note;
    private int fileScroll;
    private boolean showOutput;
    private String refusal = "";
    private String said = "";
    /** For each changed file, where it really is on this computer, or null when it is not here to open. */
    private java.nio.file.Path[] places;
    private int[] branchBox = new int[4];

    private java.nio.file.Path place(int index) {
        if (places == null) {
            places = new java.nio.file.Path[run.files().size()];
            for (int i = 0; i < places.length; i++) places[i] = Opener.file(run.files().get(i), run.agentId()).orElse(null);
        }
        return index >= 0 && index < places.length ? places[index] : null;
    }

    private java.util.Optional<String> branchPage() { return dev.blockagentspaces.links.Links.branchPage(Opener.repoWeb(), run.branch()); }
    private int fileRows() { int rows = listRows(), summary = run.summary().isBlank() ? 0 : Math.min(4, Math.max(1, rows / 3)); return rows - summary - (summary > 0 ? 1 : 0); }

    ReviewScreen(TeamPayloads.RunDetail run) {
        super(Component.literal("Review " + run.agentName()));
        this.run = run;
    }

    private int panelW() { return Math.min(460, width - 12); }
    private int panelX() { return (width - panelW()) / 2; }
    private int panelY() { return 6; }
    private int panelH() { return height - 12; }
    private int listTop() { return panelY() + 74; }
    private int listRows() { return Math.max(2, (panelH() - 74 - 96) / 10); }
    private boolean decidable() { return run.found() && !run.status().equals("RUNNING") && run.decision().equals("PENDING"); }

    @Override protected void init() {
        int x = panelX(), w = panelW(), by = panelY() + panelH() - 62;
        String typed = note == null ? "" : note.getValue();
        note = Ui.field(font, x + 10, by - 2, w - 20, 18, "Note for the agent (needed to send work back)");
        note.setMaxLength(400);
        note.setValue(typed);
        if (decidable()) {
            addRenderableWidget(note);
            int bw = (w - 20 - 8) / 3;
            addRenderableWidget(new FlatButton(x + 10, by + 20, bw, 18, "Accept", b -> decide("accept")));
            addRenderableWidget(new FlatButton(x + 14 + bw, by + 20, bw, 18, "Send back", b -> decide("send_back")));
            addRenderableWidget(new FlatButton(x + 18 + 2 * bw, by + 20, bw, 18, "Retry", b -> decide("retry")));
        }
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        arrive(g);
        int x = panelX(), y = panelY(), w = panelW(), h = panelH();
        Ui.panel(g, x, y, w, h);
        if (decidable()) Ui.fieldBack(g, note);
        if (!run.found()) {
            Ui.text(g, font, "REVIEW", x + 10, y + 8, Ui.BRASS);
            Ui.text(g, font, run.agentName() + " has not reported a finished run yet.", x + 10, y + 26, Ui.DIM);
            super.extractRenderState(g, mx, my, delta);
            settle(g);
            return;
        }
        Ui.text(g, font, "REVIEW", x + 10, y + 8, Ui.BRASS);
        String who = run.agentName() + (run.taskTitle().isBlank() ? (run.taskId().isBlank() ? "" : "  " + run.taskId()) : "  " + run.taskTitle());
        int whoX = x + 56 + Ui.badge(g, font, run.agentId(), x + 56, y + 8);
        Ui.text(g, font, Ui.clip(font, who, x + w - 14 - whoX), whoX, y + 8, Ui.TEXT);

        // Two facts first: did it finish, and did the tests pass. Each has a shape and a word.
        boolean ok = run.status().equals("SUCCEEDED");
        String statusLine = Looks.icon(ok ? "COMPLETE" : run.status().equals("RUNNING") ? "WORKING" : "FAILED") + " " + switch (run.status()) {
            case "SUCCEEDED" -> "FINISHED"; case "RUNNING" -> "STILL RUNNING"; case "STOPPED" -> "STOPPED"; default -> "FAILED"; }
            + "  " + Freshness.ago(run.ageSeconds());
        Ui.text(g, font, statusLine, x + 10, y + 24, ok ? Ui.GREEN : run.status().equals("RUNNING") ? Ui.AMBER : Ui.ALERT);
        String tests = switch (run.tests()) {
            case "PASSED" -> Looks.icon("COMPLETE") + " TESTS PASSED";
            case "FAILED" -> Looks.icon("FAILED") + " TESTS FAILED";
            case "NOT_RUN" -> Looks.icon("IDLE") + " TESTS NOT RUN";
            default -> Looks.icon("UNKNOWN") + " TESTS NOT REPORTED";
        } + (run.testSummary().isBlank() ? "" : "  " + run.testSummary());
        Ui.text(g, font, Ui.clip(font, tests, w - 20), x + 10, y + 36, run.tests().equals("PASSED") ? Ui.GREEN : run.tests().equals("FAILED") ? Ui.ALERT : Ui.STONE);
        String where = run.branch().isBlank() ? "no branch reported" : "branch " + run.branch() + (run.commit().isBlank() ? "" : " @ " + run.commit().substring(0, Math.min(8, run.commit().length())));
        String shownWhere = Ui.clip(font, where, w - 20);
        boolean page = branchPage().isPresent() && !run.branch().isBlank();
        branchBox = new int[] {x + 10, y + 47, page ? Ui.width(font, shownWhere) : 0, 10};
        boolean overBranch = page && mx >= branchBox[0] && mx < branchBox[0] + branchBox[2] && my >= branchBox[1] && my < branchBox[1] + 10;
        Ui.text(g, font, shownWhere, x + 10, y + 48, overBranch ? Ui.TEXT : page ? Ui.TEAL : Ui.DIM);
        if (overBranch) g.fill(x + 10, y + 57, x + 10 + branchBox[2], y + 58, Ui.TEAL);

        int rows = listRows();
        Ui.well(g, x + 6, listTop() - 16, w - 12, rows * 10 + 22);
        if (showOutput) {
            Ui.text(g, font, "OUTPUT (last lines)", x + 10, y + 62, Ui.FAINT);
            String[] lines = (run.output().isBlank() ? "(no output reported)" : run.output()).split("\n");
            int from = Math.max(0, Math.min(lines.length - rows, Math.max(0, lines.length - rows - fileScroll)));
            for (int i = from; i < Math.min(lines.length, from + rows); i++) Ui.text(g, font, Ui.clip(font, lines[i], w - 20), x + 10, listTop() + (i - from) * 10, Ui.DIM);
        } else {
            int count = run.files().size();
            Ui.text(g, font, count == 0 ? "NO CHANGED FILES REPORTED" : count + " CHANGED FILE" + (count == 1 ? "" : "S"), x + 10, y + 62, Ui.FAINT);
            int summaryRows = run.summary().isBlank() ? 0 : Math.min(4, Math.max(1, rows / 3));
            int fileRows = rows - summaryRows - (summaryRows > 0 ? 1 : 0);
            fileScroll = Math.max(0, Math.min(fileScroll, count - fileRows));
            for (int i = fileScroll; i < Math.min(count, fileScroll + fileRows); i++) {
                int fy = listTop() + (i - fileScroll) * 10;
                // A file that is on this computer opens in the editor on a click; one that is not stays plain words.
                boolean here = place(i) != null;
                String shown = Ui.clip(font, run.files().get(i), w - 34);
                boolean over = here && mx >= x + 8 && mx < x + 24 + Ui.width(font, shown) && my >= fy - 1 && my < fy + 9;
                Ui.text(g, font, Looks.icon("FILE"), x + 10, fy, here ? Ui.TEAL : Ui.STONE);
                Ui.text(g, font, shown, x + 22, fy, over ? 0xFFFFFFFF : Ui.TEXT);
                if (over) g.fill(x + 22, fy + 9, x + 22 + Ui.width(font, shown), fy + 10, Ui.TEAL);
            }
            if (count > fileRows) Ui.text(g, font, (fileScroll + 1) + "-" + Math.min(count, fileScroll + fileRows) + " of " + count + " (scroll)", x + w - 110, y + 62, Ui.FAINT);
            if (summaryRows > 0) Ui.wrapped(g, font, run.summary(), x + 10, listTop() + (fileRows + 1) * 10, w - 20, Ui.DIM, summaryRows);
        }

        int hy = y + h - 78;
        if (!refusal.isEmpty()) Ui.text(g, font, Ui.clip(font, refusal, w - 20), x + 10, hy, Ui.ALERT);
        else if (!said.isEmpty()) Ui.text(g, font, Ui.clip(font, said, w - 20), x + 10, hy, Ui.DIM);
        else if (!decidable()) Ui.text(g, font, Ui.clip(font, next(), w - 20), x + 10, hy, Ui.DIM);
        else Ui.text(g, font, Ui.clip(font, "Accept marks this reviewed. It does not merge; merging " + (run.branch().isBlank() ? "the branch" : run.branch()) + " stays with you.", w - 20), x + 10, hy, Ui.FAINT);
        int ky = y + h - 13;
        int kx = Ui.key(g, font, "O", showOutput ? "Files" : "Output", x + 10, ky);
        if (!showOutput && run.files().size() > 0 && place(0) != null) kx = Ui.key(g, font, "Click", "Open a file", kx, ky);
        if (branchPage().isPresent() && !run.branch().isBlank()) kx = Ui.key(g, font, "P", "Pull request page (once you push)", kx, ky);
        Ui.key(g, font, "Esc", "Close", kx, ky);
        super.extractRenderState(g, mx, my, delta);
        settle(g);
    }

    /** What to do next once a decision exists, in words. */
    private String next() {
        return switch (run.decision()) {
            case "ACCEPTED" -> "You accepted this. To merge it yourself: git merge " + (run.branch().isBlank() ? "<branch>" : run.branch());
            case "SENT_BACK" -> "You sent this back. The agent will report a new run.";
            default -> run.status().equals("RUNNING") ? "Still running. Come back when it finishes." : "";
        };
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (note == null || !note.isFocused()) {
            if (event.key() == InputConstants.KEY_O) { showOutput = !showOutput; fileScroll = 0; return true; }
            if (event.key() == InputConstants.KEY_P && branchPage().isPresent()) { Opener.askToOpen(this, branchPage().get()); return true; }
        }
        return super.keyPressed(event);
    }

    @Override public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        if (event.button() == 0 && run.found()) {
            if (branchBox[2] > 0 && mx >= branchBox[0] && mx < branchBox[0] + branchBox[2] && my >= branchBox[1] && my < branchBox[1] + 10 && branchPage().isPresent()) {
                Opener.askToOpen(this, branchPage().get());
                return true;
            }
            int row = (int) Math.floor((my - listTop() + 1) / 10) + fileScroll;
            if (!showOutput && my >= listTop() - 1 && row >= fileScroll && row < Math.min(run.files().size(), fileScroll + fileRows()) && mx >= panelX() + 8 && mx < panelX() + panelW() - 8 && place(row) != null) {
                said = Opener.openFile(place(row), 0);
                refusal = "";
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        fileScroll = Math.max(0, fileScroll + (dy > 0 ? -3 : 3));
        return true;
    }

    private void decide(String decision) {
        String text = note.getValue().trim();
        if (decision.equals("send_back") && text.isEmpty()) { refusal = "Write a note first so the agent knows what to change."; setFocused(note); return; }
        ClientPlayNetworking.send(new TeamPayloads.Decide(run.runId(), decision, text));
        onClose();
    }

    @Override public boolean isPauseScreen() { return false; }
}
