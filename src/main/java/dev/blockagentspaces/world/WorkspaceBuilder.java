package dev.blockagentspaces.world;

import dev.blockagentspaces.model.Agent;
import dev.blockagentspaces.model.GraphNode;
import dev.blockagentspaces.model.RunnerStatus;
import dev.blockagentspaces.service.WorldState;
import dev.blockagentspaces.team.Identity;
import dev.blockagentspaces.team.Looks;
import dev.blockagentspaces.team.TeamView;
import dev.blockagentspaces.world.ObservatoryEntities.Part;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Puts the observatory in the world and keeps it true to the team's state.
 *
 * <p>The shape comes from {@link ObservatoryPlan}, the words from {@link Wording} and the rules for
 * what may be changed from {@link BlockReconciler}; this class only carries those decisions into
 * the game. It places a block only into empty space or over a block it placed itself, so nothing a
 * player built is ever replaced, and it works only on entities that carry its own tags.</p>
 */
public final class WorkspaceBuilder {
    private static final String OLD_GRAPH_NODE_TAG = "block_agent_spaces:graph_node:", OLD_GRAPH_EDGE_TAG = "block_agent_spaces:graph_edge:";
    private static final int MAX_STAIR = 48;
    private static final float FIGURE_SCALE = 1.9f, LEAD_SCALE = 2.1f;
    private static final int SIGN_BACKGROUND = 0xB0101624, CLEAR = 0;

    private final ObservatoryEntities entities = new ObservatoryEntities();
    /** Which station each agent stands at, per site, so nobody moves when the team changes. */
    private final Map<String, Map<String, Integer>> rosters = new HashMap<>();

    public BuildResult build(ServerPlayer player, WorldState state) {
        ServerLevel level = (ServerLevel) player.level();
        WorkspaceInstallationStore store = WorkspaceInstallationStore.get(level);
        Optional<WorkspaceInstallationStore.Snapshot> saved = store.installationFor(level, player.getUUID());
        int centerX = player.getBlockX(), centerZ = player.getBlockZ();
        boolean replacedOldRoom = false;
        if (saved.isPresent() && saved.get().isOldWorkshop()) {
            takeDownOldWorkshop(level, saved.get());
            store.remove(player.getUUID());
            centerX = saved.get().origin().getX() + ObservatoryPlan.CENTER_X;
            centerZ = saved.get().origin().getZ() + ObservatoryPlan.CENTER_Z;
            saved = Optional.empty();
            replacedOldRoom = true;
        }

        if (saved.isPresent()) {
            BlockPos origin = saved.get().origin();
            if (!loaded(level, origin)) return new BuildResult(false, true, "Your observatory is too far away to refresh. Walk closer, or it will catch up by itself when you arrive.", 0, 0);
            Outcome outcome = render(level, player.getUUID(), origin, saved.get().recorded(), saved.get().focusedAgentId(), state, true);
            return new BuildResult(true, true, "Observatory refreshed." + protectedNote(outcome.playerCells()), outcome.shown(), outcome.playerCells());
        }

        SitePlanner.Result plan = SitePlanner.plan(new MinecraftSurface(level), centerX, centerZ);
        if (!plan.isSuitable()) return new BuildResult(false, false, plan.problem(), 0, 0);
        BlockPos origin = new BlockPos(plan.site().minX(), plan.site().floorY(), plan.site().minZ());
        Map<BlockPos, String> stair = stair(level, origin);
        liftCreaturesOntoDeck(level, origin);
        Outcome outcome = render(level, player.getUUID(), origin, stair, "", state, true);
        BlockPos arrival = at(origin, ObservatoryPlan.ARRIVAL);
        // Yaw 180 looks north, across the deck at the team and the ticket board.
        player.teleportTo(level, arrival.getX() + 0.5, arrival.getY(), arrival.getZ() + 0.5, Set.of(), 180f, 0f, false);
        String where = plan.site().moved() ? " It is " + plan.site().movedWords() + " of where you stood, where the ground is gentler." : "";
        String message = (replacedOldRoom ? "The old workshop was taken down (anything you had changed in it was left) and the observatory built in its place." : "Observatory built.") + where
            + " You are at the entrance, facing your team. Press G to give an agent work.";
        return new BuildResult(true, false, message + protectedNote(outcome.playerCells()), outcome.shown(), outcome.playerCells());
    }

