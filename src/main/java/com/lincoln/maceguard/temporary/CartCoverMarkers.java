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
 * Keep an ownership receipt in the same save unit as the stone. A crash can otherwise
 * roll a chunk back to before a successful cleanup but leave the newer empty WAL on disk.
 * Receipts contain only local column/y coordinates; never load another chunk to recover one.
 */
final class CartCoverMarkers {
    private static final NamespacedKey KEY =
            Objects.requireNonNull(NamespacedKey.fromString("maceguard:cart_cover_v1"));

    private CartCoverMarkers() { }

    private static int coordinate(Block block) {
        return (block.getY() << 8) | ((block.getX() & 15) << 4) | (block.getZ() & 15);
    }

    static boolean mark(Block block) {
        if (block.getType() != Material.STONE) return false;
        var data = block.getChunk().getPersistentDataContainer();
        int[] before = data.getOrDefault(KEY, PersistentDataType.INTEGER_ARRAY, new int[0]);
        int position = coordinate(block);
        for (int value : before) if (value == position) return false;
        int[] after = Arrays.copyOf(before, before.length + 1);
        after[before.length] = position;
        data.set(KEY, PersistentDataType.INTEGER_ARRAY, after);
        return true;
    }

    static boolean owns(Block block) {
        var data = block.getChunk().getPersistentDataContainer();
        int[] marked = data.get(KEY, PersistentDataType.INTEGER_ARRAY);
        if (marked == null) return false;
        int position = coordinate(block);
        for (int value : marked) if (value == position) return true;
        return false;
    }

    static void forget(Block block) {
        var chunk = block.getChunk();
        var marked = chunk.getPersistentDataContainer().get(KEY, PersistentDataType.INTEGER_ARRAY);
        if (marked == null) return;
        int position = coordinate(block);
        int[] retained = Arrays.stream(marked).filter(value -> value != position).toArray();
        if (marked.length != retained.length) replace(chunk, retained);
    }

    static void sweep(Chunk chunk, Predicate<Block> stillTracked) {
        var marked = chunk.getPersistentDataContainer().get(KEY, PersistentDataType.INTEGER_ARRAY);
        if (marked == null) return;
        int retained = 0;
        for (int position : marked) {
            int y = position >> 8;
            if (y < chunk.getWorld().getMinHeight() || y >= chunk.getWorld().getMaxHeight()) continue;
            Block block = chunk.getBlock((position >> 4) & 15, y, position & 15);
            if (stillTracked.test(block)) marked[retained++] = position;
            else if (block.getType() == Material.STONE) block.setType(Material.AIR, false);
        }
        if (retained != marked.length) replace(chunk, Arrays.copyOf(marked, retained));
    }

    private static void replace(Chunk chunk, int[] retained) {
        var data = chunk.getPersistentDataContainer();
        if (retained.length == 0) data.remove(KEY);
        else data.set(KEY, PersistentDataType.INTEGER_ARRAY, retained);
    }
}
