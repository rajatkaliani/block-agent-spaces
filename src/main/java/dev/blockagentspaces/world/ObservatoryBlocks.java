package dev.blockagentspaces.world;

import dev.blockagentspaces.BlockAgentSpacesMod;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.LinkedHashMap;
import java.util.Map;

/** The mod's own blocks. The observatory is built only from these, never from vanilla blocks. */
public final class ObservatoryBlocks {
    private static final Map<String, Block> BLOCKS = new LinkedHashMap<>();

    public static final String DECK = "deck", DECK_INLAY = "deck_inlay", WALL = "wall", BRASS = "brass", BOARD = "board", PLINTH = "plinth";
    /** One lamp per state; each shows the state's shape and gives off a different amount of light. */
    public static final String LAMP_IDLE = "lamp_idle", LAMP_WORKING = "lamp_working", LAMP_BLOCKED = "lamp_blocked",
        LAMP_REVIEWING = "lamp_reviewing", LAMP_COMPLETE = "lamp_complete", LAMP_UNKNOWN = "lamp_unknown";

    private ObservatoryBlocks() { }

    public static void register() {
        for (String name : new String[] {DECK, DECK_INLAY, WALL, BOARD, PLINTH}) block(name, 0);
        block(BRASS, 4);
        block(LAMP_IDLE, 4); block(LAMP_WORKING, 13); block(LAMP_BLOCKED, 15);
        block(LAMP_REVIEWING, 11); block(LAMP_COMPLETE, 9); block(LAMP_UNKNOWN, 0);
    }

    public static Block get(String name) {
        Block block = BLOCKS.get(name);
        if (block == null) throw new IllegalArgumentException("unknown observatory block: " + name);
        return block;
    }

    public static Identifier id(String name) { return Identifier.fromNamespaceAndPath(BlockAgentSpacesMod.MOD_ID, name); }

    private static void block(String name, int light) {
        ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id(name));
        Block block = new Block(BlockBehaviour.Properties.of().setId(key).strength(1.5f, 6.0f).lightLevel(state -> light));
        Registry.register(BuiltInRegistries.BLOCK, key, block);
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id(name));
        Registry.register(BuiltInRegistries.ITEM, itemKey, new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        BLOCKS.put(name, block);
    }
}
