package dev.blockagentspaces.bridge;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.blockagentspaces.model.*;
import dev.blockagentspaces.service.WorldState;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.Locale;
import java.util.concurrent.Executors;

/** Loopback-only HTTP boundary between Minecraft and a local agent adapter. */
public final class LocalBridge {
    public static final int PORT = 8787;
    private static final int MAX_REQUEST_BYTES = 16 * 1024;
    /** A whole graph import in one request; everything else stays small. */
    private static final int MAX_BATCH_BYTES = 1024 * 1024;
    private static final int MAX_OUTPUT_LENGTH = 6_000;
    private static final int MAX_ID_LENGTH = 128;
    private static final int MAX_LABEL_LENGTH = 256;
    private static final int MAX_DETAIL_LENGTH = 4_000;
    private final WorldState state;
    private final int requestedPort;
    private final BridgeAccessPolicy access;
    private final Runnable externalStateUpdated;
    private HttpServer server;

    public LocalBridge(WorldState state) { this(state, PORT, BridgeAccessPolicy.fromEnvironment(), () -> { }); }
    /** Use this constructor to schedule presentation refreshes after a validated external mutation. */
    public LocalBridge(WorldState state, Runnable externalStateUpdated) { this(state, PORT, BridgeAccessPolicy.fromEnvironment(), externalStateUpdated); }
    public LocalBridge(WorldState state, int port, BridgeAccessPolicy access) { this(state, port, access, () -> { }); }
    public LocalBridge(WorldState state, int port, BridgeAccessPolicy access, Runnable externalStateUpdated) {
        this.state = state; this.requestedPort = port; this.access = access;
        this.externalStateUpdated = externalStateUpdated == null ? () -> { } : externalStateUpdated;
    }
    public void start() throws IOException {
        if (server != null) return;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", requestedPort), 0);
        server.createContext("/health", x -> safely(x, this::health));
        server.createContext("/v1/snapshot", x -> safely(x, this::snapshot));
        server.createContext("/v1/events", x -> safely(x, this::events));
        server.createContext("/v1/events/ack", x -> safely(x, this::acknowledge));
        server.createContext("/v1/agents", x -> safely(x, this::agents));
        server.createContext("/v1/tasks", x -> safely(x, this::tasks));
        server.createContext("/v1/graph/nodes", x -> safely(x, this::nodes));
        server.createContext("/v1/graph/edges", x -> safely(x, this::edges));
        server.createContext("/v1/messages", x -> safely(x, this::messages));
        server.createContext("/v1/graph/batch", x -> safely(x, this::graphBatch));
        server.createContext("/v1/commands", x -> safely(x, this::commands));
        server.createContext("/v1/commands/claim", x -> safely(x, this::claimCommand));
        server.createContext("/v1/commands/result", x -> safely(x, this::commandResult));
        server.createContext("/v1/requests", x -> safely(x, this::requests));
        server.createContext("/v1/runs", x -> safely(x, this::runs));
        server.createContext("/v1/runner", x -> safely(x, this::runner));
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
    }
    public void stop() { if (server != null) { server.stop(0); server = null; } }
    public boolean isRunning() { return server != null; }
    public int port() { return server == null ? requestedPort : server.getAddress().getPort(); }
    public String mutationMode() { return access.modeLabel(); }

