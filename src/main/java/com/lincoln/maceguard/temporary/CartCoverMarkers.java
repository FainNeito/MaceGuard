package com.lincoln.maceguard.temporary;

import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.persistence.PersistentDataType;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Keep an ownership receipt in the same save unit as the placed block. A crash can otherwise
 * roll a chunk back to before a successful cleanup but leave the newer empty WAL on disk.
 * Receipts contain only local column/y coordinates; never load another chunk to recover one.
 */
final class CartCoverMarkers {
    private static final NamespacedKey KEY =
            Objects.requireNonNull(NamespacedKey.fromString("maceguard:cart_cover_v1"));
    private static final NamespacedKey FIRE_KEY =
            Objects.requireNonNull(NamespacedKey.fromString("maceguard:cart_fire_v1"));

    private CartCoverMarkers() { }

    private static int coordinate(Block block) {
        return (block.getY() << 8) | ((block.getX() & 15) << 4) | (block.getZ() & 15);
    }

    static boolean mark(Block block) {
        return mark(block, KEY, Material.STONE);
    }

    static boolean markFire(Block block) {
        return mark(block, FIRE_KEY, Material.FIRE);
    }

    private static boolean mark(Block block, NamespacedKey key, Material material) {
        if (block.getType() != material) return false;
        var data = block.getChunk().getPersistentDataContainer();
        int[] before = data.getOrDefault(key, PersistentDataType.INTEGER_ARRAY, new int[0]);
        int position = coordinate(block);
        for (int value : before) if (value == position) return false;
        int[] after = Arrays.copyOf(before, before.length + 1);
        after[before.length] = position;
        data.set(key, PersistentDataType.INTEGER_ARRAY, after);
        return true;
    }

    static boolean owns(Block block) {
        return owns(block, KEY);
    }

    static boolean ownsFire(Block block) {
        return owns(block, FIRE_KEY);
    }

    private static boolean owns(Block block, NamespacedKey key) {
        var data = block.getChunk().getPersistentDataContainer();
        int[] marked = data.get(key, PersistentDataType.INTEGER_ARRAY);
        if (marked == null) return false;
        int position = coordinate(block);
        for (int value : marked) if (value == position) return true;
        return false;
    }

    static void forget(Block block) {
        forget(block, KEY);
    }

    static void forgetFire(Block block) {
        forget(block, FIRE_KEY);
    }

    private static void forget(Block block, NamespacedKey key) {
        var chunk = block.getChunk();
        var marked = chunk.getPersistentDataContainer().get(key, PersistentDataType.INTEGER_ARRAY);
        if (marked == null) return;
        int position = coordinate(block);
        int[] retained = Arrays.stream(marked).filter(value -> value != position).toArray();
        if (marked.length != retained.length) replace(chunk, key, retained);
    }

    static void sweep(Chunk chunk, Predicate<Block> stillTracked) {
        sweep(chunk, KEY, Material.STONE, stillTracked);
    }

    static void sweepFire(Chunk chunk, Predicate<Block> stillTracked) {
        sweep(chunk, FIRE_KEY, Material.FIRE, stillTracked);
    }

    private static void sweep(Chunk chunk, NamespacedKey key, Material material,
                              Predicate<Block> stillTracked) {
        var marked = chunk.getPersistentDataContainer().get(key, PersistentDataType.INTEGER_ARRAY);
        if (marked == null) return;
        int retained = 0;
        for (int position : marked) {
            int y = position >> 8;
            if (y < chunk.getWorld().getMinHeight() || y >= chunk.getWorld().getMaxHeight()) continue;
            Block block = chunk.getBlock((position >> 4) & 15, y, position & 15);
            if (stillTracked.test(block)) marked[retained++] = position;
            else if (block.getType() == material) block.setType(Material.AIR, false);
        }
        if (retained != marked.length) replace(chunk, key, Arrays.copyOf(marked, retained));
    }

    private static void replace(Chunk chunk, NamespacedKey key, int[] retained) {
        var data = chunk.getPersistentDataContainer();
        if (retained.length == 0) data.remove(key);
        else data.set(key, PersistentDataType.INTEGER_ARRAY, retained);
    }
}
