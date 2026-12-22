package dev.blockagentspaces.service;

import dev.blockagentspaces.model.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Thread-safe source of truth for the bridge and Minecraft presentation layer. */
public final class WorldState {
    public static final int MAX_PERSISTED_MESSAGES = 100;
    public static final int MAX_PERSISTED_EVENTS = 200;
    public static final int MAX_PERSISTED_ACKNOWLEDGEMENTS = 64;
    public static final int MAX_AGENTS = 64;
    public static final int MAX_TASKS = 512;
    public static final int MAX_NODES = 2_000;
    public static final int MAX_EDGES = 4_000;
    public static final int MAX_COMMANDS = 200;
    public static final int MAX_REQUESTS = 100;
    public static final int MAX_RUNS = 200;
    private final Map<String, Agent> agents = new ConcurrentHashMap<>();
    private final Map<String, Task> tasks = new ConcurrentHashMap<>();
    private final Map<String, GraphNode> nodes = new ConcurrentHashMap<>();
    private final Map<String, GraphEdge> edges = new ConcurrentHashMap<>();
    /** Each agent's identity slot (its colour), given once and kept for as long as the agent exists. */
    private final Map<String, Integer> identities = new ConcurrentHashMap<>();
    private final Map<String, Command> commands = new ConcurrentHashMap<>();
    private final Map<String, HumanRequest> requests = new ConcurrentHashMap<>();
    private final Map<String, Run> runs = new ConcurrentHashMap<>();
    private final Set<String> demoAgents = ConcurrentHashMap.newKeySet(), demoTasks = ConcurrentHashMap.newKeySet(),
        demoNodes = ConcurrentHashMap.newKeySet(), demoEdges = ConcurrentHashMap.newKeySet();
    private volatile boolean seeding;
    private volatile RunnerStatus runner;
    private volatile Instant lastHeardAt;
    private final List<AgentMessage> messages = new CopyOnWriteArrayList<>();
    private final List<BridgeEvent> events = new CopyOnWriteArrayList<>();
    private final Map<String, Long> acknowledgements = new ConcurrentHashMap<>();
    private final AtomicLong nextEventSequence = new AtomicLong();
    private final List<Consumer<BridgeEvent>> listeners = new CopyOnWriteArrayList<>();
    private volatile boolean bridgeAvailable;
    private volatile boolean externalUpdates;
    private volatile boolean restoredExternalData;

    public void putAgent(Agent agent) { room(agents, agent.id(), MAX_AGENTS, "agent"); demo(demoAgents, agent.id()); agents.put(agent.id(), agent); identify(agent.id()); event("agent.updated", agent.id()); }
    private synchronized void identify(String id) { identities.keySet().retainAll(agents.keySet()); if (!identities.containsKey(id)) identities.put(id, dev.blockagentspaces.team.Identity.assign(id, identities.values())); }
    /** The agent's identity slot: which of the twelve colours is its own. It does not change with state. */
    public int identity(String id) { Integer slot = identities.get(id); return slot != null ? slot : dev.blockagentspaces.team.Identity.preferred(id); }
    public void putTask(Task task) { room(tasks, task.id(), MAX_TASKS, "task"); demo(demoTasks, task.id()); tasks.put(task.id(), task); event("task.updated", task.id()); }
    public void putNode(GraphNode node) { room(nodes, node.id(), MAX_NODES, "graph node"); demo(demoNodes, node.id()); nodes.put(node.id(), node); event("graph.node.updated", node.id()); }
    public void putEdge(GraphEdge edge) { room(edges, edge.id(), MAX_EDGES, "graph edge"); demo(demoEdges, edge.id()); edges.put(edge.id(), edge); event("graph.edge.updated", edge.id()); }

    /** Adds many graph items with one event, so a big import does not flood listeners. */
    public void putGraph(Collection<GraphNode> newNodes, Collection<GraphEdge> newEdges) {
        for (GraphNode node : newNodes) { room(nodes, node.id(), MAX_NODES, "graph node"); demo(demoNodes, node.id()); nodes.put(node.id(), node); }
        for (GraphEdge edge : newEdges) { room(edges, edge.id(), MAX_EDGES, "graph edge"); demo(demoEdges, edge.id()); edges.put(edge.id(), edge); }
        event("graph.updated", "batch");
    }

