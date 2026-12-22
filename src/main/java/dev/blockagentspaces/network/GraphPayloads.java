package dev.blockagentspaces.network;

import dev.blockagentspaces.BlockAgentSpacesMod;
import dev.blockagentspaces.graph.GraphAtlas;
import dev.blockagentspaces.service.WorldState;
import dev.blockagentspaces.team.TeamView;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * The knowledge graph on the wire. The whole graph is sent when the screen opens and again only
 * when it has changed; who is working where is small and is sent every time the screen asks.
 */
public final class GraphPayloads {
    private GraphPayloads() { }

    private static void writeAtlas(RegistryFriendlyByteBuf buf, GraphAtlas.Atlas atlas) {
        buf.writeVarInt(atlas.nodes().size());
        for (GraphAtlas.Node node : atlas.nodes()) { buf.writeUtf(node.id(), GraphAtlas.MAX_ID); buf.writeUtf(node.label(), GraphAtlas.MAX_LABEL); buf.writeUtf(node.type(), GraphAtlas.MAX_TYPE); }
        buf.writeVarInt(atlas.edges().size());
        for (GraphAtlas.Edge edge : atlas.edges()) { buf.writeVarInt(edge.source()); buf.writeVarInt(edge.target()); buf.writeUtf(edge.relationship(), GraphAtlas.MAX_TYPE); }
        buf.writeVarInt(atlas.totalNodes());
        buf.writeVarInt(atlas.totalEdges());
        buf.writeLong(atlas.signature());
    }