    /** Called from the server tick. Brings every observatory that is loaded up to date; never touches a player's block. */
    public RefreshResult refreshInstalled(ServerLevel level, WorldState state) {
        WorkspaceInstallationStore store = WorkspaceInstallationStore.get(level);
        int refreshed = 0, newlyProtected = 0;
        for (Map.Entry<UUID, WorkspaceInstallationStore.Snapshot> entry : store.installationsFor(level).entrySet()) {
            WorkspaceInstallationStore.Snapshot snapshot = entry.getValue();
            // A room from before the observatory is only replaced when its owner asks, with /blockagents build.
            if (snapshot.isOldWorkshop() || !loaded(level, snapshot.origin())) continue;
            Outcome outcome = render(level, entry.getKey(), snapshot.origin(), snapshot.recorded(), snapshot.focusedAgentId(), state, false);
            refreshed++;
            newlyProtected += outcome.newlyProtected();
        }
        return new RefreshResult(refreshed, newlyProtected);
    }

    /** Moves working and blocked figures between their two frames. */
    public void animate(boolean secondFrame) { entities.animate(secondFrame); }

    private record Outcome(int shown, int playerCells, int newlyProtected) { }

    private Outcome render(ServerLevel level, UUID owner, BlockPos origin, Map<BlockPos, String> recorded, String focusedAgentId, WorldState state, boolean reclaim) {
        TeamView.View view = TeamView.of(state, Instant.now());
        Set<String> leads = new java.util.HashSet<>();
        for (Agent agent : state.agents()) if (agent.isLead()) leads.add(agent.id());
        Optional<TeamView.Member> lead = view.members().stream().filter(member -> leads.contains(member.id())).findFirst();
        List<TeamView.Member> workers = view.members().stream().filter(member -> lead.isEmpty() || !member.id().equals(lead.get().id())).toList();

        String site = ObservatoryEntities.siteKey(origin);
        Map<String, Integer> previous = rosters.containsKey(site) ? rosters.get(site) : entities.stationsOnSite(level, origin);
        Map<String, Integer> roster = StationRoster.assign(previous, workers.stream().map(TeamView.Member::id).toList(), ObservatoryPlan.MAX_STATIONS);
        rosters.put(site, roster);

        Map<Integer, String> lamps = new LinkedHashMap<>();
        for (TeamView.Member member : workers) {
            Integer station = roster.get(member.id());
            if (station != null) lamps.put(station, lamp(member));
        }
        Map<BlockPos, String> target = new HashMap<>();
        ObservatoryPlan.blocks(lamps, lead.map(WorkspaceBuilder::lamp).orElse(null))
            .forEach((cell, name) -> target.put(at(origin, cell), ObservatoryBlockNames.id(name)));

        BlockReconciler.Result<BlockPos> result = BlockReconciler.plan(target, recorded, position -> describe(level.getBlockState(position)),
            position -> !ObservatoryPlan.inEnvelope(position.getX() - origin.getX(), position.getY() - origin.getY(), position.getZ() - origin.getZ()), reclaim);
        for (BlockReconciler.Change<BlockPos> change : result.changes()) {
            BlockState block = change.block().isEmpty() ? Blocks.AIR.defaultBlockState() : ObservatoryBlocks.get(change.block().substring(ObservatoryBlockNames.NAMESPACE.length() + 1)).defaultBlockState();
            level.setBlock(change.cell(), block, 3);
        }
        WorkspaceInstallationStore.get(level).saveInstallation(level, owner, origin, result.recorded(), selectedAgentId(focusedAgentId, state));

        List<Part> parts = new ArrayList<>();
        lead.ifPresent(member -> addAgent(parts, origin, ObservatoryPlan.LEAD, member, true, Identity.colour(state.identity(member.id()))));
        for (TeamView.Member member : workers) {
            Integer station = roster.get(member.id());
            if (station != null) addAgent(parts, origin, ObservatoryPlan.stations().get(station), member, false, Identity.colour(state.identity(member.id())));
        }
        addBoard(parts, origin, state);
        addSigns(parts, origin, view, state, workers.size() - roster.size());
        entities.reconcile(level, origin, parts);

        int playerCells = (int) result.recorded().values().stream().filter(BlockReconciler.PLAYER::equals).count();
        return new Outcome(roster.size() + (lead.isPresent() ? 1 : 0), playerCells, result.newlyProtected());
    }