    public boolean removeAgent(String id) { boolean removed = agents.remove(id) != null; if (removed) { identities.remove(id); event("agent.removed", id); } return removed; }
    public boolean removeTask(String id) { boolean removed = tasks.remove(id) != null; if (removed) event("task.removed", id); return removed; }
    public boolean removeEdge(String id) { boolean removed = edges.remove(id) != null; if (removed) event("graph.edge.removed", id); return removed; }
    /** A node takes its links with it; a link to nothing would be a lie on the map. */
    public boolean removeNode(String id) {
        if (nodes.remove(id) == null) return false;
        edges.values().removeIf(edge -> edge.sourceId().equals(id) || edge.targetId().equals(id));
        event("graph.node.removed", id);
        return true;
    }

    // --- Work the player asked for, queued for the runner ---

    public Command enqueue(String type, String agentId, Map<String, String> args) {
        Command command = new Command("cmd-" + UUID.randomUUID(), type, agentId, args, Command.Status.QUEUED, "", Instant.now(), null);
        commands.put(command.id(), command);
        prune(commands, MAX_COMMANDS, Comparator.comparing(Command::createdAt), Command::finished, Command::id);
        event("command.queued", command.id());
        return command;
    }
    public List<Command> commands() { return commands.values().stream().sorted(Comparator.comparing(Command::createdAt).thenComparing(Command::id)).toList(); }
    public Optional<Command> command(String id) { return Optional.ofNullable(commands.get(id)); }
    /** Only one runner gets a queued command; a second claim is refused. */
    public synchronized Command claimCommand(String id) {
        Command command = commands.get(id);
        if (command == null) throw new IllegalArgumentException("unknown command");
        if (command.status() != Command.Status.QUEUED) throw new IllegalArgumentException("command was already claimed");
        return updateCommand(command.with(Command.Status.CLAIMED, ""));
    }
    public synchronized Command finishCommand(String id, boolean succeeded, String detail) {
        Command command = commands.get(id);
        if (command == null) throw new IllegalArgumentException("unknown command");
        return updateCommand(command.with(succeeded ? Command.Status.DONE : Command.Status.FAILED, detail));
    }
    private Command updateCommand(Command command) { commands.put(command.id(), command); event("command.updated", command.id()); return command; }

    // --- Questions and permissions agents are waiting on ---

    public void putRequest(HumanRequest request) {
        HumanRequest existing = requests.get(request.id());
        // An answer the player already gave is never replaced by a repeat of the question.
        if (existing != null && existing.answered()) return;
        requests.put(request.id(), request);
        prune(requests, MAX_REQUESTS, Comparator.comparing(HumanRequest::createdAt), HumanRequest::answered, HumanRequest::id);
        event("request.created", request.id());
    }
    public List<HumanRequest> requests() { return requests.values().stream().sorted(Comparator.comparing(HumanRequest::createdAt).thenComparing(HumanRequest::id)).toList(); }
    public List<HumanRequest> openRequests() { return requests().stream().filter(HumanRequest::open).toList(); }
    public synchronized Optional<HumanRequest> answerRequest(String id, String answer) {
        HumanRequest request = requests.get(id);
        if (request == null || request.answered()) return Optional.empty();
        HumanRequest answered = request.answeredWith(answer);
        requests.put(id, answered);
        event("request.answered", id);
        return Optional.of(answered);
    }

    // --- Runs: what an agent did, as reported ---

    public void putRun(Run run) {
        Run existing = runs.get(run.id());
        // The player's decision is ours to keep; a runner re-posting the run does not undo it.
        if (existing != null && existing.decision() != Run.Decision.PENDING && run.decision() == Run.Decision.PENDING && run.finished()) run = run.decided(existing.decision());
        runs.put(run.id(), run);
        prune(runs, MAX_RUNS, Comparator.comparing(Run::startedAt), Run::finished, Run::id);
        event("run.updated", run.id());
    }
    public List<Run> runs() { return runs.values().stream().sorted(Comparator.comparing(Run::startedAt).thenComparing(Run::id)).toList(); }
    public Optional<Run> run(String id) { return Optional.ofNullable(runs.get(id)); }
    public Optional<Run> latestRunFor(String agentId) { return runs().stream().filter(run -> run.agentId().equals(agentId)).reduce((first, second) -> second); }
    public synchronized Optional<Run> decideRun(String id, Run.Decision decision) {
        Run run = runs.get(id);
        if (run == null || !run.finished()) return Optional.empty();
        Run decided = run.decided(decision);
        runs.put(id, decided);
        event("run.updated", id);
        return Optional.of(decided);
    }

