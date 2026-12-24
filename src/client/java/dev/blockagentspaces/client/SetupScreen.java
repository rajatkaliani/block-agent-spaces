package dev.blockagentspaces.client;

import dev.blockagentspaces.network.TeamPayloads;
import dev.blockagentspaces.setup.SetupGuide;
import dev.blockagentspaces.team.Looks;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/**
 * What still stands between you and agents working on your repo, as a list that ticks itself off while you fix it.
 * It opens by itself the first time you start the observatory or try to give work before setup is done.
 *
 * The game never asks for a password or a key: signing in is done with Claude's or Codex's own login, in a terminal,
 * and all this screen does is notice when that is finished.
 */
final class SetupScreen extends UiScreen {
    private static String lastRepo = "";

    /** Opens with this folder already in the field. */
    static void folder(String folder) { lastRepo = folder == null ? "" : folder; }
    private EditBox repo;
    private FlatButton startButton, practiceButton;
    private String said = "";
    private int saidTicks;

    SetupScreen() { super(Component.literal("Set up")); }

    private int panelW() { return Math.min(430, width - 12); }
    private int panelX() { return (width - panelW()) / 2; }
    private int panelH() { return Math.min(252, height - 10); }
    private int panelY() { return (height - panelH()) / 2; }
    private boolean ready() { TeamPayloads.Status status = ClientTeam.status(); return status != null && status.ready() && !ClientTeam.serverSilent(); }

    @Override protected void init() {
        int x = panelX(), w = panelW(), bottom = panelY() + panelH();
        if (lastRepo.isEmpty()) lastRepo = RunnerProcess.remembered().repo();
        String typed = repo == null ? lastRepo : repo.getValue();
        repo = Ui.field(font, x + 10, bottom - 62, w - 20, 18, "Your repo folder, for example ~/code/my-app");
        repo.setMaxLength(400);
        repo.setValue(typed);
        repo.setResponder(value -> lastRepo = value);
        addRenderableWidget(repo);
        int bw = (w - 32) / 4;
        startButton = addRenderableWidget(new FlatButton(x + 10, bottom - 40, bw, 18, "Start runner", b -> startOrStop(false)));
        practiceButton = addRenderableWidget(new FlatButton(x + 14 + bw, bottom - 40, bw, 18, "Practice mode", b -> startOrStop(true)));
        addRenderableWidget(new FlatButton(x + 18 + 2 * bw, bottom - 40, bw, 18, "Copy command", b -> copy(false)));
        addRenderableWidget(new FlatButton(x + 22 + 3 * bw, bottom - 40, bw, 18, "Later", b -> onClose()));
        setInitialFocus(repo);
        refreshButtons();
    }