    private static String lamp(TeamView.Member member) {
        return ObservatoryPlan.lampFor(member.state().name(), member.known() == TeamView.Known.LIVE);
    }

    /** {@code identity} is the agent's own colour: on its cloak and beside its name, the same as on the strip and every list. */
    private static void addAgent(List<Part> parts, BlockPos origin, ObservatoryPlan.Station station, TeamView.Member member, boolean lead, int identity) {
        ObservatoryPlan.Cell stand = station.stand();
        double x = origin.getX() + stand.x() + 0.5, y = origin.getY() + stand.y(), z = origin.getZ() + stand.z() + 0.5;
        boolean live = member.known() == TeamView.Known.LIVE;
        float scale = lead ? LEAD_SCALE : FIGURE_SCALE;
        String kind = Looks.FIGURES[Looks.figure(member.id(), lead)];
        String model = "keeper/" + kind + "_" + Looks.pose(member.state().name(), live, false);
        String second = "keeper/" + kind + "_" + Looks.pose(member.state().name(), live, true);
        parts.add(Part.figure(member.id(), station.index(), x, y, z, station.yawDegrees(), scale, model, second.equals(model) ? "" : second, identity, live));
        // A pennant in the agent's colour stands at its shoulder and keeps that colour even when the figure turns to stone.
        parts.add(Part.prop("pennant:" + member.id(), x, y, z, station.yawDegrees(), scale, "prop/pennant", identity, live));
        parts.add(Part.hit(member.id(), x, y, z, 1.3f, 1.75f * scale));
        // The sign sits above the head and turns to face whoever is looking, so it reads from anywhere on the deck.
        double top = y + 1.75 * scale + 0.25;
        List<Wording.Line> caption = Wording.caption(member);
        if (!caption.isEmpty()) parts.add(Part.text("caption:" + member.id(), x, top, z, 0f, 1.2f, caption, SIGN_BACKGROUND, true));
        parts.add(Part.text("plaque:" + member.id(), x, top + 0.3 * caption.size() + 0.1, z, 0f, 2.4f, Wording.plaque(member, identity), SIGN_BACKGROUND, true));
    }

    private static void addBoard(List<Part> parts, BlockPos origin, WorldState state) {
        TicketBoardPlanner.Board board = TicketBoardPlanner.plan(state.tasks());
        TicketBoardPlanner.Lane[] lanes = board.lanes();
        double width = ObservatoryPlan.BOARD_MAX_X - ObservatoryPlan.BOARD_MIN_X + 1, lane = width / lanes.length;
        // Just in front of the panel's south face. Text at yaw 0 faces south, towards the deck.
        double z = origin.getZ() + ObservatoryPlan.BOARD_Z + 1.03, y = origin.getY() + ObservatoryPlan.BOARD_MIN_Y;
        for (int i = 0; i < lanes.length; i++) {
            double x = origin.getX() + ObservatoryPlan.BOARD_MIN_X + lane * (i + 0.5);
            parts.add(Part.text("lane-label:" + i, x, y + 4.3, z, 0f, 1.7f, Wording.laneLabel(lanes[i]), CLEAR, false));
            parts.add(Part.text("lane-count:" + i, x, y + 3.2, z, 0f, 3.6f, Wording.laneCount(board, lanes[i]), CLEAR, false));
            parts.add(Part.text("lane-cards:" + i, x, y + 0.5, z, 0f, 1.4f, Wording.laneCards(board, lanes[i]), CLEAR, false));
        }
    }