    private static GraphAtlas.Atlas readAtlas(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > WorldState.MAX_NODES) throw new IllegalArgumentException("invalid graph node count");
        List<GraphAtlas.Node> nodes = new ArrayList<>(count);
        for (int i = 0; i < count; i++) nodes.add(new GraphAtlas.Node(buf.readUtf(GraphAtlas.MAX_ID), buf.readUtf(GraphAtlas.MAX_LABEL), buf.readUtf(GraphAtlas.MAX_TYPE)));
        count = buf.readVarInt();
        if (count < 0 || count > WorldState.MAX_EDGES) throw new IllegalArgumentException("invalid graph edge count");
        List<GraphAtlas.Edge> edges = new ArrayList<>(count);
        for (int i = 0; i < count; i++) edges.add(new GraphAtlas.Edge(buf.readVarInt(), buf.readVarInt(), buf.readUtf(GraphAtlas.MAX_TYPE)));
        return new GraphAtlas.Atlas(List.copyOf(nodes), List.copyOf(edges), buf.readVarInt(), buf.readVarInt(), buf.readLong());
    }

    private static void writeWorkers(RegistryFriendlyByteBuf buf, List<GraphAtlas.Worker> workers) {
        buf.writeVarInt(workers.size());
        for (GraphAtlas.Worker worker : workers) {
            buf.writeUtf(worker.id(), GraphAtlas.MAX_ID); buf.writeUtf(worker.name(), 64); buf.writeUtf(worker.state(), 32); buf.writeUtf(worker.known(), 32); buf.writeUtf(worker.taskId(), GraphAtlas.MAX_ID);
            buf.writeVarInt(worker.focus().size());
            for (String id : worker.focus()) buf.writeUtf(id, GraphAtlas.MAX_ID);
        }
    }

    private static List<GraphAtlas.Worker> readWorkers(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > WorldState.MAX_AGENTS) throw new IllegalArgumentException("invalid agent count");
        List<GraphAtlas.Worker> workers = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String id = buf.readUtf(GraphAtlas.MAX_ID), name = buf.readUtf(64), state = buf.readUtf(32), known = buf.readUtf(32), task = buf.readUtf(GraphAtlas.MAX_ID);
            int focusCount = buf.readVarInt();
            if (focusCount < 0 || focusCount > GraphAtlas.MAX_FOCUS) throw new IllegalArgumentException("invalid focus count");
            List<String> focus = new ArrayList<>(focusCount);
            for (int j = 0; j < focusCount; j++) focus.add(buf.readUtf(GraphAtlas.MAX_ID));
            workers.add(new GraphAtlas.Worker(id, name, state, known, task, List.copyOf(focus)));
        }
        return List.copyOf(workers);
    }

    /** Opens the graph screen, focused on {@code selected} when it names a node. */
    public record Open(GraphAtlas.Atlas atlas, List<GraphAtlas.Worker> workers, String selected, String status) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(Identifier.fromNamespaceAndPath(BlockAgentSpacesMod.MOD_ID, "open_graph"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = StreamCodec.of((buf, p) -> {
            writeAtlas(buf, p.atlas); writeWorkers(buf, p.workers); buf.writeUtf(p.selected, GraphAtlas.MAX_ID); buf.writeUtf(p.status, 128);
        }, buf -> new Open(readAtlas(buf), readWorkers(buf), buf.readUtf(GraphAtlas.MAX_ID), buf.readUtf(128)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

        public static Open from(WorldState state, String selected) {
            Instant now = Instant.now();
            String chosen = selected == null || selected.length() > GraphAtlas.MAX_ID ? "" : selected;
            return new Open(GraphAtlas.of(state), GraphAtlas.workers(state, now), chosen, statusLine(state, now));
        }
    }

    /** Sent while the screen is open. The graph itself is included only when it has changed. */
    public record Update(boolean graphChanged, GraphAtlas.Atlas atlas, List<GraphAtlas.Worker> workers, String status) implements CustomPacketPayload {
        public static final Type<Update> TYPE = new Type<>(Identifier.fromNamespaceAndPath(BlockAgentSpacesMod.MOD_ID, "update_graph"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Update> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeBoolean(p.graphChanged);
            if (p.graphChanged) writeAtlas(buf, p.atlas);
            writeWorkers(buf, p.workers); buf.writeUtf(p.status, 128);
        }, buf -> {
            boolean changed = buf.readBoolean();
            return new Update(changed, changed ? readAtlas(buf) : GraphAtlas.Atlas.EMPTY, readWorkers(buf), buf.readUtf(128));
        });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

        public static Update from(WorldState state, long seenSignature) {
            Instant now = Instant.now();
            GraphAtlas.Atlas atlas = GraphAtlas.of(state);
            boolean changed = atlas.signature() != seenSignature;
            return new Update(changed, changed ? atlas : GraphAtlas.Atlas.EMPTY, GraphAtlas.workers(state, now), statusLine(state, now));
        }
    }

    private static String statusLine(WorldState state, Instant now) {
        String line = TeamView.of(state, now).source().line();
        return line.length() <= 128 ? line : line.substring(0, 128);
    }

    public record Request(String selected) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(Identifier.fromNamespaceAndPath(BlockAgentSpacesMod.MOD_ID, "request_graph"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of((buf, p) -> buf.writeUtf(p.selected, 128), buf -> new Request(buf.readUtf(128)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    /** Asks for what is new, naming the graph the screen already has. */
    public record Refresh(long signature) implements CustomPacketPayload {
        public static final Type<Refresh> TYPE = new Type<>(Identifier.fromNamespaceAndPath(BlockAgentSpacesMod.MOD_ID, "refresh_graph"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Refresh> CODEC = StreamCodec.of((buf, p) -> buf.writeLong(p.signature), buf -> new Refresh(buf.readLong()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record OpenAgent(String agentId) implements CustomPacketPayload {
        public static final Type<OpenAgent> TYPE = new Type<>(Identifier.fromNamespaceAndPath(BlockAgentSpacesMod.MOD_ID, "graph_open_agent"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenAgent> CODEC = StreamCodec.of((buf, p) -> buf.writeUtf(p.agentId, 128), buf -> new OpenAgent(buf.readUtf(128)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
