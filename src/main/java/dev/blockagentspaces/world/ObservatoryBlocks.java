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

    private ObservatoryBlocks() { }

    public static void register() {
        ObservatoryBlockNames.LIGHT.forEach(ObservatoryBlocks::block);
    }

    public static Block get(String name) {
        Block block = BLOCKS.get(name);
        if (block == null) throw new IllegalArgumentException("unknown observatory block: " + name);
        return block;
    }

    public static Identifier id(String name) { return Identifier.fromNamespaceAndPath(BlockAgentSpacesMod.MOD_ID, name); }

    private static void block(String name, int light) {
        ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id(name));
        Block block = new Block(BlockBehaviour.Properties.of().setId(key).strength(1.5f, 6.0f).lightLevel(state -> light)
            // Nothing spawns on the observatory, so a quiet deck at night stays safe to stand on.
            .isValidSpawn((state, level, position, type) -> false));
        Registry.register(BuiltInRegistries.BLOCK, key, block);
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id(name));
        Registry.register(BuiltInRegistries.ITEM, itemKey, new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        BLOCKS.put(name, block);
    }
}
