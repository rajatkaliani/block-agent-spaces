package dev.blockagentspaces;

import dev.blockagentspaces.bridge.LocalBridge;
import dev.blockagentspaces.command.BlockAgentsCommands;
import dev.blockagentspaces.service.WorldState;
import dev.blockagentspaces.service.AgentCommunicationService;
import dev.blockagentspaces.service.WorkspaceAutoRefresher;
import dev.blockagentspaces.service.RuntimeStatePersistence;
import dev.blockagentspaces.network.ConversationPayloads;
import dev.blockagentspaces.network.GraphPayloads;
import dev.blockagentspaces.setup.RunnerInstaller;
import dev.blockagentspaces.world.WorkspaceBuilder;
import dev.blockagentspaces.world.ObservatoryBlocks;
import dev.blockagentspaces.network.TeamPayloads;
import dev.blockagentspaces.team.TeamBroadcaster;
import dev.blockagentspaces.bridge.BridgeAccessPolicy;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class BlockAgentSpacesMod implements ModInitializer {
    public static final String MOD_ID = "block_agent_spaces";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    private static long workMicros, worstMicros;
    private static int workTicks;
    private final WorldState worldState = new WorldState();
    private final WorkspaceBuilder workspaceBuilder = new WorkspaceBuilder();
    private final WorkspaceAutoRefresher autoRefresher = new WorkspaceAutoRefresher(worldState, workspaceBuilder);
    private final RuntimeStatePersistence runtimePersistence = new RuntimeStatePersistence(worldState);
    /** The game makes its own pairing token and keeps it here; a runner on the same computer reads it. */
    public static final String TOKEN_FILE = "block_agent_spaces/bridge-token.txt";
    private final LocalBridge bridge = new LocalBridge(worldState, LocalBridge.PORT,
        BridgeAccessPolicy.fromEnvironmentOrFile(FabricLoader.getInstance().getConfigDir().resolve(TOKEN_FILE)), autoRefresher::requestExternalUpdate);
    private final TeamBroadcaster team = new TeamBroadcaster(worldState, bridge);

    @Override
    public void onInitialize() {
        ObservatoryBlocks.register();
        PayloadTypeRegistry.clientboundPlay().register(TeamPayloads.Status.TYPE, TeamPayloads.Status.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(TeamPayloads.RunDetail.TYPE, TeamPayloads.RunDetail.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(TeamPayloads.OpenSetup.TYPE, TeamPayloads.OpenSetup.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(TeamPayloads.GiveWork.TYPE, TeamPayloads.GiveWork.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(TeamPayloads.Answer.TYPE, TeamPayloads.Answer.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(TeamPayloads.Decide.TYPE, TeamPayloads.Decide.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(TeamPayloads.AgentAction.TYPE, TeamPayloads.AgentAction.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(TeamPayloads.RunRequest.TYPE, TeamPayloads.RunRequest.CODEC);
        team.registerReceivers();
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> team.sendTo(handler.getPlayer()));
        PayloadTypeRegistry.clientboundPlay().register(ConversationPayloads.Open.TYPE, ConversationPayloads.Open.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ConversationPayloads.Update.TYPE, ConversationPayloads.Update.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ConversationPayloads.SendResult.TYPE, ConversationPayloads.SendResult.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(GraphPayloads.Open.TYPE, GraphPayloads.Open.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(GraphPayloads.Update.TYPE, GraphPayloads.Update.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(GraphPayloads.Request.TYPE, GraphPayloads.Request.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(GraphPayloads.Refresh.TYPE, GraphPayloads.Refresh.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(GraphPayloads.OpenAgent.TYPE, GraphPayloads.OpenAgent.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ConversationPayloads.Send.TYPE, ConversationPayloads.Send.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ConversationPayloads.Refresh.TYPE, ConversationPayloads.Refresh.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ConversationPayloads.ClearFocus.TYPE, ConversationPayloads.ClearFocus.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(ConversationPayloads.Send.TYPE, (payload, context) -> {
            // The local bridge has one stable player identity. Display names are
            // presentation only; leaking them into the protocol made notebook
            // messages invisible to adapters expecting minecraft-player.
            AgentCommunicationService communication = new AgentCommunicationService(worldState);
            AgentCommunicationService.SendResult result = communication.sendFromMinecraft(payload.agentId(), payload.body());
            if (result.sent()) ServerPlayNetworking.send(context.player(), new ConversationPayloads.Update(AgentInteractionHandler.notebookSnapshot(communication, result.agent())));
            ServerPlayNetworking.send(context.player(), new ConversationPayloads.SendResult(payload.agentId(), payload.requestId(), result.sent(), result.sent()
                ? communication.notebookStatus(result.agent().id())
                : result.error()));
        });
        ServerPlayNetworking.registerGlobalReceiver(ConversationPayloads.Refresh.TYPE, (payload, context) -> {
            AgentCommunicationService communication = new AgentCommunicationService(worldState);
            communication.findAgent(payload.agentId()).ifPresent(agent -> ServerPlayNetworking.send(context.player(), new ConversationPayloads.Update(AgentInteractionHandler.notebookSnapshot(communication, agent))));
        });
        ServerPlayNetworking.registerGlobalReceiver(ConversationPayloads.ClearFocus.TYPE, (payload, context) -> {
            if (workspaceBuilder.clearInstallationFocus(context.player())) autoRefresher.requestReconciliation();
        });
        ServerPlayNetworking.registerGlobalReceiver(GraphPayloads.Request.TYPE, (payload, context) ->
            ServerPlayNetworking.send(context.player(), GraphPayloads.Open.from(worldState, payload.selected())));
        ServerPlayNetworking.registerGlobalReceiver(GraphPayloads.Refresh.TYPE, (payload, context) ->
            ServerPlayNetworking.send(context.player(), GraphPayloads.Update.from(worldState, payload.signature())));
        ServerPlayNetworking.registerGlobalReceiver(GraphPayloads.OpenAgent.TYPE, (payload, context) -> {
            AgentCommunicationService communication = new AgentCommunicationService(worldState);
            communication.findAgent(payload.agentId()).ifPresent(agent -> AgentInteractionHandler.openNotebook(context.player(), communication, agent));
        });
        BlockAgentsCommands.register(worldState, bridge, workspaceBuilder);
        BlockAgentsCommands.runnerPath(RunnerInstaller.install(FabricLoader.getInstance().getConfigDir().resolve("block_agent_spaces")));
        AgentInteractionHandler.register(worldState, workspaceBuilder, autoRefresher);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            long began = System.nanoTime();
            WorkspaceAutoRefresher.RefreshReport report = autoRefresher.tick(server);
            if (report.protectedInstallations() > 0) LOGGER.info("Left {} block(s) alone in an observatory because a player changed them", report.protectedInstallations());
            runtimePersistence.tick(server);
            team.tick(server);
            // Smoothness is a promise, so the mod's whole cost on the server is measured and said out loud once a minute.
            long tookMicros = (System.nanoTime() - began) / 1000;
            workMicros += tookMicros;
            worstMicros = Math.max(worstMicros, tookMicros);
            if (++workTicks >= 1200) {
                LOGGER.info("Everything this mod did on the server over the last minute: {} ms in total, slowest tick {} ms", workMicros / 1000, worstMicros / 1000);
                workMicros = 0; worstMicros = 0; workTicks = 0;
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            boolean restored = runtimePersistence.restore(server);
            if (!restored) worldState.seedExample();
            else LOGGER.info("Restored Block Agent Spaces runtime state; waiting for the local adapter to publish fresh updates");
            try {
                bridge.start();
                worldState.setBridgeAvailable(true);
                LOGGER.info("Block Agent Spaces bridge listening on http://127.0.0.1:{}", LocalBridge.PORT);
            } catch (Exception e) {
                worldState.setBridgeAvailable(false);
                LOGGER.error("Could not start local bridge; in-game commands remain available", e);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            bridge.stop();
            worldState.setBridgeAvailable(false);
            runtimePersistence.flush(server);
        });
    }
}
