package dev.blockagentspaces.world;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Decides which station each agent stands at, so that nobody moves when someone else joins or leaves. */
public final class StationRoster {
    private StationRoster() { }

    /**
     * Keeps every agent that is still on the team at the station it already had, frees the stations
     * of those who left, and gives newcomers the lowest free ones. Agents beyond {@code capacity}
     * get no station; they still appear on the strip.
     */
    public static Map<String, Integer> assign(Map<String, Integer> previous, List<String> agentIds, int capacity) {
        Map<String, Integer> next = new LinkedHashMap<>();
        TreeSet<Integer> free = new TreeSet<>();
        for (int i = 0; i < capacity; i++) free.add(i);
        for (String id : agentIds) {
            Integer kept = previous.get(id);
            if (kept != null && kept >= 0 && kept < capacity && free.remove(kept)) next.put(id, kept);
        }
        for (String id : agentIds) {
            if (next.containsKey(id) || free.isEmpty()) continue;
            next.put(id, free.pollFirst());
        }
        return next;
    }
}
