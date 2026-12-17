package com.lincoln.maceguard.worldguard;

import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class CartFireInteriorTest {
    @Test void grantRequiresTheOnlyRegionToBeThePhysicalWarzone() {
        var manager = mock(RegionManager.class);
        var regions = mock(ApplicableRegionSet.class);
        var zone = new ProtectedCuboidRegion("warzone", BlockVector3.at(-20, 60, -20),
                BlockVector3.at(20, 90, 20));
        var overlay = new ProtectedCuboidRegion("entry", BlockVector3.at(0, 60, 0),
                BlockVector3.at(5, 90, 5));
        var point = new Location(null, 1, 64, 1);
        assertFalse(WorldGuardQueryService.cartFireInterior(null, point, "warzone"));
        assertFalse(WorldGuardQueryService.cartFireInterior(manager, point, "warzone"));
        when(manager.getRegion("warzone")).thenReturn(zone);
        when(manager.getApplicableRegions(BlockVector3.at(1, 64, 1))).thenReturn(regions);
        when(regions.getRegions()).thenReturn(Set.of(zone));
        assertTrue(WorldGuardQueryService.cartFireInterior(manager, point, "warzone"));
        assertFalse(WorldGuardQueryService.cartFireInterior(manager, new Location(null, 21, 64, 0), "warzone"));
        when(regions.getRegions()).thenReturn(Set.of(zone, overlay));
        assertFalse(WorldGuardQueryService.cartFireInterior(manager, point, "warzone"));
        when(regions.getRegions()).thenReturn(Set.of(zone));
        when(regions.isVirtual()).thenReturn(true);
        assertFalse(WorldGuardQueryService.cartFireInterior(manager, point, "warzone"));
        when(regions.isVirtual()).thenReturn(false);
        when(manager.getRegion("__global__")).thenReturn(overlay);
        assertFalse(WorldGuardQueryService.cartFireInterior(manager, point, "warzone"));
    }
}