    // --- Who we last heard from ---

    public void heardFromRunner(RunnerStatus status) {
        RunnerStatus previous = runner;
        runner = status;
        lastHeardAt = status.lastHeardAt();
        if (previous == null || !previous.checks().equals(status.checks()) || !previous.repo().equals(status.repo())) event("runner.updated", status.id());
    }
    /** Empty until a runner has introduced itself in this session. */
    public Optional<RunnerStatus> runner() { return Optional.ofNullable(runner); }
    /** When something outside the game last told us anything. Empty means nothing has, this session. */
    public Optional<Instant> lastHeardAt() { return Optional.ofNullable(lastHeardAt); }
    public boolean isDemo(Agent agent) { return demoAgents.contains(agent.id()); }
    public boolean showingDemoData() { return !demoAgents.isEmpty() || !demoTasks.isEmpty() || !demoNodes.isEmpty(); }

    private static void room(Map<String, ?> items, String id, int limit, String what) {
        if (items.size() >= limit && !items.containsKey(id)) throw new IllegalArgumentException(what + " limit of " + limit + " reached");
    }
    private void demo(Set<String> ids, String id) { if (seeding) ids.add(id); else ids.remove(id); }
    private static <T> void prune(Map<String, T> items, int limit, Comparator<T> oldestFirst, java.util.function.Predicate<T> removable, java.util.function.Function<T, String> id) {
        if (items.size() <= limit) return;
        items.values().stream().filter(removable).sorted(oldestFirst).limit(items.size() - limit).map(id).toList().forEach(items::remove);
    }
    /** Example data must never sit beside real data looking equally real. */
    private void clearDemoData() {
        if (!showingDemoData() && demoEdges.isEmpty()) return;
        demoAgents.forEach(agents::remove); demoAgents.forEach(identities::remove); demoTasks.forEach(tasks::remove); demoNodes.forEach(nodes::remove); demoEdges.forEach(edges::remove);
        edges.values().removeIf(edge -> !nodes.containsKey(edge.sourceId()) || !nodes.containsKey(edge.targetId()));
        demoAgents.clear(); demoTasks.clear(); demoNodes.clear(); demoEdges.clear();
        event("presentation.updated", "demo-cleared");
    }
    public synchronized void addMessage(AgentMessage message) {
        for (AgentMessage existing : messages) {
            if (!existing.id().equals(message.id())) continue;
            if (existing.from().equals(message.from()) && existing.to().equals(message.to())
                && existing.body().equals(message.body())) return;
            throw new IllegalArgumentException("message id is already used for different content");
        }
        messages.add(message);
        if (messages.size() > MAX_PERSISTED_MESSAGES) messages.remove(0);
        event("message.created", message.id());
    }

    public Collection<Agent> agents() { return List.copyOf(agents.values()); }
    public Collection<Task> tasks() { return List.copyOf(tasks.values()); }
    public Collection<GraphNode> nodes() { return List.copyOf(nodes.values()); }
    public Collection<GraphEdge> edges() { return List.copyOf(edges.values()); }
    public List<AgentMessage> messages() { return List.copyOf(messages); }
    public List<BridgeEvent> eventsAfter(long cursor) { return events.stream().filter(event -> event.sequence() > cursor).toList(); }
    public long latestEventSequence() { return nextEventSequence.get(); }
    public void acknowledge(String consumer, long cursor) {
        if (consumer == null || consumer.isBlank() || consumer.length() > 64) throw new IllegalArgumentException("consumer is required and must be at most 64 characters");
        if (cursor < 0 || cursor > latestEventSequence()) throw new IllegalArgumentException("cursor is outside the available event range");
        acknowledgements.merge(consumer.trim(), cursor, Math::max);
    }
    public long acknowledgementFor(String consumer) { return acknowledgements.getOrDefault(consumer, 0L); }
    public void addListener(Consumer<BridgeEvent> listener) { listeners.add(Objects.requireNonNull(listener)); }
    public boolean hasExternalUpdates() { return externalUpdates; }
    public boolean hasRestoredExternalData() { return restoredExternalData; }
    public boolean bridgeAvailable() { return bridgeAvailable; }
    public String presentationStatus() {
        if (externalUpdates) return "LIVE LOCAL UPDATES";
        if (restoredExternalData) return "RESTORED LOCAL DATA";
        return bridgeAvailable ? "DEMO DATA • BRIDGE READY" : "DEMO DATA • BRIDGE OFFLINE";
    }
    public void setBridgeAvailable(boolean available) {
        if (bridgeAvailable == available) return;
        bridgeAvailable = available;
        event("presentation.updated", "bridge");
    }
    public void markExternalUpdate() {
        lastHeardAt = Instant.now();
        clearDemoData();
        if (externalUpdates) return;
        externalUpdates = true;
        restoredExternalData = false;
        event("presentation.updated", "local-bridge");
    }

