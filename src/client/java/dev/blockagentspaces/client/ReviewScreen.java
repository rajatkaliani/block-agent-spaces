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
final class ReviewScreen extends Screen {
    private final TeamPayloads.RunDetail run;
    private EditBox note;
    private int fileScroll;
    private boolean showOutput;
    private String refusal = "";

    ReviewScreen(TeamPayloads.RunDetail run) {
        super(Component.literal("Review " + run.agentName()));
        this.run = run;
    }

    private int panelW() { return Math.min(460, width - 12); }
    private int panelX() { return (width - panelW()) / 2; }
    private int panelY() { return 6; }
    private int panelH() { return height - 12; }
    private int listTop() { return panelY() + 74; }
    private int listRows() { return Math.max(2, (panelH() - 74 - 78) / 10); }
    private boolean decidable() { return run.found() && !run.status().equals("RUNNING") && run.decision().equals("PENDING"); }

    @Override protected void init() {
        int x = panelX(), w = panelW(), by = panelY() + panelH() - 44;
        String typed = note == null ? "" : note.getValue();
        note = new EditBox(font, x + 10, by, w - 20, 16, Component.literal("Note"));
        note.setMaxLength(400);
        note.setHint(Component.literal("Note for the agent (needed to send work back)"));
        note.setValue(typed);
        if (decidable()) {
            addRenderableWidget(note);
            int bw = (w - 20 - 8) / 3;
            addRenderableWidget(Button.builder(Component.literal("Accept"), b -> decide("accept")).bounds(x + 10, by + 20, bw, 18).build());
            addRenderableWidget(Button.builder(Component.literal("Send back"), b -> decide("send_back")).bounds(x + 14 + bw, by + 20, bw, 18).build());
            addRenderableWidget(Button.builder(Component.literal("Retry"), b -> decide("retry")).bounds(x + 18 + 2 * bw, by + 20, bw, 18).build());
        }
    }

    @Override public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) { g.fill(0, 0, width, height, 0x90080B12); }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int x = panelX(), y = panelY(), w = panelW(), h = panelH();
        Ui.panel(g, x, y, w, h);
        if (!run.found()) {
            g.text(font, "REVIEW", x + 10, y + 8, Ui.BRASS, false);
            g.text(font, run.agentName() + " has not reported a finished run yet.", x + 10, y + 26, Ui.DIM, false);
            super.extractRenderState(g, mx, my, delta);
            return;
        }
        g.text(font, "REVIEW", x + 10, y + 8, Ui.BRASS, false);
        String who = run.agentName() + (run.taskTitle().isBlank() ? (run.taskId().isBlank() ? "" : "  " + run.taskId()) : "  " + run.taskTitle());
        int whoX = x + 56 + Ui.badge(g, font, run.agentId(), x + 56, y + 8);
        g.text(font, Ui.clip(font, who, x + w - 14 - whoX), whoX, y + 8, Ui.TEXT, false);

        // Two facts first: did it finish, and did the tests pass. Each has a shape and a word.
        boolean ok = run.status().equals("SUCCEEDED");
        String statusLine = Looks.icon(ok ? "COMPLETE" : run.status().equals("RUNNING") ? "WORKING" : "FAILED") + " " + switch (run.status()) {
            case "SUCCEEDED" -> "FINISHED"; case "RUNNING" -> "STILL RUNNING"; case "STOPPED" -> "STOPPED"; default -> "FAILED"; }
            + "  " + Freshness.ago(run.ageSeconds());
        g.text(font, statusLine, x + 10, y + 24, ok ? Ui.GREEN : run.status().equals("RUNNING") ? Ui.AMBER : Ui.ALERT, false);
        String tests = switch (run.tests()) {
            case "PASSED" -> Looks.icon("COMPLETE") + " TESTS PASSED";
            case "FAILED" -> Looks.icon("FAILED") + " TESTS FAILED";
            case "NOT_RUN" -> Looks.icon("IDLE") + " TESTS NOT RUN";
            default -> Looks.icon("UNKNOWN") + " TESTS NOT REPORTED";
        } + (run.testSummary().isBlank() ? "" : "  " + run.testSummary());
        g.text(font, Ui.clip(font, tests, w - 20), x + 10, y + 36, run.tests().equals("PASSED") ? Ui.GREEN : run.tests().equals("FAILED") ? Ui.ALERT : Ui.STONE, false);
        String where = run.branch().isBlank() ? "no branch reported" : "branch " + run.branch() + (run.commit().isBlank() ? "" : " @ " + run.commit().substring(0, Math.min(8, run.commit().length())));
        g.text(font, Ui.clip(font, where, w - 20), x + 10, y + 48, Ui.DIM, false);

        int rows = listRows();
        if (showOutput) {
            g.text(font, "OUTPUT (last lines)", x + 10, y + 62, Ui.FAINT, false);
            String[] lines = (run.output().isBlank() ? "(no output reported)" : run.output()).split("\n");
            int from = Math.max(0, Math.min(lines.length - rows, Math.max(0, lines.length - rows - fileScroll)));
            for (int i = from; i < Math.min(lines.length, from + rows); i++) g.text(font, Ui.clip(font, lines[i], w - 20), x + 10, listTop() + (i - from) * 10, Ui.DIM, false);
        } else {
            int count = run.files().size();
            g.text(font, count == 0 ? "NO CHANGED FILES REPORTED" : count + " CHANGED FILE" + (count == 1 ? "" : "S"), x + 10, y + 62, Ui.FAINT, false);
            int summaryRows = run.summary().isBlank() ? 0 : Math.min(4, Math.max(1, rows / 3));
            int fileRows = rows - summaryRows - (summaryRows > 0 ? 1 : 0);
            fileScroll = Math.max(0, Math.min(fileScroll, count - fileRows));
            for (int i = fileScroll; i < Math.min(count, fileScroll + fileRows); i++) {
                g.text(font, Looks.icon("FILE"), x + 10, listTop() + (i - fileScroll) * 10, Ui.TEAL, false);
                g.text(font, Ui.clip(font, run.files().get(i), w - 34), x + 22, listTop() + (i - fileScroll) * 10, Ui.TEXT, false);
            }
            if (count > fileRows) g.text(font, (fileScroll + 1) + "-" + Math.min(count, fileScroll + fileRows) + " of " + count + " (scroll)", x + w - 110, y + 62, Ui.FAINT, false);
            if (summaryRows > 0) Ui.wrapped(g, font, run.summary(), x + 10, listTop() + (fileRows + 1) * 10, w - 20, Ui.DIM, summaryRows);
        }

        int hy = y + h - 60;
        if (!refusal.isEmpty()) g.text(font, Ui.clip(font, refusal, w - 20), x + 10, hy, Ui.ALERT, false);
        else if (!decidable()) g.text(font, Ui.clip(font, next(), w - 20), x + 10, hy, Ui.DIM, false);
        else g.text(font, Ui.clip(font, "Accept marks this reviewed. It does not merge; merging " + (run.branch().isBlank() ? "the branch" : run.branch()) + " stays with you.", w - 20), x + 10, hy, Ui.FAINT, false);
        int ky = y + h - 13;
        int kx = Ui.key(g, font, "O", showOutput ? "Files" : "Output", x + 10, ky);
        Ui.key(g, font, "Esc", "Close", kx, ky);
        super.extractRenderState(g, mx, my, delta);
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
        }
        return super.keyPressed(event);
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
