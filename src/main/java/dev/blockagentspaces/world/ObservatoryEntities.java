package dev.blockagentspaces.world;

import com.mojang.math.Transformation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Everything in the observatory that is not a block: the agent figures, the words, and the
 * invisible boxes that make figures clickable. Each is a display entity tagged with the site it
 * belongs to and the part it plays, so a refresh updates the ones already there instead of
 * replacing them (nothing flickers), survives a restart, and never touches an entity it did not make.
 */
final class ObservatoryEntities {
    static final String SITE_TAG = "block_agent_spaces:site:";
    static final String PART_TAG = "block_agent_spaces:part:";
    static final String AGENT_TAG = "block_agent_spaces:agent:";
    static final String STATION_TAG = "block_agent_spaces:station:";

    enum Kind { TEXT, FIGURE, HIT }

    /**
     * One thing to show. {@code key} names the part within its site. For text, {@code lines} is used;
     * for a figure, {@code model} (and {@code altModel} when the pose has a second frame) and {@code tint}.
     */
    record Part(String key, Kind kind, double x, double y, double z, float yaw, float scale, List<Wording.Line> lines, int background,
                boolean facesViewer, String model, String altModel, int tint, boolean lit, String agentId, int station, float width, float height) {
        static Part text(String key, double x, double y, double z, float yaw, float scale, List<Wording.Line> lines, int background, boolean facesViewer) {
            return new Part("text:" + key, Kind.TEXT, x, y, z, yaw, scale, lines, background, facesViewer, "", "", 0, true, "", -1, 0, 0);
        }
        static Part figure(String agentId, int station, double x, double y, double z, float yaw, float scale, String model, String altModel, int tint, boolean lit) {
            return new Part("figure:" + agentId, Kind.FIGURE, x, y, z, yaw, scale, List.of(), 0, false, model, altModel, tint, lit, agentId, station, 0, 0);
        }
        /** A prop that is not an agent: it has a model and a tint, cannot be clicked and does not move. */
        static Part prop(String key, double x, double y, double z, float yaw, float scale, String model, int tint, boolean lit) {
            return new Part("prop:" + key, Kind.FIGURE, x, y, z, yaw, scale, List.of(), 0, false, model, "", tint, lit, "", -1, 0, 0);
        }
        static Part hit(String agentId, double x, double y, double z, float width, float height) {
            return new Part("hit:" + agentId, Kind.HIT, x, y, z, 0, 1, List.of(), 0, false, "", "", 0, false, agentId, -1, width, height);
        }
    }

    private record Animated(Entity entity, Part part) { }
    /** How long one frame of motion lasts; the refresher calls {@link #animate} this often. */
    static final int FRAME_TICKS = 10;

    /** What each entity was last given, so an unchanged part costs nothing and sends nothing. */
    private final Map<UUID, Part> applied = new HashMap<>();
    private final Map<String, List<Animated>> animatedBySite = new HashMap<>();
    private final Map<String, ItemStack> stacks = new HashMap<>();

    static String siteKey(BlockPos origin) { return Long.toString(origin.asLong()); }

    static AABB bounds(BlockPos origin) {
        return AABB.encapsulatingFullBlocks(origin.offset(-2, -2, -2), origin.offset(ObservatoryPlan.WIDTH + 2, ObservatoryPlan.HEIGHT + 24, ObservatoryPlan.DEPTH + 2));
    }

    /** Makes the site's entities match {@code parts}: updates what exists, adds what is missing, removes what is no longer wanted. */
    void reconcile(ServerLevel level, BlockPos origin, List<Part> parts) {
        String site = siteKey(origin);
        Map<String, Part> wanted = new HashMap<>();
        for (Part part : parts) wanted.put(part.key(), part);
        Map<String, Entity> found = new HashMap<>();
        for (Entity entity : ours(level, origin)) {
            String key = partKey(entity).orElse("");
            if (!wanted.containsKey(key) || found.putIfAbsent(key, entity) != null) { applied.remove(entity.getUUID()); entity.discard(); }
        }
        List<Animated> animated = new ArrayList<>();
        for (Part part : parts) {
            Entity entity = found.get(part.key());
            boolean fresh = entity == null;
            if (fresh) {
                entity = create(level, part.kind());
                if (entity == null) continue;
                entity.addTag(SITE_TAG + site);
                entity.addTag(PART_TAG + part.key());
                if (!part.agentId().isEmpty()) entity.addTag(AGENT_TAG + part.agentId());
                entity.setNoGravity(true);
            }
            if (fresh || !part.equals(applied.get(entity.getUUID()))) {
                apply(entity, part);
                applied.put(entity.getUUID(), part);
            }
            if (fresh) level.addFreshEntity(entity);
            // Every figure we have live news of moves a little; one turned to stone stays perfectly still.
            if (part.kind() == Kind.FIGURE && !part.agentId().isEmpty() && (part.lit() || !part.altModel().isEmpty())) animated.add(new Animated(entity, part));
        }
        animatedBySite.put(site, animated);
    }

    /** The stations the figures already stand at, read from the entities themselves so a restart moves nobody. */
    Map<String, Integer> stationsOnSite(ServerLevel level, BlockPos origin) {
        Map<String, Integer> stations = new HashMap<>();
        for (Entity entity : ours(level, origin)) {
            Optional<String> agent = tagged(entity, AGENT_TAG), station = tagged(entity, STATION_TAG);
            if (agent.isEmpty() || station.isEmpty()) continue;
            try { stations.put(agent.get(), Integer.parseInt(station.get())); } catch (NumberFormatException ignored) { }
        }
        return stations;
    }

