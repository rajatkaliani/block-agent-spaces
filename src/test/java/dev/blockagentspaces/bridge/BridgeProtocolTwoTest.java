package dev.blockagentspaces.bridge;

import dev.blockagentspaces.model.Command;
import dev.blockagentspaces.model.Run;
import dev.blockagentspaces.service.WorldState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The second version of the bridge: work queued in the game, questions, runs, removal and big graphs. */
class BridgeProtocolTwoTest {
    private final WorldState state = new WorldState();
    private final HttpClient client = HttpClient.newHttpClient();
    private LocalBridge bridge;

    @BeforeEach void start() throws Exception {
        bridge = new LocalBridge(state, 0, BridgeAccessPolicy.configured("secret", false), state::markExternalUpdate);
        bridge.start();
    }
    @AfterEach void stop() { bridge.stop(); }

    @Test void aRunnerClaimsQueuedWorkOnceAndReportsHowItWent() throws Exception {
        Command command = state.enqueue(Command.ASSIGN, "ada", Map.of("title", "Fix the \"login\" bug"));

        String queued = get("/v1/commands?status=queued").body();
        assertTrue(queued.contains(command.id()));
        assertTrue(queued.contains("Fix the \\\"login\\\" bug"));
        assertEquals(202, post("/v1/commands/claim", "{\"id\":\"" + command.id() + "\"}").statusCode());
        assertEquals(400, post("/v1/commands/claim", "{\"id\":\"" + command.id() + "\"}").statusCode(), "a second runner must not get the same work");
        assertEquals("[]", get("/v1/commands?status=queued").body());
        assertEquals(202, post("/v1/commands/result", "{\"id\":\"" + command.id() + "\",\"ok\":false,\"detail\":\"no such repo\"}").statusCode());

        assertEquals(Command.Status.FAILED, state.command(command.id()).orElseThrow().status());
        assertEquals("no such repo", state.command(command.id()).orElseThrow().detail());
    }

    @Test void aQuestionIsStoredAndTheAnswerGivenInTheGameIsReadBack() throws Exception {
        assertEquals(202, post("/v1/requests", "{\"id\":\"q1\",\"agentId\":\"ada\",\"kind\":\"approval\",\"prompt\":\"Run npm install?\",\"options\":[\"Allow\",\"Deny\"]}").statusCode());
        assertTrue(get("/v1/requests").body().contains("\"answered\":false"));

        state.answerRequest("q1", "Allow");
        // The runner asking again must not wipe the answer.
        post("/v1/requests", "{\"id\":\"q1\",\"agentId\":\"ada\",\"prompt\":\"Run npm install?\"}");

        String body = get("/v1/requests").body();
        assertTrue(body.contains("\"answered\":true"));
        assertTrue(body.contains("\"answer\":\"Allow\""));
    }

    @Test void aRunCarriesChangedFilesAndTheTestResult() throws Exception {
        assertEquals(202, post("/v1/runs", "{\"id\":\"r1\",\"agentId\":\"ada\",\"taskId\":\"T-1\",\"status\":\"succeeded\",\"summary\":\"Done\",\"branch\":\"agent/ada/T-1\",\"changedFiles\":[\"src/a.py\",\"tests/test_a.py\"],\"tests\":\"failed\",\"testSummary\":\"1 failed, 9 passed\"}").statusCode());
        assertEquals(400, post("/v1/runs", "{\"id\":\"r2\",\"agentId\":\"ada\",\"status\":\"merged\"}").statusCode());

        Run run = state.run("r1").orElseThrow();
        assertEquals(Run.Tests.FAILED, run.tests());
        assertEquals(2, run.changedFiles().size());
        assertTrue(run.awaitingReview());
        assertTrue(get("/v1/runs").body().contains("\"decision\":\"PENDING\""));
    }

    @Test void aRunWithNoTestReportSaysUnknownRatherThanPassed() throws Exception {
        post("/v1/runs", "{\"id\":\"r1\",\"agentId\":\"ada\",\"status\":\"succeeded\"}");
        assertEquals(Run.Tests.UNKNOWN, state.run("r1").orElseThrow().tests());
    }

