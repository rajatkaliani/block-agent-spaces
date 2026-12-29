package dev.blockagentspaces.test;

import dev.blockagentspaces.bridge.LocalBridge;
import com.mojang.blaze3d.platform.InputConstants;
import dev.blockagentspaces.client.BlockAgentSpacesClient;
import dev.blockagentspaces.network.GraphPayloads;
import dev.blockagentspaces.network.TeamPayloads;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/**
 * Uses the mod the way a person would, through the real game and the real bridge, and photographs
 * what they would see: a first start, a working team, someone who needs an answer, finished work to
 * review, the runner going quiet, and a messy project with many agents and hundreds of graph nodes.
 */
@SuppressWarnings("UnstableApiUsage")
public final class JobWalkthroughTest implements FabricClientGameTest {
    private static final String[] STATES = {"working", "blocked", "reviewing", "complete", "idle"};
    private final HttpClient http = HttpClient.newHttpClient();
    private volatile String heartbeat;
    private volatile boolean beating;

    @Override
    public void runTest(ClientGameTestContext context) {
        ordinaryWorld(context);
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("gamemode creative @a");
            server.runCommand("time set noon");
            server.runCommand("tp @p 0.5 ~ 0.5 180 0");
            context.waitTicks(10);
            // The observatory is centred on where the player stands; the marker keeps that spot for the camera.
            server.runCommand("execute as @p at @s run summon marker ~ ~ ~ {Tags:[\"walkthrough_origin\"]}");
            server.runCommand("execute as @p at @s run blockagents start");
            context.waitTicks(60);
            world.getConnection().waitForChunksRender();
            // Job 6: starting for the first time with nothing set up shows what is missing, by itself.
            context.takeScreenshot("1-setup-required");
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            context.waitTicks(10);
            context.takeScreenshot("1-first-start-example-data");
            // Job 6: a fresh install asks what to do next.
            askSetup(context);
            context.takeScreenshot("1-setup-fresh-install");
            context.waitTicks(220); // let the answer fade from chat before the room is photographed

            realTeam();
            context.waitTicks(80);
            ground(context, world, "2-team-from-entrance", 0, 1, 12, 180, -4);
            air(context, world, "2-overview", 0, 15, 21, 180, 38);
            ground(context, world, "2-east-wing", 6, 1, 0, 250, -14);
            ground(context, world, "2-lead-and-west", 3, 1, 7, 150, -12);
            ground(context, world, "2-ticket-board", 0, 1, -3, 180, -16);
            // The same live team after dark: lamps and lanterns should carry the state on their own.
            server.runCommand("time set midnight");
            context.waitTicks(20);
            ground(context, world, "2-team-at-night", 0, 1, 12, 180, -4);
            ground(context, world, "2-east-wing-at-night", 6, 1, 0, 250, -14);
            server.runCommand("time set noon");
            context.waitTicks(20);

            askSetup(context);
            context.takeScreenshot("2-setup-runner-connected");
            context.waitTicks(220);

            ground(context, world, "3-give-work", 0, 1, 12, 180, -4, () -> context.runOnClient(client -> BlockAgentSpacesClient.openGiveWork()));
            ground(context, world, "4-needs-me", 0, 1, 12, 180, -4, () -> context.runOnClient(client -> BlockAgentSpacesClient.openNext()));
            ground(context, world, "5-review", 0, 1, 12, 180, -4, () -> context.runOnClient(client -> ClientPlayNetworking.send(new TeamPayloads.RunRequest("tess"))));
            ground(context, world, "5-notebook", 0, 1, 12, 180, -4, () -> context.runOnClient(client -> ClientPlayNetworking.send(new GraphPayloads.OpenAgent("ada"))));

            // Nothing is heard from the runner for longer than its allowed silence.
            heartbeat = null;
            context.waitTicks(520);
            ground(context, world, "6-runner-offline", 0, 1, 12, 180, -4);
            ground(context, world, "6-runner-offline-close", 6, 1, 0, 250, -14);

            messyProject();
            context.waitTicks(100);
            ground(context, world, "7-messy-from-entrance", 0, 1, 12, 180, -4);
            air(context, world, "7-messy-overview", 0, 15, 21, 180, 38);
            ground(context, world, "7-messy-board", 0, 1, -3, 180, -16);
            ground(context, world, "7-messy-graph", 0, 1, 12, 180, -4, () -> context.runOnClient(client -> ClientPlayNetworking.send(new GraphPayloads.Request(""))));
            // Asked with the keyboard alone: type a word, step down the matches, step into one.
            ground(context, world, "7-messy-graph-search", 0, 1, 12, 180, -4, () -> {
                context.runOnClient(client -> ClientPlayNetworking.send(new GraphPayloads.Request("")));
                context.waitTicks(15);
                context.getInput().typeChars("token");
                context.getInput().pressKey(InputConstants.KEY_DOWN);
            });
            ground(context, world, "7-messy-graph-focused", 0, 1, 12, 180, -4, () -> {
                context.runOnClient(client -> ClientPlayNetworking.send(new GraphPayloads.Request("node-3")));
                context.waitTicks(15);
                context.getInput().pressKey(InputConstants.KEY_DOWN);
            });
            ground(context, world, "7-messy-graph-ticket", 0, 1, 12, 180, -4, () -> context.runOnClient(client -> ClientPlayNetworking.send(new GraphPayloads.Request("M-103"))));

            // A player builds on the deck; the room must keep updating around it and leave it alone.
            server.runCommand("execute at @e[tag=walkthrough_origin,limit=1] run setblock ~1 ~ ~10 minecraft:crafting_table");
            server.runCommand("execute at @e[tag=walkthrough_origin,limit=1] run setblock ~1 ~1 ~10 minecraft:lantern");
            post("/v1/agents", "{\"id\":\"agent-0\",\"displayName\":\"Agent 0\",\"state\":\"blocked\",\"taskId\":\"T-0\",\"detail\":\"Cannot reach the database\"}");
            context.waitTicks(60);
            ground(context, world, "8-player-blocks-kept", 3, 1, 13, 150, 20);

            server.runCommand("time set midnight");
            context.waitTicks(40);
            ground(context, world, "9-night", 0, 1, 12, 180, -4);
            air(context, world, "9-night-overview", 0, 15, 21, 180, 38);

            costs(context, world);
            startedByTheGame(context, world);
        }
    }

    /**
     * Once the server has settled: what a plain stretch of this world costs to draw, what the room adds, and what
     * one of our screens adds with and without the blurred background behind it.
     */
    private static void costs(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("time set noon");
        context.waitTicks(400);
        move(context, world, 400, 1, 400, 0, -4);
        context.waitTicks(100);
        pace(context, "baseline: plain flat world, far from the room");
        move(context, world, 0, 1, 12, 180, -4);
        context.waitTicks(100);
        pace(context, "baseline: the room in view, no screen open");
        context.runOnClient(client -> ClientPlayNetworking.send(new GraphPayloads.Request("")));
        context.waitTicks(60);
        pace(context, "graph screen open");
        context.setScreen(() -> null);
        context.runOnClient(client -> BlockAgentSpacesClient.openGiveWork());
        context.waitTicks(60);
        pace(context, "give work screen open");
        context.setScreen(() -> null);
        // One of the game's own screens, with its usual blur and then without, as the yardstick.
        context.setScreen(() -> new net.minecraft.client.gui.screens.GenericMessageScreen(net.minecraft.network.chat.Component.literal("A screen of the game's own")));
        context.waitTicks(60);
        pace(context, "one of the game's own screens, blurred as usual");
        int[] blur = new int[1];
        context.runOnClient(client -> { blur[0] = client.options.menuBackgroundBlurriness().get(); client.options.menuBackgroundBlurriness().set(0); });
        context.waitTicks(40);
        pace(context, "one of the game's own screens, blur turned off");
        context.setScreen(() -> null);
        context.runOnClient(client -> client.options.menuBackgroundBlurriness().set(blur[0]));
        context.waitTicks(20);
    }

    /**
     * Job 6, for real: with no runner answering, the player types a repo folder on the setup screen and picks practice
     * mode, and the game itself starts the real runner script, which then says hello over the bridge. No terminal.
     */
    private void startedByTheGame(ClientGameTestContext context, TestSingleplayerContext world) {
        heartbeat = null;
        world.getServer().runCommand("time set noon");
        context.waitTicks(520); // longer than the runner's allowed silence
        java.nio.file.Path repo;
        try {
            repo = java.nio.file.Files.createTempDirectory("block-agents-started").resolve("my-app");
            java.nio.file.Files.createDirectories(repo.resolve("src"));
            java.nio.file.Files.writeString(repo.resolve("src/app.py"), "print('hello')\n");
            if (new ProcessBuilder("git", "init", "-q", repo.toString()).inheritIO().start().waitFor() != 0) throw new IllegalStateException("git init failed");
        } catch (java.io.IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
        // All but the last letter is filled in, and the last is typed, so the field is known to take typing here.
        String folder = repo.toString();
        context.runOnClient(client -> BlockAgentSpacesClient.openSetup(folder.substring(0, folder.length() - 1)));
        context.waitTicks(10);
        context.getInput().typeChars(folder.substring(folder.length() - 1));
        context.waitTicks(5);
        context.takeScreenshot("10-setup-folder-typed");
        context.getInput().pressKey(InputConstants.KEY_TAB);
        context.getInput().pressKey(InputConstants.KEY_TAB);
        context.getInput().pressKey(InputConstants.KEY_RETURN); // the Practice mode button
        context.waitTicks(8);
        context.takeScreenshot("10-setup-runner-starting");
        context.waitTicks(240);
        context.takeScreenshot("10-setup-runner-started-by-game");
        boolean[] alive = new boolean[1];
        String[] failure = new String[1];
        context.runOnClient(client -> { alive[0] = dev.blockagentspaces.client.RunnerProcess.alive(); failure[0] = dev.blockagentspaces.client.RunnerProcess.failure(); });
        String[] readiness = new String[1];
        context.runOnClient(client -> readiness[0] = BlockAgentSpacesClient.readiness());
        context.runOnClient(client -> dev.blockagentspaces.client.RunnerProcess.stop());
        if (!alive[0]) throw new AssertionError("The game did not keep the runner running. " + failure[0]);
        if (!"PRACTICE".equals(readiness[0])) throw new AssertionError("The runner the game started never said hello in practice mode: " + readiness[0]);
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
    }

    /** Most people will not start in a superflat world: trees, slopes and water must all be fine. */
    private void ordinaryWorld(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false).create()) {
            world.getConnection().waitForChunksRender();
            world.getServer().runCommand("time set noon");
            context.waitTicks(40);
            pace(context, "plain world, before the room is built");
            world.getServer().runCommand("execute as @p at @s run blockagents start");
            context.waitTicks(60);
            world.getConnection().waitForChunksRender();
            pace(context, "same world, with the room built");
            context.takeScreenshot("0-ordinary-world-arrival");
            world.getServer().runCommand("gamemode spectator @a");
            world.getServer().runCommand("execute as @p at @s run tp @s ~ ~14 ~10 180 40");
            context.waitTicks(30);
            world.getConnection().waitForChunksRender();
            context.takeScreenshot("0-ordinary-world-overview");
        }
    }

    private static void ground(ClientGameTestContext context, TestSingleplayerContext world, String name, double x, double y, double z, float yaw, float pitch) {
        ground(context, world, name, x, y, z, yaw, pitch, null);
    }

    /** Types the setup command into chat as a player would, so its answer shows on their screen. */
    private static void askSetup(ClientGameTestContext context) {
        context.getInput().pressKey(options -> options.keyChat);
        context.waitTicks(3);
        context.getInput().typeChars("/blockagents setup");
        context.getInput().pressKey(InputConstants.KEY_RETURN);
        context.waitTicks(15);
    }

    /** Stands the player on the deck, optionally opens a screen, and photographs what they see with the status strip showing. */
    /**
     * How long the game takes to draw and tick, as wall-clock time per step, so the cost of the room and of each
     * screen can be compared with the plain world on the same machine. The test steps one frame per tick.
     */
    private static void pace(ClientGameTestContext context, String label) {
        dev.blockagentspaces.client.UiScreen.ownMicrosPerFrame();
        long began = System.nanoTime();
        context.waitTicks(40);
        long perStep = (System.nanoTime() - began) / 40_000;
        int[] entities = new int[2];
        context.runOnClient(client -> {
            if (client.level == null) return;
            for (var entity : client.level.entitiesForRendering()) { entities[0]++; if (entity instanceof net.minecraft.world.entity.Display) entities[1]++; }
        });
        long[] own = new long[1];
        context.runOnClient(client -> own[0] = dev.blockagentspaces.client.UiScreen.ownMicrosPerFrame());
        dev.blockagentspaces.BlockAgentSpacesMod.LOGGER.info("PACE {}: {} microseconds per frame and tick, of which {} in our screen's own code, {} entities of which {} are displays", label, perStep, own[0], entities[0], entities[1]);
    }

    private static void ground(ClientGameTestContext context, TestSingleplayerContext world, String name, double x, double y, double z, float yaw, float pitch, Runnable open) {
        world.getServer().runCommand("gamemode creative @a");
        move(context, world, x, y, z, yaw, pitch);
        if (open != null) { open.run(); context.waitTicks(25); }
        pace(context, name);
        context.takeScreenshot(name);
        if (open != null) context.setScreen(() -> null);
    }

    private static void air(ClientGameTestContext context, TestSingleplayerContext world, String name, double x, double y, double z, float yaw, float pitch) {
        world.getServer().runCommand("gamemode spectator @a");
        move(context, world, x, y, z, yaw, pitch);
        context.takeScreenshot(name);
    }

    private static void move(ClientGameTestContext context, TestSingleplayerContext world, double x, double y, double z, float yaw, float pitch) {
        world.getServer().runCommand("execute at @e[tag=walkthrough_origin,limit=1] run tp @p ~" + x + " ~" + y + " ~" + z + " " + yaw + " " + pitch);
        context.waitTicks(20);
        world.getConnection().waitForChunksRender();
    }

    /** A lead and five agents in every state, with a question waiting, a passed run to review and a failed one. */
    private void realTeam() {
        runnerSays("{\"id\":\"runner\",\"repo\":\"my-app\"," + places() + "\"checks\":{\"git\":\"ok: 2.45\",\"claude\":\"ok: signed in\",\"codex\":\"ok: signed in\"}}");
        post("/v1/tasks", "{\"id\":\"T-1\",\"title\":\"Fix the login redirect\",\"status\":\"in_progress\"}");
        post("/v1/tasks", "{\"id\":\"T-2\",\"title\":\"Add rate limiting\",\"status\":\"blocked\"}");
        post("/v1/tasks", "{\"id\":\"T-3\",\"title\":\"Migrate user table\",\"status\":\"in_review\"}");
        post("/v1/tasks", "{\"id\":\"T-4\",\"title\":\"Tidy the README\",\"status\":\"accepted\"}");
        post("/v1/tasks", "{\"id\":\"T-5\",\"title\":\"Cache avatar images\",\"status\":\"open\"}");
        post("/v1/tasks", "{\"id\":\"T-6\",\"title\":\"Flaky checkout test\",\"status\":\"in_progress\"}");
        post("/v1/agents", "{\"id\":\"lead\",\"displayName\":\"Lead\",\"state\":\"reviewing\",\"role\":\"lead\",\"provider\":\"claude\",\"taskId\":\"T-3\",\"detail\":\"Reading the migration\"}");
        post("/v1/agents", "{\"id\":\"ada\",\"displayName\":\"Ada\",\"state\":\"working\",\"provider\":\"claude\",\"taskId\":\"T-1\",\"detail\":\"Editing auth/redirect.py\"}");
        post("/v1/agents", "{\"id\":\"bo\",\"displayName\":\"Bo\",\"state\":\"blocked\",\"provider\":\"codex\",\"taskId\":\"T-2\",\"detail\":\"Needs to know which Redis to use\"}");
        post("/v1/agents", "{\"id\":\"tess\",\"displayName\":\"Tess\",\"state\":\"complete\",\"provider\":\"claude\",\"taskId\":\"T-3\",\"detail\":\"Migration written\"}");
        post("/v1/agents", "{\"id\":\"kit\",\"displayName\":\"Kit\",\"state\":\"idle\",\"provider\":\"codex\",\"detail\":\"Waiting for work\"}");
        post("/v1/agents", "{\"id\":\"rui\",\"displayName\":\"Rui\",\"state\":\"working\",\"provider\":\"claude\",\"taskId\":\"T-6\",\"detail\":\"Running the checkout suite\"}");
        post("/v1/requests", "{\"id\":\"q1\",\"agentId\":\"bo\",\"kind\":\"question\",\"prompt\":\"Which Redis should rate limiting use? Background: https://github.com/acme/my-app/pull/42 and docs/limits.md\",\"options\":[\"The shared one\",\"A new instance\",\"In memory for now\"]}");
        post("/v1/runs", "{\"id\":\"r1\",\"agentId\":\"tess\",\"taskId\":\"T-3\",\"status\":\"succeeded\",\"summary\":\"Added the migration and a rollback.\",\"branch\":\"agent/tess/T-3\",\"changedFiles\":[\"db/migrations/0042_users.sql\",\"db/rollback/0042_users.sql\",\"tests/test_migration.py\"],\"tests\":\"passed\",\"testSummary\":\"48 passed\"}");
        post("/v1/runs", "{\"id\":\"r2\",\"agentId\":\"rui\",\"taskId\":\"T-6\",\"status\":\"failed\",\"summary\":\"The suite still fails on checkout.\",\"branch\":\"agent/rui/T-6\",\"changedFiles\":[\"tests/test_checkout.py\"],\"tests\":\"failed\",\"testSummary\":\"2 failed, 31 passed\"}");
    }

    /** Twenty agents, sixty tickets and three hundred graph nodes. */
    private void messyProject() {
        runnerSays("{\"id\":\"runner\",\"repo\":\"my-app\"," + places() + "\"checks\":{\"git\":\"ok: 2.45\",\"claude\":\"ok: signed in\",\"codex\":\"missing: run codex login\"}}");
        // 240 files in nine folders, a dozen of them imported from everywhere, and a node for each ticket.
        String[] folders = {"src/auth", "src/api", "src/ui", "src/db", "src/billing", "src/search", "tests/auth", "tests/api", "docs"};
        String[] names = {"Session", "Token", "Router", "Cache", "Query", "Form", "Invoice", "Index", "Mapper", "Client"};
        StringBuilder batch = new StringBuilder("{\"nodes\":[");
        for (int i = 0; i < 240; i++) batch.append(i == 0 ? "" : ",").append("{\"id\":\"node-").append(i).append("\",\"label\":\"").append(folders[i % folders.length]).append('/')
            .append(names[i % names.length]).append(i).append(".java\",\"type\":\"file\"}");
        for (int i = 0; i < 60; i++) batch.append(",{\"id\":\"M-").append(100 + i).append("\",\"label\":\"M-").append(100 + i).append(" Ticket ").append(i).append("\",\"type\":\"ticket\"}");
        batch.append("],\"edges\":[");
        for (int i = 12; i < 240; i++) batch.append(i == 12 ? "" : ",").append("{\"id\":\"hub-").append(i).append("\",\"sourceId\":\"node-").append(i).append("\",\"targetId\":\"node-").append(i % 12)
            .append("\",\"relationship\":\"imports\"},{\"id\":\"dep-").append(i).append("\",\"sourceId\":\"node-").append(i).append("\",\"targetId\":\"node-").append((i * 7 + 3) % 240).append("\",\"relationship\":\"imports\"}");
        for (int i = 0; i < 60; i++) batch.append(",{\"id\":\"touch-").append(i).append("\",\"sourceId\":\"M-").append(100 + i).append("\",\"targetId\":\"node-").append(i * 4 % 240).append("\",\"relationship\":\"touches\"}");
        post("/v1/graph/batch", batch.append("]}").toString());
        String[] statuses = {"open", "in_progress", "blocked", "in_review", "accepted"};
        for (int i = 0; i < 60; i++) post("/v1/tasks", "{\"id\":\"M-" + (100 + i) + "\",\"title\":\"Ticket " + i + " with a fairly long title\",\"status\":\"" + statuses[i % statuses.length] + "\"}");
        for (int i = 0; i < 20; i++) post("/v1/agents", "{\"id\":\"agent-" + i + "\",\"displayName\":\"Agent " + i + "\",\"state\":\"" + STATES[i % STATES.length]
            + "\",\"taskId\":\"M-" + (100 + i) + "\",\"graphFocus\":[\"node-" + i + "\"],\"detail\":\"Working through module " + i + "\"}");
    }

    /** Like a real runner, keeps saying it is there every few seconds until {@link #heartbeat} is cleared. */
    private static java.nio.file.Path practiceRepo;

    /**
     * A small repository on this machine, so the files the test talks about are really there and the screens
     * can offer to open them. Returns the part of the runner's hello that says where it is.
     */
    private static String places() {
        try {
            if (practiceRepo == null) {
                java.nio.file.Path home = java.nio.file.Files.createTempDirectory("block-agents-practice");
                practiceRepo = home.resolve("my-app");
                String[] folders = {"src/auth", "src/api", "src/ui", "src/db", "src/billing", "src/search", "tests/auth", "tests/api", "docs"};
                String[] names = {"Session", "Token", "Router", "Cache", "Query", "Form", "Invoice", "Index", "Mapper", "Client"};
                for (String folder : folders) java.nio.file.Files.createDirectories(practiceRepo.resolve(folder));
                for (int i = 0; i < 240; i++) java.nio.file.Files.writeString(practiceRepo.resolve(folders[i % folders.length]).resolve(names[i % names.length] + i + ".java"), "// practice\n");
                java.nio.file.Files.writeString(practiceRepo.resolve("docs/limits.md"), "# Limits\n");
                java.nio.file.Path tess = home.resolve("my-app-agents/tess");
                for (String file : new String[] {"db/migrations/0042_users.sql", "db/rollback/0042_users.sql", "tests/test_migration.py"}) {
                    java.nio.file.Files.createDirectories(tess.resolve(file).getParent());
                    java.nio.file.Files.writeString(tess.resolve(file), "-- practice\n");
                }
            }
            String root = practiceRepo.toString().replace("\\", "\\\\");
            return "\"path\":\"" + root + "\",\"worktrees\":\"" + root + "-agents\",\"web\":\"https://github.com/acme/my-app\",";
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void runnerSays(String body) {
        post("/v1/runner", body);
        heartbeat = body;
        if (beating) return;
        beating = true;
        Thread thread = new Thread(() -> {
            while (true) {
                try { Thread.sleep(3000); } catch (InterruptedException stopped) { return; }
                String body2 = heartbeat;
                if (body2 != null) try { post("/v1/runner", body2); } catch (RuntimeException gameClosed) { return; }
            }
        }, "walkthrough-runner");
        thread.setDaemon(true);
        thread.start();
    }

    private void post(String path, String body) {
        try {
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + LocalBridge.PORT + path))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 202) throw new AssertionError(path + " returned " + response.statusCode() + ": " + response.body());
        } catch (java.io.IOException | InterruptedException failure) {
            throw new AssertionError("could not reach the bridge at " + path, failure);
        }
    }
}