    void removeAll(ServerLevel level, BlockPos origin) {
        for (Entity entity : ours(level, origin)) { applied.remove(entity.getUUID()); entity.discard(); }
        animatedBySite.remove(siteKey(origin));
    }

    /** Swaps working and blocked figures between their two frames. Called a couple of times a second. */
    void animate(boolean secondFrame) {
        for (List<Animated> figures : animatedBySite.values()) for (Animated figure : figures) {
            if (figure.entity().isRemoved() || !(figure.entity() instanceof Display.ItemDisplay display)) continue;
            Part part = figure.part();
            if (!part.altModel().isEmpty()) display.setItemStack(stack(secondFrame ? part.altModel() : part.model(), part.tint()));
            if (!part.lit()) continue;
            // The client glides between the two sizes over the whole frame, so this reads as breathing
            // (deeper while working) for the cost of one small update per figure every half second.
            float stretch = secondFrame ? (part.model().contains("working") ? 1.05f : 1.015f) : 1f;
            display.setTransformationInterpolationDuration(FRAME_TICKS);
            // A changed delay is what tells the client to start a new glide.
            display.setTransformationInterpolationDelay(secondFrame ? 0 : -1);
            display.setTransformation(standing(part.scale(), stretch));
        }
    }

    private List<Entity> ours(ServerLevel level, BlockPos origin) {
        String tag = SITE_TAG + siteKey(origin);
        return new ArrayList<>(level.getEntities(EntityTypeTest.forClass(Entity.class), bounds(origin), entity -> entity.entityTags().contains(tag)));
    }

    private static Optional<String> partKey(Entity entity) { return tagged(entity, PART_TAG); }

    static Optional<String> tagged(Entity entity, String prefix) {
        return entity.entityTags().stream().filter(tag -> tag.startsWith(prefix)).map(tag -> tag.substring(prefix.length())).findFirst();
    }

    private void apply(Entity entity, Part part) {
        entity.snapTo(part.x(), part.y(), part.z(), part.yaw(), 0f);
        switch (part.kind()) {
            case TEXT -> {
                Display.TextDisplay text = (Display.TextDisplay) entity;
                text.setText(component(part.lines()));
                text.setLineWidth(1000);
                text.setBackgroundColor(part.background());
                text.setTextOpacity((byte) -1);
                text.setFlags(Display.TextDisplay.FLAG_SHADOW);
                text.setBillboardConstraints(part.facesViewer() ? Display.BillboardConstraints.VERTICAL : Display.BillboardConstraints.FIXED);
                text.setBrightnessOverride(Brightness.FULL_BRIGHT);
                text.setViewRange(3f);
                text.setTransformation(scaled(part.scale(), 0f));
            }
            case FIGURE -> {
                Display.ItemDisplay figure = (Display.ItemDisplay) entity;
                figure.setItemStack(stack(part.model(), part.tint()));
                figure.setItemTransform(ItemDisplayContext.NONE);
                figure.setBillboardConstraints(Display.BillboardConstraints.FIXED);
                // Lit figures take a warm room light and let their lantern, flag or lens glow on their own;
                // full brightness everywhere flattened them at night.
                figure.setBrightnessOverride(part.lit() ? new Brightness(11, 15) : new Brightness(6, 9));
                figure.setViewRange(3f);
                figure.setShadowRadius(0.6f);
                figure.setShadowStrength(0.7f);
                // The model's feet are half a block below its middle, so it is lifted to stand on the plinth.
                figure.setTransformation(standing(part.scale(), 1f));
                Set<String> stale = new HashSet<>();
                for (String tag : entity.entityTags()) if (tag.startsWith(STATION_TAG)) stale.add(tag);
                stale.forEach(entity::removeTag);
                entity.addTag(STATION_TAG + part.station());
            }
            case HIT -> {
                Interaction box = (Interaction) entity;
                box.setWidth(part.width());
                box.setHeight(part.height());
                box.setResponse(true);
            }
        }
    }

    /** A figure standing on its plinth, stretched upward by {@code stretch} with its feet staying put. */
    private static Transformation standing(float scale, float stretch) {
        return new Transformation(new Vector3f(0f, 0.5f * scale * stretch, 0f), new Quaternionf(), new Vector3f(scale, scale * stretch, scale), new Quaternionf());
    }

    private static Transformation scaled(float scale, float lift) {
        return new Transformation(new Vector3f(0f, lift, 0f), new Quaternionf(), new Vector3f(scale, scale, scale), new Quaternionf());
    }

    private static Component component(List<Wording.Line> lines) {
        MutableComponent text = Component.empty();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) text.append(Component.literal("\n"));
            for (Wording.Span span : lines.get(i).spans()) text.append(Component.literal(span.text()).withColor(span.colour()));
        }
        return text;
    }

    /** A stack that only carries one of the mod's own models and its cloak colour; the same instance is reused. */
    private ItemStack stack(String model, int tint) {
        return stacks.computeIfAbsent(model + "#" + tint, key -> {
            ItemStack stack = new ItemStack(ObservatoryBlocks.get(ObservatoryBlockNames.BRASS));
            stack.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath(ObservatoryBlockNames.NAMESPACE, model));
            stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of(), List.of(), List.of(tint)));
            return stack;
        });
    }

    private static Entity create(ServerLevel level, Kind kind) {
        String path = switch (kind) { case TEXT -> "text_display"; case FIGURE -> "item_display"; case HIT -> "interaction"; };
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(path));
        return type == null ? null : type.create(level, EntitySpawnReason.COMMAND);
    }
}
