package dev.blockagentspaces.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.blockagentspaces.bridge.LocalBridge;
import dev.blockagentspaces.service.WorldState;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import dev.blockagentspaces.world.WorkspaceBuilder;
import dev.blockagentspaces.service.AgentCommunicationService;
import dev.blockagentspaces.ui.AgentDashboard;
import dev.blockagentspaces.network.GraphPayloads;
import java.time.Instant;
import dev.blockagentspaces.team.TeamView;
import dev.blockagentspaces.setup.SetupGuide;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

/** Small command surface for onboarding and server-side maintenance; agents are normally clicked in-world. */
public final class BlockAgentsCommands {
    private static WorkspaceBuilder workspaceBuilder = new WorkspaceBuilder();
    private static String runnerPath = "";
    /** Where the runner script was written on this computer, for the setup help to name. */
    public static void runnerPath(String path) { runnerPath = path == null ? "" : path; }
    public static String runnerPath() { return runnerPath; }
    private BlockAgentsCommands() { }
    public static void register(WorldState state, LocalBridge bridge, WorkspaceBuilder builder) {
        workspaceBuilder = builder;
        AgentCommunicationService communication = new AgentCommunicationService(state);
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(
            Commands.literal("blockagents")
                .then(Commands.literal("onboarding").executes(c -> onboarding(c.getSource(), bridge)))
                .then(Commands.literal("setup").executes(c -> setup(c.getSource(), state, bridge)))
                .then(Commands.literal("dashboard").executes(c -> dashboard(c.getSource(), state)))
                .then(Commands.literal("start").executes(c -> start(c.getSource(), state, bridge)))
                .then(Commands.literal("build").executes(c -> build(c.getSource(), state)))
                .then(Commands.literal("refresh").executes(c -> build(c.getSource(), state)))
                .then(Commands.literal("inspect")
                    .then(Commands.argument("agent", StringArgumentType.word())
                        .executes(c -> inspect(c.getSource(), communication, StringArgumentType.getString(c, "agent")))))
                .then(Commands.literal("message")
                    .then(Commands.argument("agent", StringArgumentType.word())
                        .then(Commands.argument("text", StringArgumentType.greedyString())
                            .executes(c -> message(c.getSource(), communication, StringArgumentType.getString(c, "agent"), StringArgumentType.getString(c, "text"))))))
                .then(Commands.literal("status").executes(c -> status(c.getSource(), state, bridge)))
                .then(Commands.literal("agents").executes(c -> agents(c.getSource(), state)))
                .then(Commands.literal("graph").executes(c -> graph(c.getSource(), state)))
                .then(Commands.literal("seed").executes(c -> seed(c.getSource(), state)))
        ));
    }
    private static int dashboard(CommandSourceStack source, WorldState state) {
        try { AgentDashboard.open(source.getPlayerOrException(), state); return Command.SINGLE_SUCCESS; }
        catch (Exception error) { tell(source, "The dashboard can only be opened by a player in a world."); return 0; }
    }
    private static int start(CommandSourceStack source, WorldState state, LocalBridge bridge) {
        int built = build(source, state);
        if (built != 0) tell(source, bridgeGuidance(bridge));
        // First use: if agents cannot be worked with yet, say so now with what is missing, rather than on the first failed try.
        if (built != 0 && source.getPlayer() != null && !SetupGuide.readiness(state.runner(), TeamView.of(state, java.time.Instant.now()).source()).ready())
            dev.blockagentspaces.team.TeamBroadcaster.promptSetup(source.getPlayer());
        return built;
    }
    private static int inspect(CommandSourceStack source, AgentCommunicationService communication, String reference) {
        return communication.findAgent(reference).map(agent -> {
            tell(source, agent.displayName() + " [" + agent.state() + "] — " + agent.detail());
            tell(source, "Current task: " + (agent.taskId().isBlank() ? "none" : agent.taskId()) + " | Graph focus: " + (agent.graphFocus().isEmpty() ? "none" : String.join(", ", agent.graphFocus())));
            communication.recentMessageFor(agent.id()).ifPresentOrElse(
                message -> tell(source, "Recent message (" + message.from() + " → " + message.to() + "): " + message.body()),
                () -> tell(source, "Recent message: none."));
            return Command.SINGLE_SUCCESS;
        }).orElseGet(() -> { tell(source, "No agent named '" + reference + "' is currently published. Use /blockagents agents to list agents."); return 0; });
    }
    private static int message(CommandSourceStack source, AgentCommunicationService communication, String reference, String body) {
        AgentCommunicationService.SendResult result = communication.sendFromMinecraft(reference, body);
        if (!result.sent()) { tell(source, result.error()); return 0; }
        tell(source, "Message delivered to " + result.agent().displayName() + ". The local bridge now exposes it at /v1/messages.");
        return Command.SINGLE_SUCCESS;
    }
    private static int build(CommandSourceStack source, WorldState state) {
        try {
            ServerPlayer player = source.getPlayerOrException();
            WorkspaceBuilder.BuildResult result = workspaceBuilder.build(player, state);
            tell(source, result.message());
            return result.built() ? Command.SINGLE_SUCCESS : 0;
        } catch (Exception error) {
            tell(source, "The workspace could not be built: " + error.getMessage());
            return 0;
        }
    }
    private static int onboarding(CommandSourceStack source, LocalBridge bridge) {
        tell(source, "Stand where you want the observatory: it is 41 by 31 blocks and rests above whatever is there, so it needs no flat or cleared ground and replaces nothing.");
        tell(source, bridgeGuidance(bridge));
        tell(source, "Fastest start: /blockagents start. It builds the observatory around you and puts you at its entrance. Then press G to give an agent work.");
        return Command.SINGLE_SUCCESS;
    }
    /** Says, step by step, what is and is not set up, with the exact thing to do next. */
    private static int setup(CommandSourceStack source, WorldState state, LocalBridge bridge) {
        TeamView.View view = TeamView.of(state, Instant.now());
        tell(source, "Block Agent Spaces setup:");
        for (SetupGuide.Step step : SetupGuide.steps(bridge.isRunning(), bridge.port(), state.runner(), view.source(), state.agents().size(), runnerPath)) {
            if (step.copy().isEmpty()) { tell(source, step.line()); continue; }
            // Chat text cannot be selected, so a command is never left as plain words: it comes with something to click that copies it.
            String command = step.copy();
            source.sendSuccess(() -> Component.literal(step.line() + " ").append(Component.literal("[Click to copy the command]").withStyle(style -> style
                .withColor(net.minecraft.ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(new net.minecraft.network.chat.ClickEvent.CopyToClipboard(command))
                .withHoverEvent(new net.minecraft.network.chat.HoverEvent.ShowText(Component.literal("Copy: " + command))))), false);
        }
        // The setup screen does the same with buttons and keeps itself up to date; a player gets that too.
        if (source.getPlayer() != null) dev.blockagentspaces.team.TeamBroadcaster.promptSetup(source.getPlayer());
        return Command.SINGLE_SUCCESS;
    }
    /** Example data never sits beside real agents: the room only shows what is true. */
    private static int seed(CommandSourceStack source, WorldState state) {
        if (state.runner().isPresent() || state.lastHeardAt().isPresent() || !state.showingDemoData() && !state.agents().isEmpty()) {
            tell(source, "Real agents are connected, so the example team was not loaded. The room only shows what is true.");
            return 0;
        }
        state.seedExample();
        tell(source, "Example team loaded. It is marked EXAMPLE everywhere and disappears when a real agent connects.");
        return Command.SINGLE_SUCCESS;
    }
    private static int status(CommandSourceStack source, WorldState state, LocalBridge bridge) {
        tell(source, "Bridge " + (bridge.isRunning() ? bridge.mutationMode().replace('_', ' ') : "offline") + " | " + state.presentationStatus() + " | " + state.agents().size() + " agents | " + state.tasks().size() + " tasks | " + state.nodes().size() + " nodes | " + state.edges().size() + " edges.");
        return Command.SINGLE_SUCCESS;
    }
    private static int agents(CommandSourceStack source, WorldState state) {
        if (state.agents().isEmpty()) tell(source, "No agents published. POST an agent to the local bridge or run /blockagents seed.");
        else state.agents().forEach(a -> tell(source, a.displayName() + " [" + a.state() + "] — " + a.detail() + " (task: " + a.taskId() + ")"));
        return Command.SINGLE_SUCCESS;
    }
    private static int graph(CommandSourceStack source, WorldState state) {
        try {
            ServerPlayNetworking.send(source.getPlayerOrException(), GraphPayloads.Open.from(state, ""));
            return Command.SINGLE_SUCCESS;
        } catch (Exception notAPlayer) {
            tell(source, "Knowledge graph: " + state.nodes().size() + " nodes and " + state.edges().size() + " relationships. Open it in a player client.");
            return 0;
        }
    }
    private static String bridgeGuidance(LocalBridge bridge) {
        if (!bridge.isRunning()) return "Workspace is ready, but the local bridge is offline. Use /blockagents status for details.";
        return switch (bridge.mutationMode()) {
            case "explicit_demo" -> "Local demo bridge ready at localhost:8787. Start a sample adapter to see updates.";
            case "paired" -> "Paired bridge ready at localhost:8787. Start an adapter with the same pairing token.";
            default -> "Bridge is listening, but writes need pairing. Set BLOCK_AGENT_SPACES_BRIDGE_TOKEN for Minecraft and the adapter.";
        };
    }
    private static void tell(CommandSourceStack source, String text) { source.sendSuccess(() -> Component.literal(text), false); }
}
