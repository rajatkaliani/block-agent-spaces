package dev.blockagentspaces.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.blockagentspaces.BlockAgentSpacesMod;
import dev.blockagentspaces.network.ConversationPayloads;
import dev.blockagentspaces.network.GraphPayloads;
import dev.blockagentspaces.network.TeamPayloads;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.util.List;

public final class BlockAgentSpacesClient implements ClientModInitializer {
    static KeyMapping giveWork, needsMe, graph, strip;

    @Override public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(BlockAgentSpacesMod.MOD_ID, "main"));
        giveWork = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.block_agent_spaces.give_work", InputConstants.KEY_G, category));
        needsMe = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.block_agent_spaces.needs_me", InputConstants.KEY_N, category));
        graph = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.block_agent_spaces.graph", InputConstants.KEY_K, category));
        strip = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.block_agent_spaces.team", InputConstants.KEY_H, category));
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(BlockAgentSpacesMod.MOD_ID, "team"), TeamHud::extract);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (setupWaiting && client.gui.screen() == null && client.player != null) { setupWaiting = false; client.setScreenAndShow(new SetupScreen()); }
            while (giveWork.consumeClick()) openGiveWork();
            while (needsMe.consumeClick()) openNext();
            while (graph.consumeClick()) ClientPlayNetworking.send(new GraphPayloads.Request(""));
            while (strip.consumeClick()) TeamHud.collapsed = !TeamHud.collapsed;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> { ClientTeam.clear(); setupWaiting = false; RunnerProcess.kill(); });

        ClientPlayNetworking.registerGlobalReceiver(TeamPayloads.Status.TYPE, (payload, context) -> { ClientTeam.receive(payload); RunnerProcess.onFirstStatus(); });
        ClientPlayNetworking.registerGlobalReceiver(TeamPayloads.OpenSetup.TYPE, (payload, context) -> {
            RunnerProcess.startAsLastTime();
            // Never on top of something the player is in the middle of: if the chat box or another screen is open, wait for it to close.
            if (context.client().gui.screen() == null) context.client().setScreenAndShow(new SetupScreen());
            else if (!(context.client().gui.screen() instanceof SetupScreen)) setupWaiting = true;
        });
        ClientPlayNetworking.registerGlobalReceiver(TeamPayloads.RunDetail.TYPE, (payload, context) -> context.client().setScreenAndShow(new ReviewScreen(payload)));
        ClientPlayNetworking.registerGlobalReceiver(ConversationPayloads.Open.TYPE, (payload, context) -> {
            ConversationScreen screen = ConversationScreen.active();
            if (screen != null && screen.displays(payload.agentId())) screen.update(payload);
            else context.client().setScreenAndShow(new ConversationScreen(payload, screen != null ? screen : GraphScreen.active()));
        });
        ClientPlayNetworking.registerGlobalReceiver(ConversationPayloads.Update.TYPE, (payload, context) -> {
            ConversationScreen screen = ConversationScreen.active();
            if (screen != null && screen.displays(payload.snapshot().agentId())) screen.update(payload.snapshot());
        });
        ClientPlayNetworking.registerGlobalReceiver(ConversationPayloads.SendResult.TYPE, (payload, context) -> {
            ConversationScreen screen = ConversationScreen.active();
            if (screen != null && screen.displays(payload.agentId())) screen.sent(payload);
        });
        ClientPlayNetworking.registerGlobalReceiver(GraphPayloads.Open.TYPE, (payload, context) -> context.client().setScreenAndShow(new GraphScreen(payload, ConversationScreen.active())));
        ClientPlayNetworking.registerGlobalReceiver(GraphPayloads.Update.TYPE, (payload, context) -> {
            GraphScreen screen = GraphScreen.active();
            if (screen != null) screen.update(payload);
        });
    }

    /** Giving work needs something that can do it: until setup is done, the key shows setup instead. */
    public static void openGiveWork() {
        TeamPayloads.Status status = ClientTeam.status();
        boolean setUp = status == null || status.ready();
        // If the player has started the runner from the game before, start it again now rather than ask again.
        if (!setUp) RunnerProcess.startAsLastTime();
        Minecraft.getInstance().setScreenAndShow(setUp ? new GiveWorkScreen("") : new SetupScreen());
    }

    private static boolean setupWaiting;

    /** What the game last said about setup, for example READY or NO_RUNNER; empty before it has said anything. */
    public static String readiness() { TeamPayloads.Status status = ClientTeam.status(); return status == null ? "" : status.readiness(); }

    /** The setup screen with a repo folder already filled in. */
    public static void openSetup(String folder) { SetupScreen.folder(folder); openSetup(); }

    public static void openSetup() { Minecraft.getInstance().setScreenAndShow(new SetupScreen()); }

    /** Goes to whoever has been waiting on the player: questions first, then blocked, failed, and reviews. */
    public static void openNext() {
        List<TeamPayloads.Member> waiting = ClientTeam.attention();
        if (waiting.isEmpty()) {
            if (Minecraft.getInstance().player != null) Minecraft.getInstance().player.sendOverlayMessage(net.minecraft.network.chat.Component.literal("Nobody is waiting on you."));
            return;
        }
        openFor(waiting.getFirst());
    }

    static void openFor(TeamPayloads.Member member) {
        if (member.need().equals("REVIEW") || member.need().equals("FAILED")) ClientPlayNetworking.send(new TeamPayloads.RunRequest(member.id()));
        else Minecraft.getInstance().setScreenAndShow(new AttentionScreen(member));
    }
}