    @Test void agentsAndNodesCanBeRemovedAndLinksGoWithTheirNode() throws Exception {
        post("/v1/agents", "{\"id\":\"ada\",\"state\":\"working\",\"provider\":\"claude\",\"role\":\"developer\"}");
        post("/v1/graph/batch", "{\"nodes\":[{\"id\":\"a\",\"label\":\"a.py\",\"type\":\"file\",\"attributes\":{\"path\":\"src/a.py\",\"owner\":\"ada\"}},{\"id\":\"b\",\"label\":\"b.py\",\"type\":\"file\"}],\"edges\":[{\"id\":\"a-b\",\"sourceId\":\"a\",\"targetId\":\"b\",\"relationship\":\"imports\"}]}");
        assertTrue(get("/v1/agents").body().contains("\"provider\":\"claude\""));
        assertTrue(get("/v1/graph/nodes").body().contains("\"path\":\"src/a.py\""));

        assertEquals(202, delete("/v1/agents?id=ada").statusCode());
        assertEquals(404, delete("/v1/agents?id=ada").statusCode());
        assertEquals(202, delete("/v1/graph/nodes?id=a").statusCode());

        assertTrue(state.agents().isEmpty());
        assertEquals(1, state.nodes().size());
        assertTrue(state.edges().isEmpty());
    }

    @Test void removalNeedsThePairingTokenToo() throws Exception {
        state.putAgent(new dev.blockagentspaces.model.Agent("ada", "Ada", null, "", "", "", "", "", "", "", null, null));
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/v1/agents?id=ada")).DELETE().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(403, response.statusCode());
        assertEquals(1, state.agents().size());
    }

    @Test void aBatchWithOneBadItemStoresNothing() throws Exception {
        HttpResponse<String> response = post("/v1/graph/batch", "{\"nodes\":[{\"id\":\"a\",\"label\":\"a\",\"type\":\"file\"},{\"label\":\"missing id\",\"type\":\"file\"}]}");
        assertEquals(400, response.statusCode());
        assertTrue(state.nodes().isEmpty());
    }

    @Test void fiveHundredNodesArriveInOneRequestAndReadBackInPages() throws Exception {
        StringBuilder body = new StringBuilder("{\"nodes\":[");
        for (int i = 0; i < 500; i++) body.append(i == 0 ? "" : ",").append("{\"id\":\"n").append(String.format("%03d", i)).append("\",\"label\":\"src/module/file").append(i).append(".py\",\"type\":\"file\"}");
        body.append("],\"edges\":[");
        for (int i = 1; i < 500; i++) body.append(i == 1 ? "" : ",").append("{\"id\":\"e").append(i).append("\",\"sourceId\":\"n000\",\"targetId\":\"n").append(String.format("%03d", i)).append("\",\"relationship\":\"contains\"}");
        body.append("]}");

        assertEquals(202, post("/v1/graph/batch", body.toString()).statusCode());
        HttpResponse<String> page = get("/v1/graph/nodes?offset=490&limit=20");

        assertEquals(500, state.nodes().size());
        assertEquals(499, state.edges().size());
        assertEquals("500", page.headers().firstValue("X-Total-Count").orElseThrow());
        assertEquals(10, page.body().split("\"id\"").length - 1);
    }

    @Test void theRunnerHeartbeatRecordsItsSetupChecks() throws Exception {
        assertEquals("null", get("/v1/runner").body());
        assertEquals(202, post("/v1/runner", "{\"id\":\"runner\",\"repo\":\"my-app\",\"checks\":{\"git\":\"ok: 2.45\",\"claude\":\"missing: run claude and sign in\"}}").statusCode());

        assertEquals(1, state.runner().orElseThrow().missing());
        assertTrue(state.lastHeardAt().isPresent());
        assertTrue(get("/v1/snapshot").body().contains("\"runner\":{\"id\":\"runner\""));
    }

    @Test void olderAdaptersStillWork() throws Exception {
        assertEquals(202, post("/v1/agents", "{\"id\":\"builder\",\"displayName\":\"Builder\",\"state\":\"WORKING\",\"taskId\":\"t\",\"graphFocus\":[\"a\"]}").statusCode());
        assertEquals(202, post("/v1/graph/nodes", "{\"id\":\"a\",\"label\":\"A\",\"type\":\"file\"}").statusCode());
        assertEquals(202, post("/v1/messages", "{\"id\":\"m1\",\"from\":\"builder\",\"to\":\"minecraft-player\",\"body\":\"hi\"}").statusCode());
        assertTrue(get("/v1/graph/nodes").body().startsWith("[{\"id\":\"a\",\"label\":\"A\",\"type\":\"file\""));
        assertTrue(get("/health").body().contains("\"protocol\":2"));
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }
    private HttpResponse<String> delete(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(path)).header("Authorization", "Bearer secret").DELETE().build(), HttpResponse.BodyHandlers.ofString());
    }
    private HttpResponse<String> post(String path, String body) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(path)).header("Content-Type", "application/json").header("Authorization", "Bearer secret").POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }
    private URI uri(String path) { return URI.create("http://127.0.0.1:" + bridge.port() + path); }
}
