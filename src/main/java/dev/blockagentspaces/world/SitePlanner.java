package dev.blockagentspaces.world;

/**
 * Chooses where the observatory goes. It is built as a deck resting on the highest point under its
 * footprint, so it needs no levelled ground and never has to replace a block: every cell it uses is
 * above everything already there. Only very steep ground is refused, with words that say what to do.
 */
public final class SitePlanner {
    /** Beyond this the deck would hang high in the air on one side and need a very long stair. */
    public static final int MAX_DROP = 10;

    private SitePlanner() { }

    public interface Surface {
        /** The y of the highest block of any kind in this column, leaves and water included. */
        int topY(int x, int z);
        /** The highest y the world lets anyone build at. */
        int buildLimit();
    }

    /** floorY is the y of the deck's floor layer; drop is how far the lowest ground lies below it. */
    public record Site(int minX, int floorY, int minZ, int drop) { }

    public record Result(Site site, String problem) {
        public boolean isSuitable() { return site != null; }
    }

    /** Plans a footprint centred on the player's column. */
    public static Result plan(Surface surface, int centerX, int centerZ) {
        int minX = centerX - ObservatoryPlan.WIDTH / 2, minZ = centerZ - ObservatoryPlan.DEPTH / 2;
        int highest = Integer.MIN_VALUE, lowest = Integer.MAX_VALUE;
        for (int x = minX; x < minX + ObservatoryPlan.WIDTH; x++) for (int z = minZ; z < minZ + ObservatoryPlan.DEPTH; z++) {
            if (!ObservatoryPlan.onDeck(x - minX, z - minZ)) continue;
            int top = surface.topY(x, z);
            highest = Math.max(highest, top);
            lowest = Math.min(lowest, top);
        }
        int drop = highest - lowest;
        if (drop > MAX_DROP) return new Result(null, "The ground here rises and falls " + drop + " blocks under the observatory's "
            + ObservatoryPlan.WIDTH + " by " + ObservatoryPlan.DEPTH + " footprint, which is too steep. Walk to gentler ground (trees count: a clearing is best) and try again. Nothing was changed.");
        int floorY = highest + 1;
        if (floorY + ObservatoryPlan.HEIGHT > surface.buildLimit()) return new Result(null, "This spot is too close to the top of the world to build on. Try lower ground. Nothing was changed.");
        return new Result(new Site(minX, floorY, minZ, drop), "");
    }
}
