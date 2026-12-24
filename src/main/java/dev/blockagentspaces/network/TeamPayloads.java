package dev.blockagentspaces.network;

import dev.blockagentspaces.BlockAgentSpacesMod;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** What the client needs to show the team, and what the player can ask for from the game. */
public final class TeamPayloads {
    private TeamPayloads() { }
    public static final int MAX_MEMBERS = 64, MAX_NOTICES = 8, MAX_CHECKS = 16, MAX_OPTIONS = 6, MAX_FILES = 200;

    public record Member(String id, String name, String state, String known, int ageSeconds, String taskId, String taskTitle,
                         String need, String needText, String needId, List<String> options, String provider, String role,
                         String detail, int figure, int cloak) {
        public boolean needsYou() { return !need.equals("NONE"); }
        public boolean live() { return known.equals("LIVE"); }
    }

    /** Something that happened to work the player asked for: still queued, done, or failed and why. */
    public record Notice(String id, String kind, String text) { }

    /** A named setup check from the runner, such as git or Claude: "ok: ...", "warn: ..." or "missing: ...". */
    public record Check(String name, String result) { }

    /** One line of the setup list: mark is DONE, TODO, PROBLEM or WAS. */
    public record Step(String mark, String title, String help, String copy) { }

    /** Asks the client to show the setup screen: sent when the player starts or tries to use agents before setup is done. */
    public record OpenSetup() implements CustomPacketPayload {
        public static final Type<OpenSetup> TYPE = new Type<>(id("open_setup"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenSetup> CODEC = StreamCodec.of((buf, p) -> { }, buf -> new OpenSetup());
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Status(String sourceKind, String sourceLine, List<Member> members, List<Notice> notices,
                         boolean runnerSeen, String repo, List<Check> checks, String bridgeMode, int bridgePort,
                         String repoPath, String worktrees, String repoWeb, String readiness, String runnerPath, List<Step> steps) implements CustomPacketPayload {
        /** True once agents can be worked with; see SetupGuide.Readiness. */
        public boolean ready() { return readiness.equals("READY") || readiness.equals("PRACTICE"); }
        public static final Type<Status> TYPE = new Type<>(id("team_status"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Status> CODEC = StreamCodec.of((buf, p) -> {
            put(buf, p.sourceKind, 32); put(buf, p.sourceLine, 128);
            buf.writeVarInt(Math.min(MAX_MEMBERS, p.members.size()));
            for (Member m : p.members.subList(0, Math.min(MAX_MEMBERS, p.members.size()))) {
                put(buf, m.id, 128); put(buf, m.name, 64); put(buf, m.state, 32); put(buf, m.known, 32); buf.writeVarInt(Math.max(0, m.ageSeconds));
                put(buf, m.taskId, 128); put(buf, m.taskTitle, 128); put(buf, m.need, 32); put(buf, m.needText, 600); put(buf, m.needId, 128);
                putList(buf, m.options, MAX_OPTIONS, 80);
                put(buf, m.provider, 64); put(buf, m.role, 64); put(buf, m.detail, 256); buf.writeVarInt(m.figure); buf.writeInt(m.cloak);
            }
            buf.writeVarInt(Math.min(MAX_NOTICES, p.notices.size()));
            for (Notice n : p.notices.subList(0, Math.min(MAX_NOTICES, p.notices.size()))) { put(buf, n.id, 128); put(buf, n.kind, 32); put(buf, n.text, 256); }
            buf.writeBoolean(p.runnerSeen); put(buf, p.repo, 128);
            buf.writeVarInt(Math.min(MAX_CHECKS, p.checks.size()));
            for (Check c : p.checks.subList(0, Math.min(MAX_CHECKS, p.checks.size()))) { put(buf, c.name, 64); put(buf, c.result, 256); }
            put(buf, p.bridgeMode, 32); buf.writeVarInt(p.bridgePort);
            put(buf, p.repoPath, 1024); put(buf, p.worktrees, 1024); put(buf, p.repoWeb, 256);
            put(buf, p.readiness, 32); put(buf, p.runnerPath, 1024);
            buf.writeVarInt(Math.min(MAX_CHECKS, p.steps.size()));
            for (Step s : p.steps.subList(0, Math.min(MAX_CHECKS, p.steps.size()))) { put(buf, s.mark, 16); put(buf, s.title, 256); put(buf, s.help, 1200); put(buf, s.copy, 1200); }
        }, buf -> {
            String kind = buf.readUtf(32), line = buf.readUtf(128);
            int count = bounded(buf.readVarInt(), MAX_MEMBERS);
            List<Member> members = new ArrayList<>(count);
            for (int i = 0; i < count; i++) members.add(new Member(buf.readUtf(128), buf.readUtf(64), buf.readUtf(32), buf.readUtf(32), buf.readVarInt(),
                buf.readUtf(128), buf.readUtf(128), buf.readUtf(32), buf.readUtf(600), buf.readUtf(128), getList(buf, MAX_OPTIONS, 80),
                buf.readUtf(64), buf.readUtf(64), buf.readUtf(256), buf.readVarInt(), buf.readInt()));
            count = bounded(buf.readVarInt(), MAX_NOTICES);
            List<Notice> notices = new ArrayList<>(count);
            for (int i = 0; i < count; i++) notices.add(new Notice(buf.readUtf(128), buf.readUtf(32), buf.readUtf(256)));
            boolean runnerSeen = buf.readBoolean(); String repo = buf.readUtf(128);
            count = bounded(buf.readVarInt(), MAX_CHECKS);
            List<Check> checks = new ArrayList<>(count);
            for (int i = 0; i < count; i++) checks.add(new Check(buf.readUtf(64), buf.readUtf(256)));
            String mode = buf.readUtf(32); int port = buf.readVarInt();
            String repoPath = buf.readUtf(1024), worktrees = buf.readUtf(1024), repoWeb = buf.readUtf(256), readiness = buf.readUtf(32), runnerPath = buf.readUtf(1024);
            count = bounded(buf.readVarInt(), MAX_CHECKS);
            List<Step> steps = new ArrayList<>(count);
            for (int i = 0; i < count; i++) steps.add(new Step(buf.readUtf(16), buf.readUtf(256), buf.readUtf(1200), buf.readUtf(1200)));
            return new Status(kind, line, List.copyOf(members), List.copyOf(notices), runnerSeen, repo, List.copyOf(checks), mode, port, repoPath, worktrees, repoWeb, readiness, runnerPath, List.copyOf(steps));
        });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Give work. An empty agentId means "start a new agent" with the given name and provider. */
    public record GiveWork(String agentId, String newName, String provider, String title) implements CustomPacketPayload {
        public static final Type<GiveWork> TYPE = new Type<>(id("give_work"));
        public static final StreamCodec<RegistryFriendlyByteBuf, GiveWork> CODEC = StreamCodec.of(
            (buf, p) -> { put(buf, p.agentId, 128); put(buf, p.newName, 64); put(buf, p.provider, 64); put(buf, p.title, 400); },
            buf -> new GiveWork(buf.readUtf(128), buf.readUtf(64), buf.readUtf(64), buf.readUtf(400)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Answer(String requestId, String text) implements CustomPacketPayload {
        public static final Type<Answer> TYPE = new Type<>(id("answer_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Answer> CODEC = StreamCodec.of(
            (buf, p) -> { put(buf, p.requestId, 128); put(buf, p.text, 400); }, buf -> new Answer(buf.readUtf(128), buf.readUtf(400)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** decision is "accept", "send_back" or "retry". Accepting marks the run reviewed; nothing is merged or pushed. */
    public record Decide(String runId, String decision, String note) implements CustomPacketPayload {
        public static final Type<Decide> TYPE = new Type<>(id("decide_run"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Decide> CODEC = StreamCodec.of(
            (buf, p) -> { put(buf, p.runId, 128); put(buf, p.decision, 32); put(buf, p.note, 400); },
            buf -> new Decide(buf.readUtf(128), buf.readUtf(32), buf.readUtf(400)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** action is "stop" or "remove". */
    public record AgentAction(String agentId, String action) implements CustomPacketPayload {
        public static final Type<AgentAction> TYPE = new Type<>(id("agent_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, AgentAction> CODEC = StreamCodec.of(
            (buf, p) -> { put(buf, p.agentId, 128); put(buf, p.action, 32); }, buf -> new AgentAction(buf.readUtf(128), buf.readUtf(32)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RunRequest(String agentId) implements CustomPacketPayload {
        public static final Type<RunRequest> TYPE = new Type<>(id("request_run"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RunRequest> CODEC = StreamCodec.of(
            (buf, p) -> put(buf, p.agentId, 128), buf -> new RunRequest(buf.readUtf(128)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** The latest run of one agent, exactly as the runner reported it. found=false means there is none. */
    public record RunDetail(boolean found, String runId, String agentId, String agentName, String taskId, String taskTitle, String status,
                            String summary, String branch, String commit, List<String> files, String tests, String testSummary,
                            String output, String decision, int ageSeconds) implements CustomPacketPayload {
        public static final Type<RunDetail> TYPE = new Type<>(id("run_detail"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RunDetail> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeBoolean(p.found); put(buf, p.runId, 128); put(buf, p.agentId, 128); put(buf, p.agentName, 64); put(buf, p.taskId, 128); put(buf, p.taskTitle, 128);
            put(buf, p.status, 32); put(buf, p.summary, 4000); put(buf, p.branch, 256); put(buf, p.commit, 64);
            putList(buf, p.files, MAX_FILES, 512);
            put(buf, p.tests, 32); put(buf, p.testSummary, 512); put(buf, p.output, 6000); put(buf, p.decision, 32); buf.writeVarInt(Math.max(0, p.ageSeconds));
        }, buf -> new RunDetail(buf.readBoolean(), buf.readUtf(128), buf.readUtf(128), buf.readUtf(64), buf.readUtf(128), buf.readUtf(128), buf.readUtf(32),
            buf.readUtf(4000), buf.readUtf(256), buf.readUtf(64), getList(buf, MAX_FILES, 512), buf.readUtf(32), buf.readUtf(512), buf.readUtf(6000), buf.readUtf(32), buf.readVarInt()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static Identifier id(String path) { return Identifier.fromNamespaceAndPath(BlockAgentSpacesMod.MOD_ID, path); }
    /** Text is cut to its limit rather than refused, so one long value can never drop a whole update. */
    private static void put(RegistryFriendlyByteBuf buf, String value, int max) {
        String text = value == null ? "" : value;
        buf.writeUtf(text.length() <= max ? text : text.substring(0, max), max);
    }
    private static void putList(RegistryFriendlyByteBuf buf, List<String> values, int maxItems, int maxLength) {
        List<String> list = values == null ? List.of() : values;
        buf.writeVarInt(Math.min(maxItems, list.size()));
        for (String value : list.subList(0, Math.min(maxItems, list.size()))) put(buf, value, maxLength);
    }
    private static List<String> getList(RegistryFriendlyByteBuf buf, int maxItems, int maxLength) {
        int count = bounded(buf.readVarInt(), maxItems);
        List<String> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) list.add(buf.readUtf(maxLength));
        return List.copyOf(list);
    }
    private static int bounded(int count, int max) {
        if (count < 0 || count > max) throw new IllegalArgumentException("invalid list size");
        return count;
    }
}
