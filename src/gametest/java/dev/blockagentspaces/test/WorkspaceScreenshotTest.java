package dev.blockagentspaces.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/** Builds the example workspace in a flat world and photographs it, so visual changes can be reviewed. */
@SuppressWarnings("UnstableApiUsage")
public final class WorkspaceScreenshotTest implements FabricClientGameTest {
    /** Camera offsets are relative to the player position the workspace is centered on. */
    private record Shot(String name, double x, double y, double z, float yaw, float pitch) { }

    private static final Shot[] SHOTS = {
        new Shot("1-overview", 0, 11, 17, 180, 32),
        new Shot("2-entrance", 0.5, 1, 11, 180, 2),
        new Shot("3-agents", -8, 1.2, 2.5, 180, 8),
        new Shot("4-ticket-board", -8, 1.2, -1, 0, 0),
        new Shot("5-goat", 0.5, 1, 2.5, 180, 8),
        new Shot("6-graph", 4, 1.2, -0.5, 270, 0),
    };

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("gamemode creative @a");
            server.runCommand("time set noon");
            server.runCommand("tp @p 0.5 ~ 0.5 180 0");
            context.waitTicks(10);
            server.runCommand("execute as @p at @s run summon marker ~ ~ ~ {Tags:[\"camera_origin\"]}");
            server.runCommand("execute as @p at @s run blockagents start");
            context.waitTicks(40);
            server.runCommand("gamemode spectator @a");
            for (Shot shot : SHOTS) {
                server.runCommand("execute at @e[tag=camera_origin,limit=1] run tp @p ~" + shot.x() + " ~" + shot.y() + " ~" + shot.z() + " " + shot.yaw() + " " + shot.pitch());
                context.waitTicks(20);
                world.getConnection().waitForChunksRender();
                context.takeScreenshot(shot.name());
            }
        }
    }
}