    /** A bounded, immutable copy for world persistence. It contains only the presentation domain. */
    public PersistenceSnapshot snapshotForPersistence() {
        return new PersistenceSnapshot(
            agents.values().stream().sorted(Comparator.comparing(Agent::id)).toList(),
            tasks.values().stream().sorted(Comparator.comparing(Task::id)).toList(),
            nodes.values().stream().sorted(Comparator.comparing(GraphNode::id)).toList(),
            edges.values().stream().sorted(Comparator.comparing(GraphEdge::id)).toList(),
            tail(messages, MAX_PERSISTED_MESSAGES),
            tail(events, MAX_PERSISTED_EVENTS),
            acknowledgements.entrySet().stream().sorted(Map.Entry.comparingByKey()).limit(MAX_PERSISTED_ACKNOWLEDGEMENTS).collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new)),
            nextEventSequence.get(),
            externalUpdates || restoredExternalData,
            new TreeMap<>(identities), commands(), requests(), runs()
        );
    }

    /** Restores a previously sanitized snapshot before the bridge is opened. */
    public boolean restore(PersistenceSnapshot snapshot) {
        agents.clear(); tasks.clear(); nodes.clear(); edges.clear(); messages.clear(); events.clear(); acknowledgements.clear();
        commands.clear(); requests.clear(); runs.clear(); runner = null; lastHeardAt = null;
        demoAgents.clear(); demoTasks.clear(); demoNodes.clear(); demoEdges.clear();
        identities.clear();
        snapshot.agents().forEach(agent -> agents.put(agent.id(), agent));
        // Saved colours first, so nobody changes; anyone without one is then given a free one.
        snapshot.identities().forEach((id, slot) -> { if (agents.containsKey(id)) identities.put(id, Math.floorMod(slot, dev.blockagentspaces.team.Identity.COLOURS.length)); });
        snapshot.agents().forEach(agent -> identify(agent.id()));
        // What was asked, what agents are waiting to hear and what they finished outlive a restart,
        // so an answer still reaches a runner that kept going and finished work can still be reviewed.
        snapshot.commands().stream().limit(MAX_COMMANDS).forEach(command -> commands.put(command.id(), command));
        snapshot.requests().stream().limit(MAX_REQUESTS).forEach(request -> requests.put(request.id(), request));
        snapshot.runs().stream().limit(MAX_RUNS).forEach(run -> runs.put(run.id(), run));
        snapshot.tasks().forEach(task -> tasks.put(task.id(), task));
        snapshot.nodes().forEach(node -> nodes.put(node.id(), node));
        snapshot.edges().forEach(edge -> edges.put(edge.id(), edge));
        messages.addAll(tail(snapshot.messages(), MAX_PERSISTED_MESSAGES));
        events.addAll(tail(snapshot.events(), MAX_PERSISTED_EVENTS));
        snapshot.acknowledgements().entrySet().stream().limit(MAX_PERSISTED_ACKNOWLEDGEMENTS).forEach(entry -> acknowledgements.put(entry.getKey(), entry.getValue()));
        long greatestEvent = events.stream().mapToLong(BridgeEvent::sequence).max().orElse(0);
        nextEventSequence.set(Math.max(snapshot.nextEventSequence(), greatestEvent));
        bridgeAvailable = false;
        externalUpdates = false;
        restoredExternalData = snapshot.hadExternalData();
        boolean restored = !snapshot.isEmpty();
        if (restored) event("presentation.restored", "runtime-state");
        return restored;
    }

    public synchronized void seedExample() {
        seeding = true;
        try {
        putTask(new Task("ticket-101", "Scaffold Fabric mod", "Create the first runnable mod", "in_progress", Instant.now()));
        putTask(new Task("ticket-102", "Review scaffold", "Review and decide whether to accept the proposed change", "in_review", Instant.now()));
        putNode(new GraphNode("project", "Block Agent Spaces", "project", Map.of()));
        putNode(new GraphNode("canonical-history", "Canonical history", "history", Map.of()));
        putNode(new GraphNode("fabric", "Fabric mod", "file", Map.of()));
        putNode(new GraphNode("ticket-101", "Ticket 101: Scaffold", "ticket", Map.of()));
        putNode(new GraphNode("workspace-builder", "Builder workspace", "workspace", Map.of()));
        putNode(new GraphNode("review-ticket-101", "Goat review", "review", Map.of()));
        putEdge(new GraphEdge("project-uses-fabric", "project", "fabric", "uses"));
        putEdge(new GraphEdge("ticket-workspace", "ticket-101", "workspace-builder", "assigned_workspace"));
        putEdge(new GraphEdge("ticket-review", "ticket-101", "review-ticket-101", "reviewed_by"));
        putEdge(new GraphEdge("review-history", "review-ticket-101", "canonical-history", "accepted_into"));
        putAgent(new Agent("goat", "Goat", AgentState.REVIEWING, "ticket-102", "ticket-102", "control-room", "main", "reviewing", "pending",
                "Triaging tickets, reviewing changes, and accepting work into canonical history", List.of("ticket-101", "review-ticket-101", "canonical-history"), Instant.now()));
        putAgent(new Agent("builder", "Builder", AgentState.WORKING, "ticket-101", "ticket-101", "workspace-builder", "ticket-101/scaffold", "changes_requested", "pending",
                "Scaffolding the Fabric mod in an isolated ticket workspace", List.of("project", "fabric", "ticket-101", "workspace-builder"), Instant.now()));
        putAgent(new Agent("reviewer", "Reviewer", AgentState.REVIEWING, "ticket-101", "ticket-101", "workspace-reviewer", "ticket-101/review", "reviewing", "pending",
                "Checking the proposed change before Goat accepts it", List.of("ticket-101", "review-ticket-101"), Instant.now()));
        } finally { seeding = false; }
    }

    private void event(String type, String id) {
        BridgeEvent event = new BridgeEvent(nextEventSequence.incrementAndGet(), type, id, Instant.now());
        events.add(event);
        if (events.size() > MAX_PERSISTED_EVENTS) events.remove(0);
        for (Consumer<BridgeEvent> listener : listeners) {
            try { listener.accept(event); }
            catch (RuntimeException ignored) { }
        }
    }

    private static <T> List<T> tail(List<T> values, int limit) {
        return List.copyOf(values.subList(Math.max(0, values.size() - limit), values.size()));
    }

    public record PersistenceSnapshot(List<Agent> agents, List<Task> tasks, List<GraphNode> nodes, List<GraphEdge> edges,
                                      List<AgentMessage> messages, List<BridgeEvent> events, Map<String, Long> acknowledgements,
                                      long nextEventSequence, boolean hadExternalData, Map<String, Integer> identities,
                                      List<Command> commands, List<HumanRequest> requests, List<Run> runs) {
        public PersistenceSnapshot(List<Agent> agents, List<Task> tasks, List<GraphNode> nodes, List<GraphEdge> edges, List<AgentMessage> messages,
                                   List<BridgeEvent> events, Map<String, Long> acknowledgements, long nextEventSequence, boolean hadExternalData) {
            this(agents, tasks, nodes, edges, messages, events, acknowledgements, nextEventSequence, hadExternalData, Map.of(), List.of(), List.of(), List.of());
        }
        public PersistenceSnapshot {
            identities = Map.copyOf(identities); commands = List.copyOf(commands); requests = List.copyOf(requests); runs = List.copyOf(runs);
            agents = List.copyOf(agents); tasks = List.copyOf(tasks); nodes = List.copyOf(nodes); edges = List.copyOf(edges);
            messages = List.copyOf(messages); events = List.copyOf(events); acknowledgements = Map.copyOf(acknowledgements);
        }
        public boolean isEmpty() {
            return agents.isEmpty() && tasks.isEmpty() && nodes.isEmpty() && edges.isEmpty() && messages.isEmpty() && !hadExternalData
                && commands.isEmpty() && requests.isEmpty() && runs.isEmpty();
        }
    }
}