    private static void addSigns(List<Part> parts, BlockPos origin, TeamView.View view, WorldState state, int withoutStation) {
        double centerX = origin.getX() + ObservatoryPlan.CENTER_X + 0.5;
        List<Wording.Line> banner = new ArrayList<>(Wording.banner(view.source()));
        if (withoutStation > 0) banner.add(Wording.line(Wording.span("+" + withoutStation + " more agent" + (withoutStation == 1 ? " is" : "s are") + " on the status strip", Wording.DIM)));
        // The banner crowns the board, where it is in view from the entrance and hides nobody.
        if (!banner.isEmpty()) parts.add(Part.text("banner", centerX, origin.getY() + ObservatoryPlan.BOARD_MAX_Y + 2.4, origin.getZ() + ObservatoryPlan.BOARD_Z + 0.5, 0f, 2.6f, banner, SIGN_BACKGROUND, false));

        ObservatoryPlan.Cell desk = ObservatoryPlan.REVIEW_DESK, post = ObservatoryPlan.SETUP_POST;
        parts.add(Part.text("review-desk", origin.getX() + desk.x() + 0.5, origin.getY() + desk.y() + 1.3, origin.getZ() + desk.z() + 0.5, 0f, 1.3f, Wording.reviewDesk(view), SIGN_BACKGROUND, true));
        long missing = state.runner().map(RunnerStatus::missing).orElse(0L);
        parts.add(Part.text("setup-post", origin.getX() + post.x() + 0.5, origin.getY() + post.y() + 2.3, origin.getZ() + post.z() + 0.5, 0f, 1.3f,
            Wording.setupPost(view.source(), missing, state.runner().isPresent()), SIGN_BACKGROUND, true));
    }

    /**
     * Steps from the entrance down to the ground, as cells to treat as already ours and empty. They are
     * worked out once, when the site is chosen, and only ever fill air.
     */
    private static Map<BlockPos, String> stair(ServerLevel level, BlockPos origin) {
        Map<BlockPos, String> stair = new HashMap<>();
        for (int step = 1; step <= MAX_STAIR; step++) {
            int y = origin.getY() - step, z = origin.getZ() + ObservatoryPlan.ENTRANCE_Z + step;
            boolean reachedGround = true;
            for (int x = ObservatoryPlan.ENTRANCE_MIN_X; x <= ObservatoryPlan.ENTRANCE_MAX_X; x++)
                if (level.getHeight(Heightmap.Types.MOTION_BLOCKING, origin.getX() + x, z) - 1 < y) reachedGround = false;
            if (reachedGround) break;
            for (int x = ObservatoryPlan.ENTRANCE_MIN_X; x <= ObservatoryPlan.ENTRANCE_MAX_X; x++) {
                BlockPos position = new BlockPos(origin.getX() + x, y, z);
                if (!level.getBlockState(position).isAir()) continue;
                level.setBlock(position, ObservatoryBlocks.get(ObservatoryBlockNames.DECK_INLAY).defaultBlockState(), 3);
                stair.put(position, ObservatoryBlockNames.id(ObservatoryBlockNames.DECK_INLAY));
            }
        }
        return stair;
    }

    /** Animals and players standing where the floor is about to be are stood on top of it instead of inside it. */
    private static void liftCreaturesOntoDeck(ServerLevel level, BlockPos origin) {
        AABB floor = AABB.encapsulatingFullBlocks(origin, origin.offset(ObservatoryPlan.WIDTH - 1, 2, ObservatoryPlan.DEPTH - 1));
        for (LivingEntity creature : level.getEntities(EntityTypeTest.forClass(LivingEntity.class), floor, candidate -> true)) {
            if (ObservatoryPlan.onDeck(creature.getBlockX() - origin.getX(), creature.getBlockZ() - origin.getZ()))
                creature.teleportTo(creature.getX(), origin.getY() + 1.0, creature.getZ());
        }
    }

    /** Removes what the old oak workshop placed, where it is still exactly as placed, and its tagged villagers and graph items. */
    private static void takeDownOldWorkshop(ServerLevel level, WorkspaceInstallationStore.Snapshot old) {
        old.recorded().forEach((position, recorded) -> {
            BlockState now = level.getBlockState(position);
            if (!now.isAir() && ManagedBlockOwnership.matchesRecorded(recorded, describe(now))) level.setBlock(position, Blocks.AIR.defaultBlockState(), 3);
        });
        AABB bounds = AABB.encapsulatingFullBlocks(old.origin(), old.origin().offset(ObservatoryPlan.WIDTH - 1, ObservatoryPlan.HEIGHT, ObservatoryPlan.DEPTH - 1)).inflate(1);
        for (Entity entity : level.getEntities(EntityTypeTest.forClass(Entity.class), bounds, candidate -> candidate.entityTags().stream().anyMatch(tag ->
            tag.startsWith(ObservatoryEntities.AGENT_TAG) || tag.startsWith(OLD_GRAPH_NODE_TAG) || tag.startsWith(OLD_GRAPH_EDGE_TAG)))) entity.discard();
    }