    private void health(HttpExchange x) throws IOException {
        requireMethod(x, "GET");
        respond(x, 200, "{\"status\":\"ok\",\"bridge\":\"block-agent-spaces\",\"mutationMode\":" + Json.quote(access.modeLabel()) + ",\"protocol\":2}");
    }
    private void events(HttpExchange x) throws IOException {
        requireMethod(x, "GET");
        long after = queryLong(x.getRequestURI(), "after", 0);
        if (after < 0) throw new IllegalArgumentException("after must not be negative");
        var events = state.eventsAfter(after);
        long next = events.isEmpty() ? after : events.getLast().sequence();
        String payload = events.stream().map(e -> "{\"id\":" + e.sequence() + ",\"type\":" + Json.quote(e.type()) + ",\"subjectId\":" + Json.quote(e.subjectId()) + ",\"createdAt\":" + Json.quote(e.createdAt().toString()) + "}").reduce((a,b) -> a + "," + b).orElse("");
        respond(x, 200, "{\"events\":[" + payload + "],\"nextCursor\":" + next + "}");
    }
    private void acknowledge(HttpExchange x) throws IOException {
        Map<String, Object> b = mutationBody(x);
        state.acknowledge(Json.requiredString(b, "consumer", 64), Json.requiredLong(b, "cursor"));
        accepted(x);
    }
    private void snapshot(HttpExchange x) throws IOException { requireMethod(x, "GET"); respond(x, 200, "{\"agents\":" + agentsJson() + ",\"tasks\":" + tasksJson() + ",\"nodes\":" + nodesJson() + ",\"edges\":" + edgesJson()
        + ",\"commands\":" + commandsJson(state.commands()) + ",\"requests\":" + requestsJson() + ",\"runs\":" + runsJson() + ",\"runner\":" + runnerJson() + "}"); }
    private void agents(HttpExchange x) throws IOException {
        if (get(x, agentsJson()) || delete(x, state::removeAgent)) return;
        Map<String, Object> b = mutationBody(x);
        state.putAgent(new Agent(id(b, "id"), Json.optionalString(b, "displayName", MAX_LABEL_LENGTH), state(b), Json.optionalString(b, "taskId", MAX_ID_LENGTH), Json.optionalString(b, "ticketId", MAX_ID_LENGTH), Json.optionalString(b, "workspace", MAX_LABEL_LENGTH), Json.optionalString(b, "branch", MAX_LABEL_LENGTH), Json.optionalString(b, "reviewStatus", 64), Json.optionalString(b, "acceptanceStatus", 64), Json.optionalString(b, "detail", MAX_DETAIL_LENGTH), Json.optionalStrings(b, "graphFocus", 32, MAX_ID_LENGTH), Instant.now(), Json.optionalString(b, "provider", 64), Json.optionalString(b, "role", 64)));
        notifyExternalUpdate();
        accepted(x);
    }
    private void tasks(HttpExchange x) throws IOException {
        if (get(x, tasksJson()) || delete(x, state::removeTask)) return;
        Map<String, Object> b = mutationBody(x);
        state.putTask(new Task(id(b, "id"), Json.requiredString(b, "title", MAX_LABEL_LENGTH), Json.optionalString(b, "description", MAX_DETAIL_LENGTH), Json.requiredString(b, "status", 64), Instant.now()));
        notifyExternalUpdate();
        accepted(x);
    }
    private void nodes(HttpExchange x) throws IOException {
        if (getPage(x, state.nodes().stream().sorted(Comparator.comparing(GraphNode::id)).map(LocalBridge::nodeJson).toList()) || delete(x, state::removeNode)) return;
        Map<String, Object> b = mutationBody(x);
        state.putNode(node(b));
        notifyExternalUpdate();
        accepted(x);
    }
    private void edges(HttpExchange x) throws IOException {
        if (getPage(x, state.edges().stream().sorted(Comparator.comparing(GraphEdge::id)).map(LocalBridge::edgeJson).toList()) || delete(x, state::removeEdge)) return;
        Map<String, Object> b = mutationBody(x);
        state.putEdge(edge(b));
        notifyExternalUpdate();
        accepted(x);
    }
    private void messages(HttpExchange x) throws IOException {
        if (get(x, messagesJson())) return;
        Map<String, Object> b = mutationBody(x);
        state.addMessage(new AgentMessage(id(b, "id"), id(b, "from"), id(b, "to"), Json.requiredString(b, "body", MAX_DETAIL_LENGTH), Instant.now()));
        notifyExternalUpdate();
        accepted(x);
    }
    private static GraphNode node(Map<String, Object> b) {
        return new GraphNode(id(b, "id"), Json.requiredString(b, "label", MAX_LABEL_LENGTH), Json.requiredString(b, "type", 64), Json.optionalStringMap(b, "attributes", 16, MAX_LABEL_LENGTH));
    }
    private static GraphEdge edge(Map<String, Object> b) {
        return new GraphEdge(id(b, "id"), id(b, "sourceId"), id(b, "targetId"), Json.requiredString(b, "relationship", 64));
    }
    /** Imports up to a whole project map at once. Either every item is valid or nothing is stored. */
    private void graphBatch(HttpExchange x) throws IOException {
        Map<String, Object> b = mutationBody(x, MAX_BATCH_BYTES);
        List<GraphNode> nodes = Json.optionalObjects(b, "nodes", WorldState.MAX_NODES).stream().map(LocalBridge::node).toList();
        List<GraphEdge> edges = Json.optionalObjects(b, "edges", WorldState.MAX_EDGES).stream().map(LocalBridge::edge).toList();
        state.putGraph(nodes, edges);
        notifyExternalUpdate();
        accepted(x);
    }
    /** What the player asked for in the game. A runner reads the queue, claims a command, then reports how it went. */
    private void commands(HttpExchange x) throws IOException {
        requireMethod(x, "GET");
        String status = query(x.getRequestURI(), "status");
        respond(x, 200, commandsJson(state.commands().stream().filter(command -> status == null || command.status().name().equalsIgnoreCase(status)).toList()));
    }
    private void claimCommand(HttpExchange x) throws IOException {
        Map<String, Object> b = mutationBody(x);
        state.claimCommand(id(b, "id"));
        notifyExternalUpdate();
        accepted(x);
    }
    private void commandResult(HttpExchange x) throws IOException {
        Map<String, Object> b = mutationBody(x);
        state.finishCommand(id(b, "id"), Json.optionalBoolean(b, "ok"), Json.optionalString(b, "detail", MAX_DETAIL_LENGTH));
        notifyExternalUpdate();
        accepted(x);
    }
    /** A question or a permission an agent is waiting on. The answer is given in the game and read back here. */
    private void requests(HttpExchange x) throws IOException {
        if (get(x, requestsJson())) return;
        Map<String, Object> b = mutationBody(x);
        state.putRequest(new HumanRequest(id(b, "id"), id(b, "agentId"), Json.optionalString(b, "kind", 32), Json.requiredString(b, "prompt", MAX_DETAIL_LENGTH),
            Json.optionalStrings(b, "options", 6, 80), false, "", Instant.now(), null));
        notifyExternalUpdate();
        accepted(x);
    }
    /** What a run changed and whether its tests passed, in the runner's words. */
    private void runs(HttpExchange x) throws IOException {
        if (get(x, runsJson())) return;
        Map<String, Object> b = mutationBody(x, MAX_REQUEST_BYTES * 4);
        Instant now = Instant.now();
        Instant started = state.run(id(b, "id")).map(Run::startedAt).orElse(now);
        state.putRun(new Run(id(b, "id"), id(b, "agentId"), Json.optionalString(b, "taskId", MAX_ID_LENGTH), Run.Status.fromWire(Json.requiredString(b, "status", 32)),
            Json.optionalString(b, "summary", MAX_DETAIL_LENGTH), Json.optionalString(b, "branch", MAX_LABEL_LENGTH), Json.optionalString(b, "commit", 64),
            Json.optionalStrings(b, "changedFiles", 200, 512), Run.Tests.fromWire(Json.optionalString(b, "tests", 32)), Json.optionalString(b, "testSummary", 512),
            Json.optionalString(b, "outputTail", MAX_OUTPUT_LENGTH), Run.Decision.PENDING, started, now));
        notifyExternalUpdate();
        accepted(x);
    }
    /** The runner says hello here every few seconds; silence is how the game knows it has gone. */
    private void runner(HttpExchange x) throws IOException {
        if (get(x, runnerJson())) return;
        Map<String, Object> b = mutationBody(x);
        state.heardFromRunner(new RunnerStatus(Json.optionalString(b, "id", 64), Json.optionalString(b, "repo", MAX_LABEL_LENGTH), Json.optionalStringMap(b, "checks", 16, MAX_LABEL_LENGTH), Instant.now(),
            Json.optionalString(b, "path", 1024), Json.optionalString(b, "worktrees", 1024), Json.optionalString(b, "web", MAX_LABEL_LENGTH)));
        notifyExternalUpdate();
        accepted(x);
    }
    private boolean delete(HttpExchange x, java.util.function.Predicate<String> remover) throws IOException {
        if (!x.getRequestMethod().equals("DELETE")) return false;
        requireAccess(x);
        String id = query(x.getRequestURI(), "id");
        if (id == null || id.isBlank()) throw new IllegalArgumentException("id is required");
        boolean removed = remover.test(java.net.URLDecoder.decode(id, StandardCharsets.UTF_8));
        if (removed) notifyExternalUpdate();
        respond(x, removed ? 202 : 404, removed ? "{\"accepted\":true}" : "{\"error\":\"nothing with that id\"}");
        return true;
    }
    /** Without offset or limit this is the whole list, as before; with them it is one page plus the total. */
    private static boolean getPage(HttpExchange x, List<String> items) throws IOException {
        if (!x.getRequestMethod().equals("GET")) return false;
        long offset = queryLong(x.getRequestURI(), "offset", 0), limit = queryLong(x.getRequestURI(), "limit", Long.MAX_VALUE);
        if (offset < 0 || limit < 0) throw new IllegalArgumentException("offset and limit must not be negative");
        x.getResponseHeaders().set("X-Total-Count", Integer.toString(items.size()));
        respond(x, 200, "[" + items.stream().skip(offset).limit(limit).collect(Collectors.joining(",")) + "]");
        return true;
    }
    private static boolean get(HttpExchange x, String payload) throws IOException { if (x.getRequestMethod().equals("GET")) { respond(x, 200, payload); return true; } return false; }
    private static String id(Map<String, Object> b, String key) { return Json.requiredString(b, key, MAX_ID_LENGTH); }
    private static AgentState state(Map<String, Object> b) {
        String state = Json.requiredString(b, "state", 32).toUpperCase(Locale.ROOT);
        try { return AgentState.valueOf(state); }
        catch (IllegalArgumentException invalid) { throw new IllegalArgumentException("state must be one of: IDLE, WORKING, BLOCKED, REVIEWING, COMPLETE"); }
    }
    private static void accepted(HttpExchange x) throws IOException { respond(x, 202, "{\"accepted\":true}"); }
    private void notifyExternalUpdate() { try { externalStateUpdated.run(); } catch (RuntimeException ignored) { /* A visual refresh must not make a committed bridge update fail. */ } }

