package dev.blockagentspaces.world;

/**
 * Chooses where the observatory goes. It is built as a deck resting on the highest point under its
 * footprint, so it needs no levelled ground and never has to replace a block: every cell it uses is
 * above everything already there. On a slope it looks a little way around the player for gentler
 * ground instead of sending them off to find some, and says where it went.
 */
public final class SitePlanner {
    /** Ground this even is used where the player stands, without looking further. */
    public static final int GOOD_DROP = 6;
    /** Beyond this the deck would hang far out over a cliff; it is the only ground refused. */
    public static final int MAX_DROP = 40;
    /** How far from the player, in blocks, a gentler site may be. */
    public static final int SEARCH = 24, STEP = 8;

    private SitePlanner() { }

    public interface Surface {
        /** The y of the highest block of any kind in this column, leaves and water included. */
        int topY(int x, int z);
        /** The highest y the world lets anyone build at. */
        int buildLimit();
    }

    /** floorY is the y of the deck's floor layer; drop is how far the lowest ground lies below it; moved is how far from the player it is. */
    public record Site(int minX, int floorY, int minZ, int drop, int movedX, int movedZ) {
        public boolean moved() { return movedX != 0 || movedZ != 0; }
        /** "16 blocks north-east", for telling the player where the observatory went. */
        public String movedWords() {
            String northSouth = movedZ < 0 ? "north" : movedZ > 0 ? "south" : "", eastWest = movedX > 0 ? "east" : movedX < 0 ? "west" : "";
            String direction = northSouth.isEmpty() || eastWest.isEmpty() ? northSouth + eastWest : northSouth + "-" + eastWest;
            return Math.round(Math.hypot(movedX, movedZ)) + " blocks " + direction;
        }
    }

    public record Result(Site site, String problem) {
        public boolean isSuitable() { return site != null; }
    }

    /** Plans a footprint centred on the player's column, or on the gentlest ground close by. */
    public static Result plan(Surface surface, int centerX, int centerZ) {
        Site here = at(surface, centerX, centerZ, 0, 0);
        Site best = here;
        if (here.drop() > GOOD_DROP) {
            for (int dx = -SEARCH; dx <= SEARCH; dx += STEP) for (int dz = -SEARCH; dz <= SEARCH; dz += STEP) {
                if (dx == 0 && dz == 0) continue;
                Site candidate = at(surface, centerX + dx, centerZ + dz, dx, dz);
                // A clearly gentler site wins; between similar ones, the nearer.
                if (candidate.drop() < best.drop() - 1 || candidate.drop() <= best.drop() && distance(candidate) < distance(best)) best = candidate;
            }
        }
        if (best.drop() > MAX_DROP) return new Result(null, "The ground around here rises and falls " + best.drop() + " blocks under the observatory's "
            + ObservatoryPlan.WIDTH + " by " + ObservatoryPlan.DEPTH + " footprint, which is too steep even nearby. Walk to gentler ground and try again. Nothing was changed.");
        if (best.floorY() + ObservatoryPlan.HEIGHT > surface.buildLimit()) return new Result(null, "This spot is too close to the top of the world to build on. Try lower ground. Nothing was changed.");
        return new Result(best, "");
    }

    private static double distance(Site site) { return Math.hypot(site.movedX(), site.movedZ()); }

    private static Site at(Surface surface, int centerX, int centerZ, int movedX, int movedZ) {
        int minX = centerX - ObservatoryPlan.WIDTH / 2, minZ = centerZ - ObservatoryPlan.DEPTH / 2;
        int highest = Integer.MIN_VALUE, lowest = Integer.MAX_VALUE;
        for (int x = minX; x < minX + ObservatoryPlan.WIDTH; x++) for (int z = minZ; z < minZ + ObservatoryPlan.DEPTH; z++) {
            if (!ObservatoryPlan.onDeck(x - minX, z - minZ)) continue;
            int top = surface.topY(x, z);
            highest = Math.max(highest, top);
            lowest = Math.min(lowest, top);
        }
        return new Site(minX, highest + 1, minZ, highest - lowest, movedX, movedZ);
    }
}