    /** Refreshing reads blocks and entities, so it waits until the whole site is loaded rather than forcing chunks in. */
    private static boolean loaded(ServerLevel level, BlockPos origin) {
        for (int x = 0; x <= ObservatoryPlan.WIDTH; x += 8) for (int z = 0; z <= ObservatoryPlan.DEPTH + 8; z += 8)
            if (!level.isPositionEntityTicking(origin.offset(Math.min(x, ObservatoryPlan.WIDTH - 1), 0, z))) return false;
        return true;
    }

    private static String protectedNote(int playerCells) {
        return playerCells == 0 ? "" : " " + playerCells + " block" + (playerCells == 1 ? " is" : "s are") + " yours and left as you made " + (playerCells == 1 ? "it." : "them.");
    }

    private static BlockPos at(BlockPos origin, ObservatoryPlan.Cell cell) { return origin.offset(cell.x(), cell.y(), cell.z()); }

    /** A block as the ownership rules read it; empty for air. */
    private static String describe(BlockState state) { return state.isAir() ? "" : ManagedBlockOwnership.describe(state.toString()); }

    /** Stores focus before a later server-tick reconciliation; this method never writes a block. */
    public boolean focusInstallation(ServerPlayer player, String agentId) {
        if (!(player.level() instanceof ServerLevel level)) return false;
        return WorkspaceInstallationStore.get(level).focusInstallation(level, player.getUUID(), agentId);
    }

    /** Clears only this player's persisted selection. */
    public boolean clearInstallationFocus(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) return false;
        return WorkspaceInstallationStore.get(level).clearFocus(level, player.getUUID());
    }

    private static String selectedAgentId(String candidate, WorldState state) {
        if (candidate == null || candidate.isBlank()) return "";
        return state.agents().stream().anyMatch(agent -> agent.id().equals(candidate)) ? candidate : "";
    }

    /** Reads the agent from the entity's own saved tag, so clicks keep working after a restart. */
    public static Optional<String> agentIdFor(Entity entity) { return ObservatoryEntities.tagged(entity, ObservatoryEntities.AGENT_TAG); }

    /** The sky's stars are not clickable yet; the graph opens with its key. */
    public Optional<GraphNode> graphNodeFor(ServerPlayer player, Entity entity, WorldState state) { return Optional.empty(); }

    /** Whether a clicked block is part of some observatory's ticket board. */
    public boolean isTicketBoard(ServerLevel level, BlockPos position) {
        for (WorkspaceInstallationStore.Snapshot installation : WorkspaceInstallationStore.get(level).installationsFor(level).values()) {
            if (installation.isOldWorkshop()) continue;
            int x = position.getX() - installation.origin().getX(), y = position.getY() - installation.origin().getY(), z = position.getZ() - installation.origin().getZ();
            if (z == ObservatoryPlan.BOARD_Z && y >= ObservatoryPlan.BOARD_MIN_Y && y <= ObservatoryPlan.BOARD_MAX_Y && x >= ObservatoryPlan.BOARD_MIN_X && x <= ObservatoryPlan.BOARD_MAX_X
                && BlockReconciler.PLAYER.equals(installation.recorded().get(position)) == false) return true;
        }
        return false;
    }

    /** {@code shown} is how many agents have a place on the deck; {@code playerCells} how many cells are the player's own. */
    public record BuildResult(boolean built, boolean refreshed, String message, int shown, int playerCells) { }
    /** {@code protectedInstallations} counts cells newly found to be a player's and left alone. */
    public record RefreshResult(int refreshedInstallations, int protectedInstallations) { }

    private record MinecraftSurface(ServerLevel level) implements SitePlanner.Surface {
        @Override public int topY(int x, int z) { return level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1; }
        @Override public int buildLimit() { return level.getMaxY(); }
    }
}
