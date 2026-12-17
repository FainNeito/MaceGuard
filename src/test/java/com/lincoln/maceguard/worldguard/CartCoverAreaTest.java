package com.lincoln.maceguard.worldguard;

import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.Location;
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

    private boolean allowed(int x, int y) {
        return WorldGuardQueryService.cartCoverArea(manager, new Location(null, x, y, 0),
                "warzone", List.of("west-gate"), 2);
    }
}
