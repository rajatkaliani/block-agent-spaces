package dev.blockagentspaces.test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.blockagentspaces.bridge.LocalBridge;
import dev.blockagentspaces.network.GraphPayloads;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/**
 * Uses the mod the way a person would: sets it up, looks for who is stuck, opens a notebook, and
 * reads the graph with a small team and then a messy one. Screenshots record what they would see.
 */
@SuppressWarnings("UnstableApiUsage")
public final class JobWalkthroughTest implements FabricClientGameTest {
    private static final String[] STATES = {"working", "blocked", "reviewing", "complete", "idle"};
    private static final String[] TYPES = {"file", "ticket", "note", "review", "workspace", "history"};
    private final HttpClient http = HttpClient.newHttpClient();

    @Override
    public void runTest(ClientGameTestContext context) {
        ordinaryWorld(context);
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("gamemode creative @a");
            server.runCommand("time set noon");
            server.runCommand("tp @p 0.5 ~ 0.5 180 0");
            context.waitTicks(10);
            server.runCommand("execute as @p at @s run summon marker ~ ~ ~ {Tags:[\"walkthrough_origin\"]}");
            server.runCommand("execute as @p at @s run blockagents start");
            context.waitTicks(40);
            context.takeScreenshot("job6-first-screen");
            context.setScreen(() -> null);
            server.runCommand("gamemode spectator @a");

            shot(context, world, "job1-agents-inside", -13, 1.2, -7.6, 180, 10);
            shot(context, world, "job1-goat", -4.5, 1.2, -8, 180, 10);
            shot(context, world, "job4-board-from-inside", -13, 1.2, -13, 0, 5);
            shot(context, world, "job5-graph-room", -1.5, 1.2, -10.5, 270, 0);

            post("/v1/agents", agent("builder", "Builder", "blocked", "ticket-101", "Needs a decision: which JDK should CI use?"));
            context.waitTicks(60);
            shot(context, world, "job3-after-builder-blocked", -13, 1.2, -7.6, 180, 10);

            open(context, "goat", "job2-goat-notebook");
            open(context, "builder", "job4-builder-notebook");
            graph(context, "job5-graph-small");

            messyProject();
            context.waitTicks(60);
            shot(context, world, "messy-agents-inside", -13, 1.2, -7.6, 180, 10);
            graph(context, "messy-graph");
            context.runOnClient(client -> ClientPlayNetworking.send(new GraphPayloads.Request("node-7")));
            context.waitTicks(20);
            context.takeScreenshot("messy-graph-focused");
            context.setScreen(() -> null);
        }
    }

    /** Most people will not start in a superflat world. */
    private void ordinaryWorld(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false).create()) {
            world.getConnection().waitForChunksRender();
            world.getServer().runCommand("execute as @p at @s run blockagents start");
            context.waitTicks(30);
            context.takeScreenshot("job6-ordinary-world");
        }
    }

    private static void shot(ClientGameTestContext context, TestSingleplayerContext world, String name, double x, double y, double z, float yaw, float pitch) {
        world.getServer().runCommand("execute at @e[tag=walkthrough_origin,limit=1] run tp @p ~" + x + " ~" + y + " ~" + z + " " + yaw + " " + pitch);
        context.waitTicks(20);
        world.getConnection().waitForChunksRender();
        context.takeScreenshot(name);
    }

    private static void open(ClientGameTestContext context, String agent, String name) {
        context.runOnClient(client -> ClientPlayNetworking.send(new GraphPayloads.OpenAgent(agent)));
        context.waitTicks(20);
        context.takeScreenshot(name);
        context.setScreen(() -> null);
    }

    private static void graph(ClientGameTestContext context, String name) {
        context.runOnClient(client -> ClientPlayNetworking.send(new GraphPayloads.Request("")));
        context.waitTicks(20);
        context.takeScreenshot(name);
        context.setScreen(() -> null);
    }

    /** Twenty agents and three hundred nodes, posted through the real bridge. */
    private void messyProject() {
        for (int i = 0; i < 300; i++) {
            JsonObject node = new JsonObject();
            node.addProperty("id", "node-" + i);
            node.addProperty("label", "src/module" + i % 23 + "/Component" + i + ".java");
            node.addProperty("type", TYPES[i % TYPES.length]);
            post("/v1/graph/nodes", node);
            if (i == 0) continue;
            JsonObject edge = new JsonObject();
            edge.addProperty("id", "edge-" + i);
            edge.addProperty("sourceId", "node-" + i);
            edge.addProperty("targetId", "node-" + (i < 24 ? 0 : i % 23 + 1));
            edge.addProperty("relationship", "depends_on");
            post("/v1/graph/edges", edge);
        }
        for (int i = 0; i < 20; i++)
            post("/v1/agents", agent("agent-" + i, "Agent " + i, STATES[i % STATES.length], "node-" + i, "Working through module " + i));
    }

    private static JsonObject agent(String id, String name, String state, String ticket, String detail) {
        JsonObject agent = new JsonObject();
        agent.addProperty("id", id);
        agent.addProperty("displayName", name);
        agent.addProperty("state", state);
        agent.addProperty("taskId", ticket);
        agent.addProperty("ticketId", ticket);
        agent.addProperty("detail", detail);
        JsonArray focus = new JsonArray();
        focus.add(ticket);
        agent.add("graphFocus", focus);
        return agent;
    }

    private void post(String path, JsonObject body) {
        try {
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + LocalBridge.PORT + path))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(),
                HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 202) throw new AssertionError(path + " returned " + response.statusCode() + ": " + response.body());
        } catch (java.io.IOException | InterruptedException failure) {
            throw new AssertionError("could not reach the bridge at " + path, failure);
        }
    }
}
