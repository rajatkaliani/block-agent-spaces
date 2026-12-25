package dev.blockagentspaces.team;

import dev.blockagentspaces.bridge.LocalBridge;
import dev.blockagentspaces.command.BlockAgentsCommands;
import dev.blockagentspaces.setup.SetupGuide;
import dev.blockagentspaces.model.Agent;
import dev.blockagentspaces.model.HumanRequest;
import dev.blockagentspaces.model.Run;
import dev.blockagentspaces.model.Task;
import dev.blockagentspaces.network.TeamPayloads;
import dev.blockagentspaces.service.WorldState;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/** Keeps every player's screen in step with the team, and takes the requests they make from it. */
public final class TeamBroadcaster {
    /** Ages and "last heard" keep counting even when nothing changes, so resend on a slow beat too. */
    private static final int HEARTBEAT_TICKS = 40;

    private final WorldState state;
    private final LocalBridge bridge;
    private final TeamDesk desk;
    private final AtomicBoolean dirty = new AtomicBoolean(true);

    public TeamBroadcaster(WorldState state, LocalBridge bridge) {
        this.state = state;
        this.bridge = bridge;
        this.desk = new TeamDesk(state);
        state.addListener(event -> dirty.set(true));
    }

    public void registerReceivers() {
        ServerPlayNetworking.registerGlobalReceiver(TeamPayloads.GiveWork.TYPE, (payload, context) -> {
            // Work is only taken once there is a runner that can do it; until then the player is shown what is missing.
            SetupGuide.Readiness readiness = readiness(Instant.now());
            if (!readiness.ready()) {
                tell(context.player(), TeamDesk.Outcome.refused("Finish setup first. " + readiness.words()));
                promptSetup(context.player());
            } else tell(context.player(), desk.giveWork(payload.agentId(), payload.newName(), payload.provider(), payload.title()));
        });
        ServerPlayNetworking.registerGlobalReceiver(TeamPayloads.Answer.TYPE, (payload, context) ->
            tell(context.player(), desk.answer(payload.requestId(), payload.text())));
        ServerPlayNetworking.registerGlobalReceiver(TeamPayloads.Decide.TYPE, (payload, context) ->
            tell(context.player(), desk.decide(payload.runId(), payload.decision(), payload.note())));
        ServerPlayNetworking.registerGlobalReceiver(TeamPayloads.AgentAction.TYPE, (payload, context) ->
            tell(context.player(), desk.agentAction(payload.agentId(), payload.action())));
        ServerPlayNetworking.registerGlobalReceiver(TeamPayloads.RunRequest.TYPE, (payload, context) ->
            ServerPlayNetworking.send(context.player(), runDetail(payload.agentId())));
    }

    public SetupGuide.Readiness readiness(Instant now) { return SetupGuide.readiness(state.runner(), TeamView.of(state, now).source()); }

    /** Shows the setup screen to a player, when their game has this mod. */
    public static void promptSetup(ServerPlayer player) {
        if (ServerPlayNetworking.canSend(player, TeamPayloads.OpenSetup.TYPE)) ServerPlayNetworking.send(player, new TeamPayloads.OpenSetup());
    }

    public void tick(MinecraftServer server) {
        if (!dirty.getAndSet(false) && server.getTickCount() % HEARTBEAT_TICKS != 0) return;
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) return;
        TeamPayloads.Status status = status(Instant.now());
        for (ServerPlayer player : players) send(player, status);
    }

    public void sendTo(ServerPlayer player) { send(player, status(Instant.now())); }

    private static void send(ServerPlayer player, TeamPayloads.Status status) {
        if (ServerPlayNetworking.canSend(player, TeamPayloads.Status.TYPE)) ServerPlayNetworking.send(player, status);
    }

    private void tell(ServerPlayer player, TeamDesk.Outcome outcome) {
        player.sendSystemMessage(Component.literal(outcome.message()), true);
        dirty.set(true);
    }

    public TeamPayloads.Status status(Instant now) {
        TeamView.View view = TeamView.of(state, now);
        Map<String, HumanRequest> open = state.openRequests().stream().collect(Collectors.toMap(HumanRequest::id, request -> request, (first, second) -> first));
        List<TeamPayloads.Member> members = new ArrayList<>();
        for (TeamView.Member member : view.members()) {
            HumanRequest request = open.get(member.needId());
            members.add(new TeamPayloads.Member(member.id(), member.name(), member.state().name(), member.known().name(), (int) Math.min(Integer.MAX_VALUE, member.ageSeconds()),
                member.taskId(), member.taskTitle(), member.need().name(), member.needText(), member.needId(), request == null ? List.of() : request.options(),
                member.provider(), member.role(), member.detail(), Looks.figure(member.id(), member.role().equals("lead")), Identity.colour(state.identity(member.id()))));
        }
        List<TeamPayloads.Notice> notices = desk.notices(now).stream().map(notice -> new TeamPayloads.Notice(notice.id(), notice.kind(), notice.text())).toList();
        List<TeamPayloads.Check> checks = state.runner().map(runner -> runner.checks().entrySet().stream().map(entry -> new TeamPayloads.Check(entry.getKey(), entry.getValue())).toList()).orElse(List.of());
        return new TeamPayloads.Status(view.source().kind().name(), view.source().line(), members, notices, state.runner().isPresent(),
            state.runner().map(runner -> runner.repo()).orElse(""), checks, bridge.mutationMode(), bridge.port(),
            state.runner().map(runner -> whole(runner.path(), 1024)).orElse(""), state.runner().map(runner -> whole(runner.worktrees(), 1024)).orElse(""),
            state.runner().map(runner -> whole(runner.web(), 256)).orElse(""),
            SetupGuide.readiness(state.runner(), view.source()).name(), whole(BlockAgentsCommands.runnerPath(), 1024),
            SetupGuide.steps(bridge.isRunning(), bridge.port(), state.runner(), view.source(), state.agents().size(), BlockAgentsCommands.runnerPath()).stream()
                .map(step -> new TeamPayloads.Step(step.mark().name(), step.title(), step.help(), step.copy())).toList());
    }

    /** A place cut short would be a different place, so one that does not fit is not sent at all. */
    private static String whole(String value, int max) {
        return value.length() <= max ? value : "";
    }

    private TeamPayloads.RunDetail runDetail(String agentId) {
        Optional<Run> latest = state.latestRunFor(agentId);
        String name = state.agents().stream().filter(agent -> agent.id().equals(agentId)).map(Agent::displayName).findFirst().orElse(agentId);
        if (latest.isEmpty()) return new TeamPayloads.RunDetail(false, "", agentId, name, "", "", "", "", "", "", List.of(), "", "", "", "", 0);
        Run run = latest.get();
        String title = state.tasks().stream().filter(task -> task.id().equals(run.taskId())).map(Task::title).findFirst().orElse("");
        return new TeamPayloads.RunDetail(true, run.id(), agentId, name, run.taskId(), title, run.status().name(), run.summary(), run.branch(), run.commit(),
            run.changedFiles(), run.tests().name(), run.testSummary(), run.outputTail(), run.decision().name(),
            (int) Math.max(0, Duration.between(run.updatedAt(), Instant.now()).getSeconds()));
    }
}
