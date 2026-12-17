package com.lincoln.maceguard.worldguard;

import com.lincoln.maceguard.warzone.config.WarzoneControlConfig.BlockPoint;
import com.lincoln.maceguard.warzone.config.WarzoneControlConfig.EntranceCuboid;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CartCoverAreaTest {
    private final RegionManager manager = mock(RegionManager.class);
    private final ApplicableRegionSet regions = mock(ApplicableRegionSet.class);
    private final ProtectedRegion zone = new ProtectedCuboidRegion("warzone",
            BlockVector3.at(-20, 60, -20), BlockVector3.at(20, 90, 20));
    private final ProtectedRegion gate = new ProtectedCuboidRegion("west-gate",
            BlockVector3.at(-19, 60, -2), BlockVector3.at(-16, 90, 2));

    @Test void noImplicitGateOrVirtualScopeAndNoPerimeterOrProtectedOverlays() {
        when(manager.getRegion("warzone")).thenReturn(zone);
        when(manager.getApplicableRegions(any(ProtectedRegion.class))).thenReturn(regions);
        when(regions.getRegions()).thenReturn(Set.of(zone));
        assertFalse(allowed(0, 64));
        when(manager.getRegion("west-gate")).thenReturn(gate);
        assertTrue(allowed(0, 64));
        assertFalse(allowed(19, 64));
        assertTrue(allowed(18, 64));
        assertFalse(allowed(0, 60));
        assertFalse(allowed(0, 90));
        when(regions.getRegions()).thenReturn(Set.of(zone, gate));
        assertFalse(allowed(-14, 64));
        when(regions.getRegions()).thenReturn(Set.of(zone));
        when(regions.isVirtual()).thenReturn(true);
        assertFalse(allowed(0, 64));
        assertFalse(WorldGuardQueryService.cartCoverArea(null,
                new Location(null, 0, 64, 0), "warzone", List.of("west-gate"), 2));
    }

    @Test void multipleLocalCuboidsVetoBeforeAdmissionWithInclusiveClearance() {
        var world = mock(World.class);
        when(world.getName()).thenReturn("world");
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        when(manager.getRegion("warzone")).thenReturn(zone);
        when(manager.getApplicableRegions(any(ProtectedRegion.class))).thenReturn(regions);
        when(regions.getRegions()).thenReturn(Set.of(zone));
        var entrance = new EntranceCuboid("entrance", "world",
                new BlockPoint(-15, -64, -2), new BlockPoint(-14, 319, 1));
        var arena = new EntranceCuboid("arena", "world",
                new BlockPoint(2, 65, 2), new BlockPoint(3, 72, 3));
        var guards = List.of(entrance, arena);
        assertFalse(locallyAllowed(world, guards, -12, 64, 0, 2));
        assertTrue(locallyAllowed(world, guards, -11, 64, 0, 2));
        assertFalse(locallyAllowed(world, guards, -14, 64, 0, 0));
        assertTrue(locallyAllowed(world, guards, -13, 64, 0, 0));
        assertFalse(locallyAllowed(world, guards, 0, 64, 0, 2)); // Touches the arena corner.
        assertTrue(locallyAllowed(world, guards, 0, 63, 0, 2)); // Below the same footprint.
        assertTrue(locallyAllowed(world, guards, 0, 74, 0, 2)); // Above it with one clear block.
        assertFalse(locallyAllowed(world, guards, 0, 73, 0, 2));
        assertFalse(locallyAllowed(world, guards, 19, 64, 0, 2)); // Does not escape the Warzone.
        assertFalse(locallyAllowed(null, guards, -11, 64, 0, 2));
        assertFalse(locallyAllowed(world, guards, -11, 64, 0, 7));
        var safe = new Location(world, -11, 64, 0);
        assertFalse(WorldGuardQueryService.cartCoverArea(manager, safe, "warzone", List.of("west-gate"), guards, 2));
        when(manager.getRegion("west-gate")).thenReturn(gate);
        assertTrue(WorldGuardQueryService.cartCoverArea(manager, safe, "warzone", List.of("west-gate"), guards, 2));
        when(regions.getRegions()).thenReturn(Set.of(zone, gate));
        assertFalse(locallyAllowed(world, guards, -11, 64, 0, 2));
        when(regions.getRegions()).thenReturn(Set.of(zone));
        when(world.getMaxHeight()).thenReturn(319);
        assertFalse(locallyAllowed(world, guards, -11, 64, 0, 2));
        when(world.getMaxHeight()).thenReturn(320);
        when(world.getName()).thenReturn("different_world");
        assertFalse(locallyAllowed(world, guards, -11, 64, 0, 2));
    }

    private boolean locallyAllowed(World world, List<EntranceCuboid> guards, int x, int y, int z, int margin) {
        return WorldGuardQueryService.cartCoverArea(manager, new Location(world, x, y, z),
                "warzone", List.of(), guards, margin);
    }

    private boolean allowed(int x, int y) {
        return WorldGuardQueryService.cartCoverArea(manager, new Location(null, x, y, 0),
                "warzone", List.of("west-gate"), 2);
    }
}
