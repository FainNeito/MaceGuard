package com.lincoln.maceguard.worldguard;

import com.lincoln.maceguard.warzone.config.WarzoneControlConfig.EntranceCuboid;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.util.InteropUtils;
import com.sk89q.worldguard.bukkit.util.Materials;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class WorldGuardQueryService {
    private final MaceGuardFlags flags;

    public WorldGuardQueryService(MaceGuardFlags flags) { this.flags = flags; }

    public boolean durabilityAllowed(Location location, Player player) {
        return state(location, player, flags.durability());
    }

    public boolean cobwebsAllowed(Location location, Player player) {
        return state(location, player, flags.cobwebs());
    }

    public boolean warzoneCobwebsAllowed(Location location) {
        if (flags.warzoneCobwebs() == null || location.getWorld() == null) return false;
        StateFlag.State value = query().queryState(BukkitAdapter.adapt(location), null,
                flags.warzoneCobwebs());
        return value != StateFlag.State.DENY;
    }

    public boolean warzoneCombatZoneAllowed(Location location, Player player) {
        return state(location, player, flags.warzoneCombatZone());
    }

    public boolean warzoneStasisDenied(Location location, Player player) {
        if (flags.warzoneStasis() == null || location.getWorld() == null) return false;
        StateFlag.State value = query().queryState(BukkitAdapter.adapt(location),
                player == null ? null : WorldGuardPlugin.inst().wrapPlayer(player),
                flags.warzoneStasis());
        return value == StateFlag.State.DENY;
    }

    public boolean warzoneCombatFlagsAvailable() { return flags.combatFlagsAvailable(); }

    public boolean explosivesDenied(Location location, Player player) {
        if (flags.explosives() == null || location.getWorld() == null) return false;
        StateFlag.State value = query().queryState(BukkitAdapter.adapt(location),
                player == null ? null : WorldGuardPlugin.inst().wrapPlayer(player),
                flags.explosives());
        return value == StateFlag.State.DENY;
    }

    /** Returns whether WorldGuard's native region TNT flag denies this location. */
    public boolean tntDenied(Location location) {
        if (location.getWorld() == null) return false;
        StateFlag.State value = query().queryState(BukkitAdapter.adapt(location), null, Flags.TNT);
        return value == StateFlag.State.DENY;
    }

    /**
     * WorldGuard 7.0.17 cancels TNT and TNT-minecart prime/explode events from the per-world
     * ignition.block-tnt setting, independently of the region TNT flag. Return true only for that
     * ordinary configuration veto. The global activity-halt switch is an emergency boundary and
     * must never be reopened by a Warzone modifier.
     */
    public boolean tntExplosionsGloballyBlocked(Location location) {
        if (location.getWorld() == null) return false;
        var global = WorldGuard.getInstance().getPlatform().getGlobalStateManager();
        if (global.activityHaltToggle) return false;
        return global.get(BukkitAdapter.adapt(location.getWorld())).blockTNTExplosions;
    }

    public boolean buildAllowed(Location location, Player player) {
        return testBuild(location, player);
    }

    public boolean blockPlaceAllowed(Location location, Player player) {
        return testBuild(location, player, Flags.BLOCK_PLACE);
    }

    public boolean blockBreakAllowed(Location location, Player player) {
        return testBuild(location, player, Flags.BLOCK_BREAK);
    }

    public boolean vehiclePlaceAllowed(Location location, Player player) {
        return testBuild(location, player, Flags.PLACE_VEHICLE);
    }

    public boolean vehicleDestroyAllowed(Location location, Player player) {
        return testBuild(location, player, Flags.DESTROY_VEHICLE);
    }

    public boolean lighterAllowed(Location location, Player player) {
        return testBuild(location, player, Flags.LIGHTER);
    }

    public boolean cartFlintPlayerBypasses(Location location, Player player) {
        if (location.getWorld() == null) return false;
        var platform = WorldGuard.getInstance().getPlatform();
        var config = platform.getGlobalStateManager().get(BukkitAdapter.adapt(location.getWorld()));
        var actor = WorldGuardPlugin.inst().wrapPlayer(player);
        return !config.useRegions || (config.fakePlayerBuildOverride && InteropUtils.isFakePlayer(player))
                || platform.getSessionManager().hasBypass(actor, actor.getWorld());
    }

    /** Matches WorldGuard's player-caused FIRE delegates, not the normal rail/block-place check. */
    public boolean cartFlintPlacementNativelyAllowed(Location location, Player player,
                                                     List<StateFlag> relevantFlags) {
        return testFlintAction(location, player, relevantFlags, Flags.BLOCK_PLACE, Flags.LIGHTER);
    }

    /** Additional flags belong to the delegate's caller; Cart does not reopen their explicit deny. */
    public boolean cartFlintDelegateFlagsDenied(Location location, Player player, List<StateFlag> extras) {
        return !extras.isEmpty() && location.getWorld() != null
                && query().queryState(BukkitAdapter.adapt(location), WorldGuardPlugin.inst().wrapPlayer(player),
                        extras.toArray(StateFlag[]::new)) == StateFlag.State.DENY;
    }

    /** WorldGuard's block-use branches for a plain-flint support (TNT is excluded by the caller). */
    public boolean cartFlintSupportNativelyAllowed(Location location, Material material, Player player,
                                                   List<StateFlag> relevantFlags) {
        if (Materials.isConsideredBuildingIfUsed(material)) return testFlintAction(location, player, relevantFlags);
        if (Materials.isInventoryBlock(material)) return testFlintAction(location, player, relevantFlags, Flags.CHEST_ACCESS);
        if (Materials.isAnvil(material)) return testFlintAction(location, player, relevantFlags, Flags.USE_ANVIL);
        if (Materials.isBed(material)) return testFlintAction(location, player, relevantFlags, Flags.INTERACT, Flags.SLEEP);
        if (material == Material.RESPAWN_ANCHOR)
            return testFlintAction(location, player, relevantFlags, Flags.INTERACT, Flags.RESPAWN_ANCHORS);
        if (Materials.isUseFlagApplicable(material))
            return testFlintAction(location, player, relevantFlags, Flags.INTERACT, Flags.USE);
        return testFlintAction(location, player, relevantFlags, Flags.INTERACT);
    }

    private boolean testFlintAction(Location location, Player player, List<StateFlag> relevantFlags,
                                    StateFlag... actionFlags) {
        if (cartFlintPlayerBypasses(location, player)) return true;
        var flagsToTest = new ArrayList<>(relevantFlags);
        flagsToTest.addAll(List.of(actionFlags));
        return testBuild(location, player, flagsToTest.toArray(StateFlag[]::new));
    }

    /** The Cart ignition exception is never an override for a second region or an emergency stop. */
    public boolean cartFireInterior(Location point, String id) {
        if (point.getWorld() == null || !blockPolicyAvailable()) return false;
        var global = WorldGuard.getInstance().getPlatform().getGlobalStateManager();
        if (global.activityHaltToggle || global.get(BukkitAdapter.adapt(point.getWorld())).blockLighter)
            return false;
        return cartFireInterior(regionManager(point), point, id) && effectiveBlockPolicy(point) == null;
    }

    static boolean cartFireInterior(RegionManager manager, Location point, String id) {
        if (manager == null || manager.getRegion("__global__") != null) return false;
        var zone = manager.getRegion(id);
        if (zone == null || !zone.isPhysicalArea()) return false;
        var cell = com.sk89q.worldedit.math.BlockVector3.at(
                point.getBlockX(), point.getBlockY(), point.getBlockZ());
        if (!zone.contains(cell)) return false;
        var regions = manager.getApplicableRegions(cell);
        return !regions.isVirtual() && regions.getRegions().equals(java.util.Set.of(zone));
    }

    public String effectiveResetProfile(Location location) {
        if (flags.resetProfile() == null || location.getWorld() == null) return null;
        return query().queryValue(BukkitAdapter.adapt(location), null, flags.resetProfile());
    }

    public boolean blockPolicyAvailable() { return flags.blockPolicy() != null; }

    public String effectiveBlockPolicy(Location location) {
        BlockPolicyReference reference = effectiveBlockPolicyReference(location);
        return reference == null ? null : reference.policyName();
    }

    /**
     * Returns the effective string value and the direct, inherited, global, or fallback source
     * that supplied it. Liquid confinement uses the stable source region ID so two distinct boxes
     * with the same named policy do not become one shared liquid scope.
     */
    public BlockPolicyReference effectiveBlockPolicyReference(Location location) {
        if (!blockPolicyAvailable() || location.getWorld() == null) return null;
        String effective = query().queryValue(BukkitAdapter.adapt(location), null,
                flags.blockPolicy());
        if (effective == null || effective.isBlank()) return null;

        List<ProtectedRegion> applicable = applicableRegions(location);
        for (ProtectedRegion region : applicable) {
            for (ProtectedRegion source = region; source != null; source = source.getParent()) {
                String direct = source.getFlag(flags.blockPolicy());
                if (effective.equals(direct)) {
                    String kind = source == region ? "direct" : "inherited";
                    return new BlockPolicyReference(source.getId(), effective, kind, false);
                }
            }
        }

        RegionManager manager = regionManager(location);
        ProtectedRegion global = manager == null ? null : manager.getRegion("__global__");
        if (global != null && effective.equals(global.getFlag(flags.blockPolicy())))
            return new BlockPolicyReference(global.getId(), effective, "global", true);

        String scopeId = applicable.isEmpty()
                ? "world@" + location.getWorld().getUID()
                : "effective@" + applicable.getFirst().getId();
        return new BlockPolicyReference(scopeId, effective, "effective-fallback", false);
    }

    public List<ProtectedRegion> applicableRegions(Location location) {
        if (location.getWorld() == null) return List.of();
        return query().getApplicableRegions(BukkitAdapter.adapt(location)).getRegions().stream()
                .sorted(Comparator.comparingInt(ProtectedRegion::getPriority).reversed()
                        .thenComparing(ProtectedRegion::getId)).toList();
    }

    /** Returns the first configured region newly entered at the destination. */
    public String enteringRegion(Location from, Location to, List<String> regionIds) {
        if (to == null || to.getWorld() == null || regionIds.isEmpty()) return null;
        RegionManager manager = regionManager(to);
        if (manager == null) return null;
        boolean sameWorld = sameWorld(from, to);
        for (String id : regionIds) {
            ProtectedRegion target = manager.getRegion(id);
            if (newlyEntered(target, from, to, sameWorld)) return id;
        }
        return null;
    }

    private static boolean sameWorld(Location from, Location to) {
        return from != null && from.getWorld() != null
                && from.getWorld().getUID().equals(to.getWorld().getUID());
    }

    private static boolean newlyEntered(ProtectedRegion target, Location from, Location to,
                                        boolean sameWorld) {
        if (target == null || !target.contains(to.getBlockX(), to.getBlockY(), to.getBlockZ()))
            return false;
        return !sameWorld || !target.contains(from.getBlockX(), from.getBlockY(), from.getBlockZ());
    }

    // Read the live region index, not the point-query cache. Even lower-priority overlays
    // are protected. A region removed while the kit is active immediately stops new grants.
    public boolean cartCoverArea(Location location, String id, List<String> entrances, int margin) {
        return cartCoverArea(location, id, entrances, List.of(), margin);
    }

    public boolean cartCoverArea(Location location, String id, List<String> entrances,
                                 List<EntranceCuboid> cuboids, int margin) {
        if (WorldGuard.getInstance().getPlatform().getGlobalStateManager().activityHaltToggle) return false;
        return cartCoverArea(regionManager(location), location, id, entrances, cuboids, margin);
    }

    static boolean cartCoverArea(RegionManager manager, Location point, String id,
                                 List<String> entrances, int margin) {
        return cartCoverArea(manager, point, id, entrances, List.of(), margin);
    }

    static boolean cartCoverArea(RegionManager manager, Location point, String id,
                                 List<String> entrances, List<EntranceCuboid> cuboids, int margin) {
        if (manager == null || (entrances.isEmpty() && cuboids.isEmpty()) || (margin != 0 && margin != 2))
            return false;
        for (EntranceCuboid box : cuboids) {
            if (!cuboidWorldResolved(point.getWorld(), box)
                    || box.intersects(point.getBlockX(), point.getBlockY(), point.getBlockZ(), margin)) return false;
        }
        var outer = manager.getRegion(id);
        if (outer == null || !outer.isPhysicalArea()) return false;
        for (String entranceId : entrances) {
            var entrance = manager.getRegion(entranceId);
            if (entrance == null || !entrance.isPhysicalArea() || entrance.equals(outer)) return false;
        }
        int x = point.getBlockX(), y = point.getBlockY(), z = point.getBlockZ();
        int vertical = margin == 0 ? 0 : 1;
        // Checking only the corners would let a concave polygon intrude into the footprint.
        for (int dx = -margin; dx <= margin; dx++) {
            for (int dz = -margin; dz <= margin; dz++) {
                if (!outer.contains(x + dx, y - vertical, z + dz)
                        || !outer.contains(x + dx, y + vertical, z + dz)) return false;
            }
        }
        var footprint = new ProtectedCuboidRegion("mg-cart-check",
                BlockVector3.at(x - margin, y - vertical, z - margin),
                BlockVector3.at(x + margin, y + vertical, z + margin));
        var regions = manager.getApplicableRegions(footprint);
        return !regions.isVirtual() && regions.getRegions().equals(java.util.Set.of(outer));
    }

    public boolean cartCoverCuboidResolved(World world, String id, EntranceCuboid cuboid) {
        if (!cuboidWorldResolved(world, cuboid)) return false;
        var manager = regionManager(new Location(world, 0, 0, 0));
        var outer = manager == null ? null : manager.getRegion(id);
        if (outer == null || !outer.isPhysicalArea()) return false;
        var min = cuboid.min();
        var max = cuboid.max();
        var footprint = new ProtectedCuboidRegion("mg-cart-guard-check", BlockVector3.at(min.x(), min.y(), min.z()),
                BlockVector3.at(max.x(), max.y(), max.z()));
        var overlapping = manager.getApplicableRegions(footprint);
        return !overlapping.isVirtual() && overlapping.getRegions().contains(outer);
    }

    private static boolean cuboidWorldResolved(World world, EntranceCuboid cuboid) {
        return world != null && cuboid.world().equals(world.getName())
                && cuboid.fitsHeight(world.getMinHeight(), world.getMaxHeight());
    }

    public boolean regionExists(World world, String regionId) {
        if (world == null) return false;
        RegionManager manager = WorldGuard.getInstance().getPlatform().getRegionContainer()
                .get(BukkitAdapter.adapt(world));
        return manager != null && manager.getRegion(regionId) != null;
    }

    private RegionManager regionManager(Location location) {
        if (location.getWorld() == null) return null;
        return WorldGuard.getInstance().getPlatform().getRegionContainer()
                .get(BukkitAdapter.adapt(location.getWorld()));
    }

    private boolean state(Location location, Player player, StateFlag flag) {
        if (flag == null || location.getWorld() == null) return false;
        StateFlag.State value = query().queryState(BukkitAdapter.adapt(location),
                player == null ? null : WorldGuardPlugin.inst().wrapPlayer(player), flag);
        return value == StateFlag.State.ALLOW;
    }

    private boolean testBuild(Location location, Player player, StateFlag... additionalFlags) {
        if (location.getWorld() == null) return false;
        var localPlayer = player == null ? null : WorldGuardPlugin.inst().wrapPlayer(player);
        if (localPlayer != null && WorldGuard.getInstance().getPlatform().getSessionManager()
                .hasBypass(localPlayer, localPlayer.getWorld())) return true;
        return query().testBuild(BukkitAdapter.adapt(location), localPlayer, additionalFlags);
    }

    private RegionQuery query() {
        return WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
    }

    public record BlockPolicyReference(String regionId, String policyName, String sourceKind,
                                       boolean globalSource) {
        public BlockPolicyReference(String regionId, String policyName) {
            this(regionId, policyName, "unknown", "__global__".equals(regionId));
        }
    }
}
