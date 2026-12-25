package dev.blockagentspaces.world;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Decides, cell by cell, what the observatory may change. A cell is ours only while it still holds
 * the block we last put there. The moment a player changes one, by placing something or by
 * breaking ours, that cell is theirs: it is remembered as {@link #PLAYER} and left alone on every
 * later refresh, while the rest of the room carries on updating around it.
 */
public final class BlockReconciler {
    /** Recorded for a cell a player has taken over. */
    public static final String PLAYER = "#player";

    private BlockReconciler() { }

    /** {@code block} is the block to place, or empty to clear the cell. */
    public record Change<K>(K cell, String block) { }

    public record Result<K>(List<Change<K>> changes, Map<K, String> recorded, int newlyProtected) { }

    /**
     * @param target   the block wanted in each planned cell
     * @param recorded what was last placed in each cell, or {@link #PLAYER}
     * @param actual   what is in the world now, as the game prints it; empty for air
     * @param keep     recorded cells outside the plan that stay as they are (the stair)
     * @param reclaim  true only when the player asks for a rebuild: cells they took over and have since emptied are ours again
     */
    public static <K> Result<K> plan(Map<K, String> target, Map<K, String> recorded, Function<K, String> actual, Predicate<K> keep, boolean reclaim) {
        List<Change<K>> changes = new ArrayList<>();
        Map<K, String> next = new HashMap<>();
        int newlyProtected = 0;
        for (Map.Entry<K, String> wanted : target.entrySet()) {
            K cell = wanted.getKey();
            String before = recorded.get(cell), now = actual.apply(cell);
            boolean empty = now == null || now.isEmpty();
            if (PLAYER.equals(before)) {
                if (reclaim && empty) { changes.add(new Change<>(cell, wanted.getValue())); next.put(cell, wanted.getValue()); }
                else next.put(cell, PLAYER);
            } else if (before == null) {
                if (empty) { changes.add(new Change<>(cell, wanted.getValue())); next.put(cell, wanted.getValue()); }
                else { next.put(cell, PLAYER); newlyProtected++; }
            } else if (!empty && ManagedBlockOwnership.matchesRecorded(before, now)) {
                if (!ManagedBlockOwnership.matchesRecorded(wanted.getValue(), now)) changes.add(new Change<>(cell, wanted.getValue()));
                next.put(cell, wanted.getValue());
            } else {
                next.put(cell, PLAYER);
                newlyProtected++;
            }
        }
        for (Map.Entry<K, String> old : recorded.entrySet()) {
            K cell = old.getKey();
            if (target.containsKey(cell)) continue;
            if (PLAYER.equals(old.getValue())) continue;
            if (keep.test(cell)) { next.put(cell, old.getValue()); continue; }
            String now = actual.apply(cell);
            // Something of ours that is no longer wanted, such as the lamp of an agent who left, is taken away
            // only if it is still exactly what we placed.
            if (now != null && !now.isEmpty() && ManagedBlockOwnership.matchesRecorded(old.getValue(), now)) changes.add(new Change<>(cell, ""));
        }
        return new Result<>(changes, next, newlyProtected);
    }
}
