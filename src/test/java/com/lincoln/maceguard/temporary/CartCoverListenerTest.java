package com.lincoln.maceguard.temporary;

import com.lincoln.maceguard.config.MaceGuardConfig;
import com.lincoln.maceguard.policy.BlockPolicyResolver;
import com.lincoln.maceguard.warzone.config.WarzoneConfig;
import com.lincoln.maceguard.warzone.config.WarzoneControlConfig;
import com.lincoln.maceguard.warzone.rotation.ActiveSelection;
import com.lincoln.maceguard.warzone.rotation.SelectionSourceType;
import com.lincoln.maceguard.warzone.runtime.WarzoneModule;
import com.lincoln.maceguard.worldguard.WorldGuardQueryService;
import com.sk89q.worldguard.bukkit.event.block.BreakBlockEvent;
import com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CartCoverListenerTest {
    private final World world = mock(World.class);
    private final Player player = mock(Player.class);
    private final UUID actor = UUID.randomUUID();
    private final Block stone = mock(Block.class);
    private final Block floor = mock(Block.class);
    private final BlockPlaceEvent place = mock(BlockPlaceEvent.class);
    private final PlaceBlockEvent delegate = mock(PlaceBlockEvent.class);
    private final WorldGuardQueryService queries = mock(WorldGuardQueryService.class);
    private final WarzoneModule warzone = mock(WarzoneModule.class, RETURNS_DEEP_STUBS);
    private final TemporaryBlockService service = mock(TemporaryBlockService.class);
    private final TemporaryBlockAdmissionJournal journal = mock(TemporaryBlockAdmissionJournal.class);
    private final BlockPolicyResolver policies = mock(BlockPolicyResolver.class);
    private final MaceGuardConfig config = mock(MaceGuardConfig.class, RETURNS_DEEP_STUBS);
    private final CartCoverListener listener = new CartCoverListener(queries, warzone, service,
            config, policies, journal);
    private final Location position = new Location(world, 4, 64, 3);
    private final Location target = new Location(world, 5, 64, 3);
    private final BlockState before = mock(BlockState.class);

    @BeforeEach void setup() {
        when(world.getUID()).thenReturn(UUID.randomUUID());
        when(player.getUniqueId()).thenReturn(actor);
        when(player.getLocation()).thenReturn(position);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(stone.getWorld()).thenReturn(world);
        when(stone.getX()).thenReturn(5);
        when(stone.getY()).thenReturn(64);
        when(stone.getZ()).thenReturn(3);
        when(stone.getLocation()).thenReturn(target);
        when(stone.getType()).thenReturn(Material.STONE);
        when(stone.getRelative(BlockFace.DOWN)).thenReturn(floor);
        when(floor.getType()).thenReturn(Material.DIRT);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        Block air = mock(Block.class);
        when(air.getType()).thenReturn(Material.AIR);
        for (BlockFace side : List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST))
            when(stone.getRelative(side)).thenReturn(air);
        when(before.getType()).thenReturn(Material.AIR);
        var held = mock(ItemStack.class);
        when(held.getType()).thenReturn(Material.STONE);
        when(place.getItemInHand()).thenReturn(held);
        when(place.getBlockPlaced()).thenReturn(stone);
        when(place.getBlockReplacedState()).thenReturn(before);
        when(place.getPlayer()).thenReturn(player);
        when(place.getBlockAgainst()).thenReturn(floor);
        when(place.canBuild()).thenReturn(true);
        when(delegate.getOriginalEvent()).thenReturn(place);
        when(delegate.getEffectiveMaterial()).thenReturn(Material.STONE);
        when(delegate.getBlocks()).thenReturn(List.of(stone));
        when(config.enabled()).thenReturn(true);
        when(config.validSchema()).thenReturn(true);
        when(config.temporary().replacements()).thenReturn(Set.of("AIR"));
        when(warzone.cartCoverActive()).thenReturn(true);
        when(warzone.appliesAt(any())).thenReturn(true);
        when(warzone.runtime().controlConfig().gameplay().region().id()).thenReturn("warzone");
        when(warzone.runtime().controlConfig().cartCover().entranceRegionIds()).thenReturn(List.of("gate"));
        when(queries.cartCoverArea(any(), eq("warzone"), eq(List.of("gate")), eq(List.of()), anyInt())).thenReturn(true);
        when(policies.resolve(any())).thenReturn(
                BlockPolicyResolver.Resolution.none(BlockPolicyResolver.Status.NO_EFFECTIVE_VALUE));
        when(service.acceptingNewTemporaryBlocks()).thenReturn(true);
    }

    @Test void onlyTheActualCartKitCanGrantCover() {
        var settings = new WarzoneControlConfig.CartCover(true, List.of("gate"));
        var carts = new WarzoneConfig.ActiveSet(List.of("carts"), "", "",
                Set.of(WarzoneConfig.Effect.CARTS), Map.of());
        for (var type : SelectionSourceType.values()) {
            for (var id : List.of("cart", "smp", "mace", "spear-mace", "other"))
                assertEquals(type == SelectionSourceType.KIT && id.equals("cart"),
                        settings.active(new ActiveSelection(type, id, carts, false)));
        }
        var manual = new ActiveSelection(SelectionSourceType.KIT, "cart", carts, true);
        assertTrue(settings.active(manual));
        assertFalse(new WarzoneControlConfig.CartCover(false, List.of("gate")).active(manual));
        assertFalse(new WarzoneControlConfig.CartCover(true, List.of()).active(manual));
        assertFalse(settings.active(null));
        assertFalse(settings.active(new ActiveSelection(SelectionSourceType.KIT, "cart",
                new WarzoneConfig.ActiveSet(List.of(), "", "", Set.of(), Map.of()), false)));
    }

    @Test void grantDoesNotBypassLaterCancellationsOrSelectionChanges() {
        listener.allowPlace(delegate);
        verify(delegate).setAllowed(true);
        when(place.isCancelled()).thenReturn(true);
        listener.place(place);
        verifyNoInteractions(journal);
        when(place.isCancelled()).thenReturn(false);
        listener.allowPlace(delegate);
        when(warzone.cartCoverActive()).thenReturn(false);
        listener.place(place);
        verify(place).setCancelled(true);
        verifyNoInteractions(journal);
    }

    @Test void limitIsPerOwnerNotGlobalAndChargeIsLeftToVanilla() {
        when(service.coverCount(actor)).thenReturn(3);
        when(journal.track(eq(service), any())).thenReturn(true);
        long start = System.currentTimeMillis();
        listener.allowPlace(delegate);
        listener.place(place);
        var captor = ArgumentCaptor.forClass(TemporaryBlock.class);
        verify(journal).track(eq(service), captor.capture());
        var cover = captor.getValue();
        assertTrue(cover.cartCover());
        assertEquals(actor, cover.coverOwner());
        assertTrue(cover.expiresAt() >= start + 30_000L);
        assertTrue(cover.expiresAt() <= System.currentTimeMillis() + 30_000L);
        verify(player, never()).getInventory();
        when(service.coverCount(actor)).thenReturn(4);
        listener.allowPlace(delegate);
        listener.place(place);
        verify(delegate, times(1)).setAllowed(true);
        verify(place).setCancelled(true);
        verify(journal, times(1)).track(eq(service), any());
    }

    @Test void failsClosedOnStorageFailureOrRejectedJournal() {
        when(service.acceptingNewTemporaryBlocks()).thenReturn(false);
        listener.allowPlace(delegate);
        verify(delegate, never()).setAllowed(true);
        when(service.acceptingNewTemporaryBlocks()).thenReturn(true);
        listener.place(place);
        verify(journal).track(eq(service), any());
        verify(place).setCancelled(true);
    }

    @Test void unexpectedReceiptFailureDoesNotLeaveAnUnmanagedPlacement() {
        when(journal.track(eq(service), any())).thenThrow(new IllegalStateException("receipt failure"));
        assertThrows(IllegalStateException.class, () -> listener.place(place));
        verify(place).setCancelled(true);
    }

    @Test void noProtectedEditsNoNonAirReplacementAndNoMalformedDelegates() {
        when(delegate.getBlocks()).thenReturn(List.of(stone, floor));
        listener.allowPlace(delegate);
        when(delegate.getBlocks()).thenReturn(List.of(floor));
        listener.allowPlace(delegate);
        when(delegate.getBlocks()).thenReturn(List.of(stone));
        var multi = mock(BlockMultiPlaceEvent.class);
        when(multi.getBlockPlaced()).thenReturn(stone);
        when(multi.canBuild()).thenReturn(true);
        when(delegate.getOriginalEvent()).thenReturn(multi);
        listener.allowPlace(delegate);
        when(delegate.getOriginalEvent()).thenReturn(place);
        for (var material : List.of(Material.WATER, Material.SHORT_GRASS, Material.COBWEB,
                Material.RAIL, Material.STONE, Material.CAVE_AIR, Material.LAVA)) {
            when(before.getType()).thenReturn(material);
            listener.allowPlace(delegate);
        }
        when(before.getType()).thenReturn(Material.AIR);
        when(player.getGameMode()).thenReturn(GameMode.CREATIVE);
        listener.allowPlace(delegate);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(warzone.appliesAt(position)).thenReturn(false);
        listener.allowPlace(delegate);
        when(warzone.appliesAt(position)).thenReturn(true);
        when(queries.cartCoverArea(eq(target), any(), anyList(), anyList(), eq(2))).thenReturn(false);
        listener.allowPlace(delegate);
        when(queries.cartCoverArea(eq(target), any(), anyList(), anyList(), eq(2))).thenReturn(true);
        for (var status : BlockPolicyResolver.Status.values()) {
            if (status == BlockPolicyResolver.Status.NO_EFFECTIVE_VALUE) continue;
            when(policies.resolve(target)).thenReturn(BlockPolicyResolver.Resolution.none(status));
            listener.allowPlace(delegate);
        }
        verify(delegate, never()).setAllowed(true);
        verifyNoInteractions(journal);
    }

    @Test void temporarySupportCannotConvertTheMapOrBreakAdjacentPlants() {
        for (Material type : List.of(Material.DIRT_PATH, Material.FARMLAND)) {
            when(floor.getType()).thenReturn(type);
            listener.allowPlace(delegate);
        }
        when(floor.getType()).thenReturn(Material.GRASS_BLOCK);
        when(world.isChunkLoaded(0, 0)).thenReturn(false);
        listener.allowPlace(delegate);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        Block plant = mock(Block.class);
        when(stone.getRelative(BlockFace.EAST)).thenReturn(plant);
        for (Material type : List.of(Material.CACTUS, Material.CHORUS_PLANT)) {
            when(plant.getType()).thenReturn(type);
            listener.allowPlace(delegate);
        }
        verify(delegate, never()).setAllowed(true);
        verifyNoInteractions(journal);
    }

    @Test void grassAndMyceliumDoNotDecayUnderOwnedCoverOnly() {
        BlockFadeEvent fade = mock(BlockFadeEvent.class);
        when(fade.getBlock()).thenReturn(floor);
        when(floor.getRelative(BlockFace.UP)).thenReturn(stone);
        when(fade.getNewState()).thenReturn(before);
        when(before.getType()).thenReturn(Material.DIRT);
        when(service.hasCartCover()).thenReturn(true);
        when(floor.getType()).thenReturn(Material.GRASS_BLOCK);
        listener.preserveGround(fade);
        verify(fade, never()).setCancelled(true);
        var tracked = entry(actor);
        when(service.coverAt(stone)).thenReturn(tracked);
        listener.preserveGround(fade);
        when(floor.getType()).thenReturn(Material.MYCELIUM);
        listener.preserveGround(fade);
        when(before.getType()).thenReturn(Material.AIR);
        listener.preserveGround(fade);
        verify(fade, times(2)).setCancelled(true);
    }

    @Test void opponentCanOnlyMineTrackedStoneWithNoExperienceOrLoot() {
        var breaking = mock(BlockBreakEvent.class);
        when(breaking.getPlayer()).thenReturn(player);
        when(breaking.getBlock()).thenReturn(stone);
        var wg = mock(BreakBlockEvent.class);
        when(wg.getOriginalEvent()).thenReturn(breaking);
        when(wg.getBlocks()).thenReturn(List.of(stone));
        listener.allowBreak(wg);
        listener.breakCover(breaking);
        verify(wg, never()).setAllowed(true);
        verify(breaking, never()).setDropItems(false);
        var other = entry(UUID.randomUUID());
        when(service.coverAt(stone)).thenReturn(other);
        listener.allowBreak(wg);
        listener.breakCover(breaking);
        verify(wg).setAllowed(true);
        verify(breaking).setDropItems(false);
        verify(breaking).setExpToDrop(0);
        verify(service).reconcileCoverNextTick(other);
        var drops = mock(BlockDropItemEvent.class);
        when(drops.getBlock()).thenReturn(stone);
        when(drops.getBlockState()).thenReturn(before);
        when(before.getType()).thenReturn(Material.STONE);
        listener.preventDrops(drops);
        verify(drops).setCancelled(true);
    }

    @Test void pistonsAndEntitiesCannotMoveCoverAndExplosionsKeepOrdinaryBlocks() {
        var temporary = entry(actor);
        when(service.coverAt(stone)).thenReturn(temporary);
        when(service.hasCartCover()).thenReturn(true);
        var extend = mock(BlockPistonExtendEvent.class);
        var retract = mock(BlockPistonRetractEvent.class);
        when(extend.getBlocks()).thenReturn(List.of(floor,stone));
        when(retract.getBlocks()).thenReturn(List.of(stone));
        listener.extend(extend);
        listener.retract(retract);
        verify(extend).setCancelled(true);
        verify(retract).setCancelled(true);
        var entity = mock(EntityChangeBlockEvent.class);
        when(entity.getBlock()).thenReturn(stone);
        listener.entityChange(entity);
        verify(entity).setCancelled(true);
        var explosion = mock(EntityExplodeEvent.class);
        var bed = mock(BlockExplodeEvent.class);
        when(explosion.blockList()).thenReturn(new ArrayList<>(List.of(floor, stone)));
        when(bed.blockList()).thenReturn(new ArrayList<>(List.of(stone, floor)));
        listener.entityExplosion(explosion);
        listener.blockExplosion(bed);
        assertEquals(List.of(floor), explosion.blockList());
        assertEquals(List.of(floor), bed.blockList());
    }

    @Test void noDependentPlacementDirectlyAgainstOrAboveDisposableStone() {
        var temporary = entry(actor);
        when(service.coverAt(stone)).thenReturn(temporary);
        when(service.hasCartCover()).thenReturn(true);
        var attachment = mock(Block.class);
        when(place.getBlockPlaced()).thenReturn(attachment);
        for (var type : List.of(Material.RAIL, Material.COBWEB, Material.STONE_BUTTON, Material.REDSTONE_WIRE)) {
            when(attachment.getType()).thenReturn(type);
            when(place.getBlockAgainst()).thenReturn(stone);
            listener.place(place);
            when(place.getBlockAgainst()).thenReturn(floor);
            when(attachment.getRelative(BlockFace.DOWN)).thenReturn(stone);
            listener.place(place);
        }
        verify(place, times(8)).setCancelled(true);
    }

    private TemporaryBlock entry(UUID owner) {
        return new TemporaryBlock(world.getUID().toString(), 5, 64, 3, "minecraft:stone", "minecraft:air",
                30_000L, false, true, TemporaryBlock.Kind.CART_COVER, owner);
    }
}
