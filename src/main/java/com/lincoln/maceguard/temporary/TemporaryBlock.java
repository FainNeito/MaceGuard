package com.lincoln.maceguard.temporary;

import java.util.Locale;
import java.util.UUID;

public record TemporaryBlock(String worldUuid, int x, int y, int z, String expectedBlockData,
                             String originalBlockData, long expiresAt, boolean pendingClear,
                             boolean warzoneOwned, Kind kind, UUID coverOwner) {
    // An older reader must not infer ownership of real FIRE after seeing an unknown kind.
    static final String CART_FIRE_RECEIPT = "maceguard:owned_cart_fire";

    public enum Kind {
        COBWEB,
        CART_RAIL,
        WARZONE_WATER,
        CART_COVER,
        CART_FIRE
    }

    public TemporaryBlock(String worldUuid, int x, int y, int z, String expectedBlockData,
                          String originalBlockData, long expiresAt, boolean pendingClear,
                          boolean warzoneOwned, Kind kind) {
        this(worldUuid, x, y, z, expectedBlockData, originalBlockData, expiresAt, pendingClear,
                warzoneOwned, kind, null);
    }

    // Never infer cover ownership from ordinary map stone or a malformed recovery record.
    public boolean cartCover() {
        return kind == Kind.CART_COVER && warzoneOwned && coverOwner != null
                && "minecraft:air".equals(originalBlockData) && "minecraft:stone".equals(expectedBlockData);
    }

    /** Plain fire born in air, and only from the explicit Cart admission path. */
    public boolean cartFire() {
        return kind == Kind.CART_FIRE && warzoneOwned && coverOwner == null
                && "minecraft:air".equals(originalBlockData) && CART_FIRE_RECEIPT.equals(expectedBlockData);
    }

    /** Backward-compatible constructor for existing callers. */
    public TemporaryBlock(String worldUuid, int x, int y, int z, String expectedBlockData,
                          String originalBlockData, long expiresAt, boolean pendingClear,
                          boolean warzoneOwned) {
        this(worldUuid, x, y, z, expectedBlockData, originalBlockData, expiresAt, pendingClear,
                warzoneOwned, inferKind(expectedBlockData));
    }

    /** Old JSON snapshots deserialize a missing kind as null; infer those from managed material. */
    public boolean isKind(Kind expected) {
        Kind effective = kind == null ? inferKind(expectedBlockData) : kind;
        return effective == expected;
    }

    public TemporaryBlock withPendingClear() {
        return pendingClear ? this : new TemporaryBlock(worldUuid, x, y, z, expectedBlockData,
                originalBlockData, expiresAt, true, warzoneOwned, kind, coverOwner);
    }

    public TemporaryBlock withOriginalBlockData(String original) {
        return new TemporaryBlock(worldUuid, x, y, z, expectedBlockData, original,
                expiresAt, pendingClear, warzoneOwned, kind, coverOwner);
    }

    String storageKey() {
        String coordinate = worldUuid + ":" + x + ":" + y + ":" + z;
        // Give bucket admissions a separate slot from web placements at the same block.
        return isKind(Kind.WARZONE_WATER) ? coordinate + ":water" : coordinate;
    }

    private static Kind inferKind(String serialized) {
        String material = materialName(serialized);
        return switch (material) {
            case "RAIL", "POWERED_RAIL", "DETECTOR_RAIL", "ACTIVATOR_RAIL" -> Kind.CART_RAIL;
            default -> Kind.COBWEB;
        };
    }

    private static String materialName(String serialized) {
        if (serialized == null || serialized.isBlank()) return "";
        int properties = serialized.indexOf('[');
        String key = properties < 0 ? serialized : serialized.substring(0, properties);
        int namespace = key.lastIndexOf(':');
        String value = namespace < 0 ? key : key.substring(namespace + 1);
        return value.trim().toUpperCase(Locale.ROOT);
    }
}