    @Override public void tick() {
        super.tick();
        if (!said.isEmpty() && ++saidTicks > 120) { said = ""; saidTicks = 0; }
        refreshButtons();
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        arrive(g);
        int x = panelX(), y = panelY(), w = panelW(), h = panelH();
        Ui.panel(g, x, y, w, h);
        Ui.fieldBack(g, repo);
        TeamPayloads.Status status = ClientTeam.status();
        boolean ready = ready();
        Ui.text(g, font, ready ? "SET UP · READY" : "SET UP BEFORE YOU WORK WITH AGENTS", x + 10, y + 9, ready ? Ui.GREEN : Ui.BRASS);
        String how = status == null ? "" : ClientTeam.serverSilent() ? "The game server is not answering." : words(status.readiness());
        Ui.text(g, font, Ui.clip(font, how, w - 20), x + 10, y + 21, ready ? Ui.DIM : Ui.TEXT);

        // The steps, each with a shape and a word for where it stands, and what to do about it underneath.
        int top = y + 36, bottom = y + h - 78, line = top;
        Ui.well(g, x + 6, top - 4, w - 12, bottom - top + 6);
        g.enableScissor(x + 6, top - 3, x + w - 6, bottom + 1);
        List<TeamPayloads.Step> steps = status == null ? List.of() : status.steps();
        if (steps.isEmpty()) Ui.text(g, font, "Waiting to hear from the game…", x + 12, line, Ui.DIM);
        for (TeamPayloads.Step step : steps) {
            String icon = switch (step.mark()) { case "DONE" -> Looks.icon("COMPLETE"); case "PROBLEM" -> Looks.icon("FAILED"); case "WAS" -> Looks.icon("UNKNOWN"); default -> Looks.icon("IDLE"); };
            int colour = switch (step.mark()) { case "DONE" -> Ui.GREEN; case "PROBLEM" -> Ui.ALERT; case "WAS" -> Ui.STONE; default -> Ui.AMBER; };
            String word = switch (step.mark()) { case "DONE" -> "done"; case "PROBLEM" -> "problem"; case "WAS" -> "last known"; default -> "to do"; };
            Ui.text(g, font, icon, x + 12, line, colour);
            Ui.text(g, font, word, x + 24, line, colour);
            int textX = x + 24 + Math.max(42, Ui.width(font, word) + 8);
            for (FormattedCharSequence part : Ui.split(font, step.title(), x + w - 12 - textX)) { Ui.text(g, font, part, textX, line, step.mark().equals("DONE") ? Ui.DIM : Ui.TEXT); line += 10; }
            if (!step.help().isEmpty()) for (FormattedCharSequence part : Ui.split(font, step.help(), x + w - 12 - textX)) { Ui.text(g, font, part, textX, line, Ui.FAINT); line += 10; }
            line += 3;
        }
        g.disableScissor();

        // One line that always says where the runner stands: stopped with its last words, starting, running, or what to do.
        String failure = RunnerProcess.failure();
        String where = !said.isEmpty() ? said
            : !failure.isEmpty() ? failure
            : RunnerProcess.alive() && !ready ? "Starting the runner on " + RunnerProcess.repoName() + (RunnerProcess.inPractice() ? " in practice mode…" : "…")
            : RunnerProcess.alive() ? "The game started the runner on " + RunnerProcess.repoName() + ". It stops when you leave the world."
            : !RunnerProcess.canStartHere() ? "The runner has to be started on the computer that hosts this world. Copy the command there."
            : "Type your repo folder and press Enter. The game starts the runner for you.";
        Ui.text(g, font, Ui.clip(font, where, w - 20), x + 10, y + h - 74, !said.isEmpty() ? saidColour : !failure.isEmpty() ? Ui.ALERT : RunnerProcess.alive() ? Ui.GREEN : Ui.FAINT);
        int kx = Ui.key(g, font, "Enter", ready ? "Give work" : RunnerProcess.alive() ? "Wait for it" : "Start runner", x + 10, y + h - 15);
        Ui.key(g, font, "Esc", ready ? "Close" : "Later", kx, y + h - 15);
        super.extractRenderState(g, mx, my, delta);
        settle(g);
    }

    private static String words(String readiness) {
        try { return SetupGuide.Readiness.valueOf(readiness).words(); } catch (IllegalArgumentException unknown) { return ""; }
    }

    @Override public boolean keyPressed(KeyEvent event) {
        // Enter on a button presses that button; anywhere else it does the next sensible thing.
        if (event.isConfirmation() && !(getFocused() instanceof FlatButton)) {
            if (ready()) BlockAgentSpacesClient.openGiveWork();
            else if (!RunnerProcess.alive()) startOrStop(RunnerProcess.remembered().practice() && repo.getValue().equals(RunnerProcess.remembered().repo()));
            return true;
        }
        return super.keyPressed(event);
    }

    private int saidColour = Ui.GREEN;

    private void say(String words, int colour) { said = words; saidColour = colour; saidTicks = 0; }

    /** The first two buttons start the runner, in earnest or in practice; while the game's own runner is up, the first one stops it. */
    private void startOrStop(boolean practice) {
        if (RunnerProcess.alive()) {
            RunnerProcess.stop();
            say("Stopped the runner. Agents' branches and copies of the repo are kept.", Ui.DIM);
            return;
        }
        String problem = RunnerProcess.start(repo.getValue(), practice);
        if (!problem.isEmpty()) say(problem, Ui.ALERT);
        else say("Starting the runner" + (practice ? " in practice mode: no model is called." : ".") + " It will start by itself next time.", Ui.GREEN);
    }

    private void refreshButtons() {
        if (startButton == null) return;
        boolean up = RunnerProcess.alive(), here = RunnerProcess.canStartHere();
        TeamPayloads.Status status = ClientTeam.status();
        // A runner someone started in a terminal is not ours to stop or to double up on.
        boolean other = !up && status != null && status.runnerSeen() && status.sourceKind().equals("LIVE");
        startButton.setMessage(Component.literal(up ? "Stop runner" : "Start runner"));
        startButton.active = here && !other;
        practiceButton.active = here && !up && !other;
    }

    private void copy(boolean practice) {
        TeamPayloads.Status status = ClientTeam.status();
        String command = SetupGuide.startCommand(status == null ? "" : status.runnerPath(), repo.getValue(), practice);
        minecraft.keyboardHandler.setClipboard(command);
        say(repo.getValue().isBlank() ? "Copied. Run it from inside your repo folder, or type the folder above first." : "Copied. Paste it into a terminal. Add --practice to call no model.", Ui.GREEN);
    }
}