    private Map<String, Object> mutationBody(HttpExchange x) throws IOException { return mutationBody(x, MAX_REQUEST_BYTES); }
    private Map<String, Object> mutationBody(HttpExchange x, int maxBytes) throws IOException {
        requireMethod(x, "POST");
        requireAccess(x);
        String type = x.getRequestHeaders().getFirst("Content-Type");
        if (type == null || !type.toLowerCase(Locale.ROOT).startsWith("application/json")) throw new BridgeRequestException(415, "Content-Type must be application/json");
        return Json.object(body(x, maxBytes));
    }
    private void requireAccess(HttpExchange x) {
        if (!access.mutationAllowed(x.getRequestHeaders().getFirst("Authorization"), x.getRequestHeaders().getFirst("X-Block-Agent-Spaces-Token"))) {
            String guidance = access.hasConfiguredToken() ? "a valid pairing token is required" : "configure a pairing token or explicitly enable demo mode";
            throw new BridgeRequestException(403, "Bridge mutation rejected: " + guidance);
        }
    }
    private static String body(HttpExchange x, int MAX_REQUEST_BYTES) throws IOException {
        String length = x.getRequestHeaders().getFirst("Content-Length");
        if (length != null) try { if (Long.parseLong(length) > MAX_REQUEST_BYTES) throw new BridgeRequestException(413, "request body is too large"); }
        catch (NumberFormatException invalid) { throw new BridgeRequestException(400, "invalid Content-Length"); }
        try (InputStream input = x.getRequestBody()) {
            byte[] bytes = input.readNBytes(MAX_REQUEST_BYTES + 1);
            if (bytes.length > MAX_REQUEST_BYTES) throw new BridgeRequestException(413, "request body is too large");
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }
    private String agentsJson() { return list(state.agents().stream().sorted(Comparator.comparing(Agent::id)).map(a -> object("id", a.id(), "displayName", a.displayName(), "state", a.state().name(), "taskId", a.taskId(), "ticketId", a.ticketId(), "workspace", a.workspace(), "branch", a.branch(), "reviewStatus", a.reviewStatus(), "acceptanceStatus", a.acceptanceStatus(), "detail", a.detail(), "provider", a.provider(), "role", a.role(), "graphFocus", a.graphFocus(), "updatedAt", a.updatedAt().toString()))); }
    private String tasksJson() { return list(state.tasks().stream().sorted(Comparator.comparing(Task::id)).map(t -> object("id", t.id(), "title", t.title(), "status", t.status(), "description", t.description(), "updatedAt", t.updatedAt().toString()))); }
    private String nodesJson() { return list(state.nodes().stream().sorted(Comparator.comparing(GraphNode::id)).map(LocalBridge::nodeJson)); }
    private String edgesJson() { return list(state.edges().stream().sorted(Comparator.comparing(GraphEdge::id)).map(LocalBridge::edgeJson)); }
    private static String nodeJson(GraphNode n) { return object("id", n.id(), "label", n.label(), "type", n.type(), "attributes", n.attributes()); }
    private static String edgeJson(GraphEdge e) { return object("id", e.id(), "sourceId", e.sourceId(), "targetId", e.targetId(), "relationship", e.relationship()); }
    private String messagesJson() { return list(state.messages().stream().map(m -> object("id", m.id(), "from", m.from(), "to", m.to(), "body", m.body(), "createdAt", m.createdAt().toString()))); }
    private static String commandsJson(List<Command> commands) { return list(commands.stream().map(c -> object("id", c.id(), "type", c.type(), "agentId", c.agentId(), "args", c.args(), "status", c.status().name(), "detail", c.detail(), "createdAt", c.createdAt().toString()))); }
    private String requestsJson() { return list(state.requests().stream().map(r -> object("id", r.id(), "agentId", r.agentId(), "kind", r.kind(), "prompt", r.prompt(), "options", r.options(), "answered", r.answered(), "answer", r.answer(), "createdAt", r.createdAt().toString()))); }
    private String runsJson() { return list(state.runs().stream().map(r -> object("id", r.id(), "agentId", r.agentId(), "taskId", r.taskId(), "status", r.status().name(), "summary", r.summary(), "branch", r.branch(), "commit", r.commit(), "changedFiles", r.changedFiles(), "tests", r.tests().name(), "testSummary", r.testSummary(), "outputTail", r.outputTail(), "decision", r.decision().name(), "startedAt", r.startedAt().toString(), "updatedAt", r.updatedAt().toString()))); }
    private String runnerJson() { return state.runner().map(r -> object("id", r.id(), "repo", r.repo(), "checks", r.checks(), "lastHeardAt", r.lastHeardAt().toString())).orElse("null"); }
    private static String list(java.util.stream.Stream<String> items) { return "[" + items.collect(Collectors.joining(",")) + "]"; }
    /** Writes alternating keys and values. Text is quoted; lists and maps of text become arrays and objects. */
    private static String object(Object... pairs) {
        StringBuilder out = new StringBuilder("{");
        for (int i = 0; i < pairs.length; i += 2) {
            if (i > 0) out.append(',');
            out.append(Json.quote((String) pairs[i])).append(':');
            Object value = pairs[i + 1];
            if (value instanceof Boolean || value instanceof Number) out.append(value);
            else if (value instanceof List<?> values) out.append(values.stream().map(item -> Json.quote(String.valueOf(item))).collect(Collectors.joining(",", "[", "]")));
            else if (value instanceof Map<?, ?> map) out.append(map.entrySet().stream().map(entry -> Json.quote(String.valueOf(entry.getKey())) + ":" + Json.quote(String.valueOf(entry.getValue()))).collect(Collectors.joining(",", "{", "}")));
            else out.append(Json.quote(String.valueOf(value)));
        }
        return out.append('}').toString();
    }
    private static String query(URI uri, String name) {
        String query = uri.getRawQuery(); if (query == null || query.isBlank()) return null;
        for (String entry : query.split("&")) { String[] pair = entry.split("=", 2); if (pair.length == 2 && pair[0].equals(name)) return pair[1]; }
        return null;
    }
    private static long queryLong(URI uri, String name, long fallback) {
        String query = uri.getRawQuery(); if (query == null || query.isBlank()) return fallback;
        for (String entry : query.split("&")) { String[] pair = entry.split("=", 2); if (pair.length == 2 && pair[0].equals(name)) try { return Long.parseLong(pair[1]); } catch (NumberFormatException invalid) { throw new IllegalArgumentException(name + " must be an integer"); } }
        return fallback;
    }
    private static void requireMethod(HttpExchange x, String method) { if (!x.getRequestMethod().equals(method)) throw new BridgeRequestException(405, "Only " + method + " is supported for this endpoint", method); }
    private static void respond(HttpExchange x, int code, String body) throws IOException { byte[] bytes = body.getBytes(StandardCharsets.UTF_8); x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8"); x.sendResponseHeaders(code, bytes.length); try (OutputStream os=x.getResponseBody()) { os.write(bytes); } }
    private static void safely(HttpExchange exchange, ExchangeHandler handler) throws IOException {
        try { handler.handle(exchange); }
        catch (BridgeRequestException rejected) { if (rejected.allowedMethod != null) exchange.getResponseHeaders().set("Allow", rejected.allowedMethod); respond(exchange, rejected.status, "{\"error\":" + Json.quote(rejected.getMessage()) + "}"); }
        catch (IllegalArgumentException invalid) { respond(exchange, 400, "{\"error\":" + Json.quote(invalid.getMessage()) + "}"); }
        catch (Exception failure) { respond(exchange, 500, "{\"error\":\"bridge request failed\"}"); }
    }
    @FunctionalInterface private interface ExchangeHandler { void handle(HttpExchange exchange) throws Exception; }
    private static final class BridgeRequestException extends IllegalArgumentException { final int status; final String allowedMethod; BridgeRequestException(int status, String message) { this(status, message, null); } BridgeRequestException(int status, String message, String allowedMethod) { super(message); this.status = status; this.allowedMethod = allowedMethod; } }
}
