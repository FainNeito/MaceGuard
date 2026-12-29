package com.lincoln.maceguard.explosive;

import com.lincoln.maceguard.MaceGuardPlugin;
import com.lincoln.maceguard.bootstrap.PluginRuntime;
import com.lincoln.maceguard.temporary.TemporaryBlockAdmissionJournal;
import com.lincoln.maceguard.temporary.TemporaryBlockService;
import com.lincoln.maceguard.warzone.config.WarzoneConfig;
import com.lincoln.maceguard.warzone.rotation.ActiveSelection;
import com.lincoln.maceguard.warzone.rotation.RotationManager;
import com.lincoln.maceguard.warzone.rotation.SelectionSourceType;
import com.lincoln.maceguard.warzone.runtime.WarzoneModule;
import com.lincoln.maceguard.warzone.runtime.WarzoneRuntime;
import com.lincoln.maceguard.worldguard.WorldGuardQueryService;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Arrow;
import org.bukkit.event.Event.Result;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.clearInvocations;

class ExplosiveControlListenerTest {
    @Test void predictedBlockUseDenialDoesNotDenyFlintItemUse() {
        FlintHarness f = new FlintHarness();
        when(f.interaction.isCancelled()).thenReturn(true);
        when(f.interaction.useInteractedBlock()).thenReturn(org.bukkit.event.Event.Result.DENY);
        when(f.interaction.useItemInHand()).thenReturn(org.bukkit.event.Event.Result.DEFAULT);
        f.cart.listener.onWorldGuardCartUseItem(f.itemUse);
        verify(f.itemUse).setAllowed(true);
        verify(f.interaction, never()).setCancelled(false);
        clearInvocations(f.itemUse);
        when(f.interaction.useItemInHand()).thenReturn(org.bukkit.event.Event.Result.DENY);
        f.cart.listener.onWorldGuardCartUseItem(f.itemUse);
        verify(f.itemUse, never()).setAllowed(true);
    }
    @Test void cartsGrantFlintBlockAndItemUseEvenWhenLighterAlreadyAllowed() {
        FlintHarness f = new FlintHarness();
        when(f.cart.worldGuard.lighterAllowed(f.cart.location, f.player)).thenReturn(true);
        f.cart.listener.onWorldGuardCartUseBlock(f.blockUse);
        f.cart.listener.onWorldGuardCartUseItem(f.itemUse);
        verify(f.blockUse).setAllowed(true);
        verify(f.itemUse).setAllowed(true);
        verify(f.interaction, never()).setCancelled(false);
    }

    @Test void cartsOffDoNotGrantFlintUse() {
        FlintHarness f = new FlintHarness();
        when(f.cart.runtime.rotations().active()).thenReturn(new WarzoneConfig.ActiveSet(
                java.util.List.of(), "None", "None", Set.of(), Map.of()));
        f.cart.listener.onWorldGuardCartUseBlock(f.blockUse);
        f.cart.listener.onWorldGuardCartUseItem(f.itemUse);
        verify(f.blockUse, never()).setAllowed(true);
        verify(f.itemUse, never()).setAllowed(true);
    }

    @Test void flintCannotCrossIntoSpawnOrOutsideWarzone() {
        FlintHarness f = new FlintHarness();
        Location outside = mock(Location.class);
        when(f.fire.getLocation()).thenReturn(outside);
        when(f.cart.runtime.appliesAt(outside)).thenReturn(false);
        f.cart.listener.onWorldGuardCartUseBlock(f.blockUse);
        verify(f.blockUse, never()).setAllowed(true);
    }

    @Test void playerOutsideWarzoneCannotGainFlintGrant() {
        FlintHarness f = new FlintHarness();
        Location outside = mock(Location.class);
        when(f.player.getLocation()).thenReturn(outside);
        when(f.cart.module.appliesAt(outside)).thenReturn(false);
        f.cart.listener.onWorldGuardCartUseBlock(f.blockUse);
        verify(f.blockUse, never()).setAllowed(true);
    }

    @Test void cancelledAndLeftClickFlintInteractionsAreNotReopened() {
        FlintHarness f = new FlintHarness();
        when(f.interaction.isCancelled()).thenReturn(true);
        when(f.interaction.useItemInHand()).thenReturn(org.bukkit.event.Event.Result.DENY);
        f.cart.listener.onWorldGuardCartUseBlock(f.blockUse);
        when(f.interaction.isCancelled()).thenReturn(false);
        when(f.interaction.useItemInHand()).thenReturn(org.bukkit.event.Event.Result.DEFAULT);
        when(f.interaction.getAction()).thenReturn(org.bukkit.event.block.Action.LEFT_CLICK_BLOCK);
        f.cart.listener.onWorldGuardCartUseItem(f.itemUse);
        verify(f.blockUse, never()).setAllowed(true);
        verify(f.itemUse, never()).setAllowed(true);
    }

    @Test void flintGrantDoesNotPermitOrdinaryBlockPlacementOrTnt() {
        FlintHarness f = new FlintHarness();
        var place = mock(com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent.class);
        when(place.getOriginalEvent()).thenReturn(f.interaction);
        for (Material material : java.util.List.of(Material.STONE, Material.TNT, Material.NETHER_PORTAL)) {
            when(place.getEffectiveMaterial()).thenReturn(material);
            f.cart.listener.onWorldGuardCartBlockPlace(place);
        }
        verify(place, never()).setAllowed(true);
    }

    @Test void flintGrantCoversCandleAndCampfireModification() {
        FlintHarness f = new FlintHarness();
        for (Material material : java.util.List.of(Material.CANDLE, Material.RED_CANDLE,
                Material.CANDLE_CAKE, Material.RED_CANDLE_CAKE, Material.CAMPFIRE, Material.SOUL_CAMPFIRE)) {
            var place = mock(com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent.class);
            when(place.getOriginalEvent()).thenReturn(f.interaction);
            when(place.getEffectiveMaterial()).thenReturn(material);
            f.cart.listener.onWorldGuardCartBlockPlace(place);
            verify(place).setAllowed(true);
        }
    }

    @Test void fireIgnitionGrantDoesNotDependOnLighterFlagDenial() {
        FlintHarness f = new FlintHarness();
        var original = mock(org.bukkit.event.block.BlockIgniteEvent.class);
        var place = mock(com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent.class);
        when(original.getCause()).thenReturn(org.bukkit.event.block.BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL);
        when(original.getPlayer()).thenReturn(f.player);
        when(original.getBlock()).thenReturn(f.fire);
        when(place.getOriginalEvent()).thenReturn(original);
        when(place.getExplicitResult()).thenReturn(Result.DEFAULT);
        when(f.cart.worldGuard.lighterAllowed(f.cart.location, f.player)).thenReturn(true);
        f.cart.listener.onWorldGuardCartBlockPlace(place);
        verify(place).setAllowed(true);
        verify(original, never()).setCancelled(false);
    }

    @Test void holdingFlintDoesNotGrantChestDoorOrOrdinaryTntAccess() {
        FlintHarness f = new FlintHarness();
        for (Material material : java.util.List.of(Material.CHEST, Material.OAK_DOOR, Material.TNT)) {
            when(f.clicked.getType()).thenReturn(material);
            f.cart.listener.onWorldGuardCartUseBlock(f.blockUse);
        }
        verify(f.blockUse, never()).setAllowed(true);
    }

    @Test void flintGrantCoversTheSecondSingleFirePlacementButNeverReopensAVeto() {
        var f = new FirePlacement();
        f.attempt();
        verify(f.delegate).setAllowed(true);
        verify(f.place, never()).setCancelled(false);
        clearInvocations(f.delegate);
        when(f.place.isCancelled()).thenReturn(true);
        f.attempt();
        when(f.place.isCancelled()).thenReturn(false);
        when(f.delegate.isCancelled()).thenReturn(true);
        f.attempt();
        when(f.delegate.isCancelled()).thenReturn(false);
        when(f.place.canBuild()).thenReturn(false);
        f.attempt();
        var multi = mock(org.bukkit.event.block.BlockMultiPlaceEvent.class);
        when(multi.getBlockPlaced()).thenReturn(f.base.fire);
        when(multi.canBuild()).thenReturn(true);
        when(f.delegate.getOriginalEvent()).thenReturn(multi);
        f.attempt();
        verify(f.delegate, never()).setAllowed(true);
    }

    @Test void onlyOurFinalWorldGuardGrantedFlameReceivesTheThirtySecondAdmission() {
        var f = new FirePlacement();
        var service = mock(TemporaryBlockService.class);
        var journal = mock(TemporaryBlockAdmissionJournal.class);
        when(f.base.cart.pluginRuntime.temporaryBlocks()).thenReturn(service);
        when(f.base.cart.pluginRuntime.temporaryAdmissions()).thenReturn(journal);
        when(journal.trackCartFire(org.mockito.ArgumentMatchers.eq(service),
                org.mockito.ArgumentMatchers.eq(f.base.fire), org.mockito.ArgumentMatchers.anyLong())).thenReturn(true);
        var listener = f.base.cart.listener;
        listener.onCartFlintPlacement(f.place);
        verify(journal, never()).trackCartFire(any(), any(), org.mockito.ArgumentMatchers.anyLong());
        long before = System.currentTimeMillis();
        f.attempt();
        listener.onCartFlintPlacement(f.place);
        long after = System.currentTimeMillis();
        listener.onCartFlintPlacement(f.place);
        verify(service).retireStaleCartFire(f.base.fire, Material.AIR);
        verify(journal).trackCartFire(org.mockito.ArgumentMatchers.eq(service),
                org.mockito.ArgumentMatchers.eq(f.base.fire), org.mockito.ArgumentMatchers.longThat(
                        value -> value >= before + 30_000L && value <= after + 30_000L));
        verify(f.place, never()).setCancelled(true);
    }

    @Test void deniedUnrecordableOrNoLongerEligibleFinalPlacementNeverPersistsFire() {
        var f = new FirePlacement();
        var service = mock(TemporaryBlockService.class);
        var journal = mock(TemporaryBlockAdmissionJournal.class);
        when(f.base.cart.pluginRuntime.temporaryBlocks()).thenReturn(service);
        when(f.base.cart.pluginRuntime.temporaryAdmissions()).thenReturn(journal);
        var listener = f.base.cart.listener;
        f.attempt();
        when(f.place.isCancelled()).thenReturn(true);
        listener.onCartFlintPlacement(f.place);
        verify(journal, never()).trackCartFire(any(), any(), org.mockito.ArgumentMatchers.anyLong());
        when(f.place.isCancelled()).thenReturn(false);
        f.attempt();
        when(f.base.cart.runtime.appliesAt(f.actor)).thenReturn(false);
        listener.onCartFlintPlacement(f.place);
        verify(f.place).setCancelled(true);
        verify(journal, never()).trackCartFire(any(), any(), org.mockito.ArgumentMatchers.anyLong());
        clearInvocations(f.place);
        when(f.base.cart.runtime.appliesAt(f.actor)).thenReturn(true);
        f.attempt();
        listener.onCartFlintPlacement(f.place);
        verify(journal).trackCartFire(any(), any(), org.mockito.ArgumentMatchers.anyLong());
        verify(f.place).setCancelled(true);
    }

    @Test void nativeFireBuilderBypassAndAnotherPluginsAllowDoNotNeedOurJournal() {
        var f = new FirePlacement();
        var journal = f.installFireJournal(false);
        var listener = f.base.cart.listener;
        var queries = f.base.cart.worldGuard;
        when(queries.cartFlintPlacementNativelyAllowed(f.base.cart.location, f.base.player, List.of()))
                .thenReturn(true);
        f.attempt();
        listener.onCartFlintPlacement(f.place);
        when(queries.cartFlintPlacementNativelyAllowed(f.base.cart.location, f.base.player, List.of()))
                .thenReturn(false);
        when(queries.cartFlintPlayerBypasses(f.base.cart.location, f.base.player)).thenReturn(true);
        f.attempt();
        listener.onCartFlintPlacement(f.place);
        when(queries.cartFlintPlayerBypasses(f.base.cart.location, f.base.player)).thenReturn(false);
        when(f.delegate.getExplicitResult()).thenReturn(Result.ALLOW);
        f.attempt();
        listener.onCartFlintPlacement(f.place);
        verify(f.delegate, never()).setAllowed(true);
        verify(f.place, never()).setCancelled(true);
        verify(journal, never()).trackCartFire(any(), any(), org.mockito.ArgumentMatchers.anyLong());
    }

    @Test void aLaterOrdinaryPlacementStillNeedsAReceiptIfCartGrantedTheIgnition() {
        var f = new FirePlacement();
        var journal = f.installFireJournal(true);
        var listener = f.base.cart.listener;
        var ignite = mock(BlockIgniteEvent.class);
        var initial = mock(com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent.class);
        when(ignite.getCause()).thenReturn(BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL);
        when(ignite.getBlock()).thenReturn(f.base.fire);
        when(ignite.getPlayer()).thenReturn(f.base.player);
        when(initial.getOriginalEvent()).thenReturn(ignite);
        when(initial.getExplicitResult()).thenReturn(Result.DEFAULT);
        when(initial.getResult()).thenReturn(Result.ALLOW);
        when(f.base.fire.getType()).thenReturn(Material.AIR);
        listener.onWorldGuardCartBlockPlace(initial);
        verify(initial).setAllowed(true);
        when(f.base.fire.getType()).thenReturn(Material.FIRE);
        when(f.base.cart.worldGuard.cartFlintPlacementNativelyAllowed(f.base.cart.location, f.base.player, List.of()))
                .thenReturn(true);
        f.attempt();
        listener.onCartFlintPlacement(f.place);
        verify(f.delegate, never()).setAllowed(true);
        verify(journal).trackCartFire(any(), any(), org.mockito.ArgumentMatchers.anyLong());
        verify(f.place, never()).setCancelled(true);
    }

    @Test void worldGuardDeniedSupportCanBeOwnedWithEitherNonDeniedItemResult() {
        for (var itemUse : List.of(Result.DEFAULT, Result.ALLOW)) {
            var f = new FirePlacement();
            var journal = f.installFireJournal(true);
            var listener = f.base.cart.listener;
            when(f.base.blockUse.getBlocks()).thenReturn(List.of(f.base.clicked));
            when(f.base.blockUse.getExplicitResult()).thenReturn(Result.DEFAULT);
            when(f.base.blockUse.getResult()).thenReturn(Result.ALLOW);
            when(f.base.interaction.useItemInHand()).thenReturn(itemUse);
            when(f.base.fire.getType()).thenReturn(Material.AIR);
            listener.onWorldGuardCartUseBlock(f.base.blockUse);
            when(f.base.fire.getType()).thenReturn(Material.FIRE);
            when(f.delegate.getExplicitResult()).thenReturn(Result.ALLOW);
            f.attempt();
            listener.onCartFlintPlacement(f.place);
            verify(f.delegate, never()).setAllowed(true);
            verify(journal).trackCartFire(any(), any(), org.mockito.ArgumentMatchers.anyLong());
        }
    }

    @Test void anAdditionalDelegateFlagCanVetoBeforeTheGrantOrBeforeTheFinalAdmission() {
        var f = new FirePlacement();
        var journal = f.installFireJournal(true);
        var flags = new java.util.ArrayList<com.sk89q.worldguard.protection.flags.StateFlag>();
        var veto = com.sk89q.worldguard.protection.flags.Flags.INTERACT;
        when(f.delegate.getRelevantFlags()).thenReturn(flags);
        when(f.base.cart.worldGuard.cartFlintDelegateFlagsDenied(
                f.base.cart.location, f.base.player, List.of(veto))).thenReturn(true);
        flags.add(veto);
        f.attempt();
        f.base.cart.listener.onCartFlintPlacement(f.place);
        verify(f.delegate, never()).setAllowed(true);
        flags.clear();
        f.attempt();
        verify(f.delegate).setAllowed(true);
        flags.add(veto);
        f.base.cart.listener.onCartFlintPlacement(f.place);
        verify(f.place).setCancelled(true);
        verify(journal, never()).trackCartFire(any(), any(), org.mockito.ArgumentMatchers.anyLong());
    }

    @Test void vetoedClickCannotLendSupportAuthorityToAnIndependentLaterFlame() {
        var f = new FirePlacement();
        var journal = f.installFireJournal(true);
        var listener = f.base.cart.listener;
        when(f.base.blockUse.getBlocks()).thenReturn(List.of(f.base.clicked));
        when(f.base.blockUse.getExplicitResult()).thenReturn(Result.DEFAULT);
        when(f.base.blockUse.getResult()).thenReturn(Result.ALLOW);
        when(f.base.interaction.useItemInHand()).thenReturn(Result.DEFAULT);
        when(f.base.fire.getType()).thenReturn(Material.AIR);
        listener.onWorldGuardCartUseBlock(f.base.blockUse);
        when(f.base.interaction.useItemInHand()).thenReturn(Result.DENY);
        var click = mock(org.bukkit.event.player.PlayerInteractEvent.class);
        when(click.getPlayer()).thenReturn(f.base.player);
        listener.beginCartFlintClick(click);
        when(f.base.fire.getType()).thenReturn(Material.FIRE);
        when(f.delegate.getExplicitResult()).thenReturn(Result.ALLOW);
        f.attempt();
        listener.onCartFlintPlacement(f.place);
        verify(journal, never()).trackCartFire(any(), any(), org.mockito.ArgumentMatchers.anyLong());
        verify(f.place, never()).setCancelled(true);
    }

    @Test void flintPlacementMustBeRealFireInAirWithFlintAndAnAdjacentSafeSupport() {
        var f = new FirePlacement();
        for (Material type : List.of(Material.FIRE_CHARGE, Material.TNT, Material.LAVA_BUCKET, Material.AIR)) {
            when(f.item.getType()).thenReturn(type);
            f.attempt();
        }
        when(f.item.getType()).thenReturn(Material.FLINT_AND_STEEL);
        for (Material type : List.of(Material.TNT, Material.OBSIDIAN, Material.CHEST, Material.OAK_DOOR)) {
            when(f.base.clicked.getType()).thenReturn(type);
            f.attempt();
        }
        when(f.base.clicked.getType()).thenReturn(Material.STONE);
        when(f.base.clicked.getY()).thenReturn(62);
        f.attempt();
        when(f.base.clicked.getY()).thenReturn(63);
        when(f.prior.getType()).thenReturn(Material.SHORT_GRASS);
        f.attempt();
        when(f.prior.getType()).thenReturn(Material.AIR);
        when(f.delegate.getBlocks()).thenReturn(List.of(f.base.fire, f.base.clicked));
        f.attempt();
        when(f.delegate.getBlocks()).thenReturn(List.of(f.base.clicked));
        f.attempt();
        when(f.delegate.getBlocks()).thenReturn(List.of(f.base.fire));
        for (Material type : List.of(Material.NETHER_PORTAL, Material.TNT, Material.STONE, Material.SOUL_FIRE)) {
            when(f.delegate.getEffectiveMaterial()).thenReturn(type);
            f.attempt();
            when(f.base.fire.getType()).thenReturn(type);
            f.attempt();
            when(f.base.fire.getType()).thenReturn(Material.FIRE);
        }
        verify(f.delegate, never()).setAllowed(true);
    }

    @Test void flintPlacementDeniesAnyOtherKitOrUnresolvedOrProtectedLocation() {
        var f = new FirePlacement();
        var rotations = f.base.cart.runtime.rotations();
        var active = rotations.active();
        for (var type : SelectionSourceType.values()) {
            for (String id : List.of("cart", "smp", "mace", "other")) {
                if (type == SelectionSourceType.KIT && id.equals("cart")) continue;
                when(rotations.activeSelection()).thenReturn(new ActiveSelection(type, id, active, true));
                f.attempt();
            }
        }
        when(rotations.activeSelection()).thenReturn(new ActiveSelection(SelectionSourceType.KIT, "cart", active, false));
        for (var point : List.of(f.base.cart.location, f.actor, f.support)) {
            when(f.base.cart.runtime.appliesAt(point)).thenReturn(false);
            f.attempt();
            when(f.base.cart.runtime.appliesAt(point)).thenReturn(true);
            when(f.base.cart.worldGuard.cartFireInterior(point, "warzone")).thenReturn(false);
            f.attempt();
            when(f.base.cart.worldGuard.cartFireInterior(point, "warzone")).thenReturn(true);
        }
        when(rotations.active()).thenReturn(new WarzoneConfig.ActiveSet(
                List.of(), "None", "None", Set.of(), Map.of()));
        f.attempt();
        verify(f.delegate, never()).setAllowed(true);
    }

    private final class FirePlacement {
        final FlintHarness base = new FlintHarness();
        final BlockPlaceEvent place = mock(BlockPlaceEvent.class);
        final com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent delegate =
                mock(com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent.class);
        final org.bukkit.block.BlockState prior = mock(org.bukkit.block.BlockState.class);
        final org.bukkit.inventory.ItemStack item = mock(org.bukkit.inventory.ItemStack.class);
        final Location actor = mock(Location.class);
        final Location support = mock(Location.class);
        FirePlacement() {
            var world = mock(org.bukkit.World.class);
            var rotations = base.cart.runtime.rotations();
            var config = mock(WarzoneConfig.class);
            when(config.region()).thenReturn(new WarzoneConfig.Region("world", "warzone", List.of()));
            when(base.cart.runtime.config()).thenReturn(config);
            var active = rotations.active();
            when(rotations.activeSelection()).thenReturn(new ActiveSelection(SelectionSourceType.KIT, "cart", active, false));
            when(base.clicked.getLocation()).thenReturn(support);
            when(base.player.getLocation()).thenReturn(actor);
            when(base.cart.runtime.appliesAt(actor)).thenReturn(true);
            when(base.cart.runtime.appliesAt(support)).thenReturn(true);
            for (var point : List.of(base.cart.location, actor, support))
                when(base.cart.worldGuard.cartFireInterior(point, "warzone")).thenReturn(true);
            when(base.fire.getType()).thenReturn(Material.FIRE);
            when(base.fire.getWorld()).thenReturn(world);
            when(base.clicked.getWorld()).thenReturn(world);
            when(base.fire.getY()).thenReturn(64);
            when(base.clicked.getY()).thenReturn(63);
            when(prior.getType()).thenReturn(Material.AIR);
            when(item.getType()).thenReturn(Material.FLINT_AND_STEEL);
            when(place.getBlockPlaced()).thenReturn(base.fire);
            when(place.getBlockReplacedState()).thenReturn(prior);
            when(place.getBlockAgainst()).thenReturn(base.clicked);
            when(place.getItemInHand()).thenReturn(item);
            when(place.getPlayer()).thenReturn(base.player);
            when(place.canBuild()).thenReturn(true);
            when(delegate.getOriginalEvent()).thenReturn(place);
            when(delegate.getBlocks()).thenReturn(List.of(base.fire));
            when(delegate.getEffectiveMaterial()).thenReturn(Material.FIRE);
            when(delegate.getExplicitResult()).thenReturn(Result.DEFAULT);
        }
        void attempt() { base.cart.listener.onWorldGuardCartBlockPlace(delegate); }

        TemporaryBlockAdmissionJournal installFireJournal(boolean accepts) {
            var service = mock(TemporaryBlockService.class);
            var journal = mock(TemporaryBlockAdmissionJournal.class);
            when(base.cart.pluginRuntime.temporaryBlocks()).thenReturn(service);
            when(base.cart.pluginRuntime.temporaryAdmissions()).thenReturn(journal);
            when(journal.trackCartFire(any(), any(), org.mockito.ArgumentMatchers.anyLong())).thenReturn(accepts);
            return journal;
        }
    }

    private final class FlintHarness {
        final CartHarness cart = cartHarness();
        final Player player = mock(Player.class);
        final Block clicked = mock(Block.class);
        final Block fire = mock(Block.class);
        final org.bukkit.event.player.PlayerInteractEvent interaction =
                mock(org.bukkit.event.player.PlayerInteractEvent.class);
        final com.sk89q.worldguard.bukkit.event.block.UseBlockEvent blockUse =
                mock(com.sk89q.worldguard.bukkit.event.block.UseBlockEvent.class);
        final com.sk89q.worldguard.bukkit.event.inventory.UseItemEvent itemUse =
                mock(com.sk89q.worldguard.bukkit.event.inventory.UseItemEvent.class);

        FlintHarness() {
            org.mockito.Mockito.doAnswer(invocation -> {
                Material material = invocation.getArgument(0);
                return material == Material.CHEST || material == Material.OAK_DOOR;
            }).when(cart.listener).isInteractableMaterial(any(Material.class));
            var item = mock(org.bukkit.inventory.ItemStack.class);
            when(item.getType()).thenReturn(Material.FLINT_AND_STEEL);
            when(interaction.getItem()).thenReturn(item);
            when(interaction.getPlayer()).thenReturn(player);
            when(interaction.getClickedBlock()).thenReturn(clicked);
            when(interaction.getAction()).thenReturn(org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK);
            when(interaction.getBlockFace()).thenReturn(org.bukkit.block.BlockFace.UP);
            when(clicked.getRelative(org.bukkit.block.BlockFace.UP)).thenReturn(fire);
            when(clicked.getLocation()).thenReturn(cart.location);
            when(clicked.getType()).thenReturn(Material.STONE);
            when(fire.getLocation()).thenReturn(cart.location);
            when(player.getLocation()).thenReturn(cart.location);
            when(blockUse.getOriginalEvent()).thenReturn(interaction);
            when(itemUse.getOriginalEvent()).thenReturn(interaction);
        }
    }

    @Test void windChargeVariantsBypassMaceGuardExplosivesFlag() {
        assertTrue(ExplosiveControlListener.isWindCharge(EntityType.WIND_CHARGE));
        assertTrue(ExplosiveControlListener.isWindCharge(EntityType.BREEZE_WIND_CHARGE));
    }

    @Test void ordinaryExplosivesRemainControlled() {
        assertFalse(ExplosiveControlListener.isWindCharge(EntityType.TNT));
        assertFalse(ExplosiveControlListener.isWindCharge(EntityType.TNT_MINECART));
        assertFalse(ExplosiveControlListener.isWindCharge(EntityType.END_CRYSTAL));
        assertFalse(ExplosiveControlListener.isWindCharge(EntityType.CREEPER));
    }

    @Test void cartModifierAllowsOnlyTheFourVanillaRailBlocks() {
        assertTrue(ExplosiveControlListener.isCartRail(Material.RAIL));
        assertTrue(ExplosiveControlListener.isCartRail(Material.POWERED_RAIL));
        assertTrue(ExplosiveControlListener.isCartRail(Material.DETECTOR_RAIL));
        assertTrue(ExplosiveControlListener.isCartRail(Material.ACTIVATOR_RAIL));
        assertFalse(ExplosiveControlListener.isCartRail(Material.MINECART));
        assertFalse(ExplosiveControlListener.isCartRail(Material.TNT));
        assertFalse(ExplosiveControlListener.isCartRail(Material.REDSTONE_WIRE));
    }

    @Test void arrowOriginAndShooterMustBothBeInsideForCartCombat() {
        CartHarness h = cartHarness();
        var vehicle = mock(org.bukkit.entity.Vehicle.class);
        var shot = mock(org.bukkit.entity.Arrow.class);
        var shooter = mock(Player.class);
        var outside = mock(org.bukkit.Location.class);
        when(h.module.appliesAt(outside)).thenReturn(false);
        var damage = mock(org.bukkit.event.vehicle.VehicleDamageEvent.class);
        var combustion = mock(org.bukkit.event.entity.EntityCombustByEntityEvent.class);
        when(vehicle.getType()).thenReturn(EntityType.TNT_MINECART);
        when(vehicle.getLocation()).thenReturn(h.location);
        when(shot.getShooter()).thenReturn(shooter);
        when(damage.getVehicle()).thenReturn(vehicle);
        when(damage.getAttacker()).thenReturn(shot);
        when(combustion.getEntity()).thenReturn(vehicle);
        when(combustion.getCombuster()).thenReturn(shot);
        when(shooter.getLocation()).thenReturn(h.location);
        when(shot.getOrigin()).thenReturn(h.location);
        h.listener.onCartBoundaryDamage(damage);
        verify(damage, never()).setCancelled(true);
        when(shot.getOrigin()).thenReturn(outside);
        h.listener.onCartBoundaryDamage(damage);
        verify(damage).setCancelled(true);
        when(shot.getOrigin()).thenReturn(h.location);
        when(shooter.getLocation()).thenReturn(outside);
        h.listener.onCartBoundaryCombustion(combustion);
        verify(combustion).setCancelled(true);
    }

    @Test void worldGuardRailGrantPreAllowsOnlyItsDelegateDecision() {
        CartHarness harness = cartHarness();
        Block placed = mock(Block.class);
        Player player = mock(Player.class);
        BlockPlaceEvent original = mock(BlockPlaceEvent.class);
        com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent delegate =
                mock(com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent.class);
        when(placed.getType()).thenReturn(Material.RAIL);
        when(placed.getLocation()).thenReturn(harness.location);
        when(original.getBlockPlaced()).thenReturn(placed);
        when(original.getPlayer()).thenReturn(player);
        when(original.isCancelled()).thenReturn(false);
        when(delegate.getOriginalEvent()).thenReturn(original);
        when(player.getLocation()).thenReturn(harness.location);
        when(harness.worldGuard.blockPlaceAllowed(harness.location, player)).thenReturn(false);

        harness.listener.onWorldGuardCartBlockPlace(delegate);

        verify(delegate).setAllowed(true);
        verify(original, never()).setCancelled(false);
    }

    @Test void preCancelledRailPlacementIsNeverReopened() {
        CartHarness harness = cartHarness();
        Block placed = mock(Block.class);
        Player player = mock(Player.class);
        BlockPlaceEvent original = mock(BlockPlaceEvent.class);
        com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent delegate =
                mock(com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent.class);
        when(placed.getType()).thenReturn(Material.RAIL);
        when(placed.getLocation()).thenReturn(harness.location);
        when(original.getBlockPlaced()).thenReturn(placed);
        when(original.getPlayer()).thenReturn(player);
        when(original.isCancelled()).thenReturn(true);
        when(delegate.getOriginalEvent()).thenReturn(original);

        harness.listener.onWorldGuardCartBlockPlace(delegate);

        verify(delegate, never()).setAllowed(true);
        verify(original, never()).setCancelled(false);
    }

    @Test void worldGuardGlobalTntCancellationIsReopenedForActiveOwnedCart() {
        CartHarness harness = cartHarness();
        Entity cart = mock(Entity.class);
        ExplosionPrimeEvent event = mock(ExplosionPrimeEvent.class);
        when(cart.getType()).thenReturn(EntityType.TNT_MINECART);
        when(cart.getLocation()).thenReturn(harness.location);
        when(cart.getUniqueId()).thenReturn(UUID.randomUUID());
        when(event.getEntity()).thenReturn(cart);
        // NORMAL observes an originally-clear event; HIGH observes WorldGuard's cancellation.
        when(event.isCancelled()).thenReturn(false, true);
        when(harness.worldGuard.tntExplosionsGloballyBlocked(harness.location)).thenReturn(true);

        harness.listener.onCartPrimeBeforeWorldGuard(event);
        harness.listener.onCartPrimeWorldGuardBypass(event);

        verify(event).setCancelled(false);
        verify(event, never()).setCancelled(true);
    }

    @Test void cancellationAlreadyPresentBeforeWorldGuardIsNeverReopened() {
        CartHarness harness = cartHarness();
        Entity cart = mock(Entity.class);
        ExplosionPrimeEvent event = mock(ExplosionPrimeEvent.class);
        when(cart.getType()).thenReturn(EntityType.TNT_MINECART);
        when(cart.getLocation()).thenReturn(harness.location);
        when(cart.getUniqueId()).thenReturn(UUID.randomUUID());
        when(event.getEntity()).thenReturn(cart);
        when(event.isCancelled()).thenReturn(true);
        when(harness.worldGuard.tntExplosionsGloballyBlocked(harness.location)).thenReturn(true);

        harness.listener.onCartPrimeBeforeWorldGuard(event);
        harness.listener.onCartPrimeWorldGuardBypass(event);

        verify(event, never()).setCancelled(false);
        verify(event, never()).setCancelled(true);
    }

    @Test void preCancelledCartExplosionRemainsCancelledAndDoesNotRewriteBlocks() {
        CartHarness harness = cartHarness();
        Entity cart = mock(Entity.class);
        EntityExplodeEvent event = mock(EntityExplodeEvent.class);
        when(cart.getType()).thenReturn(EntityType.TNT_MINECART);
        when(cart.getLocation()).thenReturn(harness.location);
        when(cart.getUniqueId()).thenReturn(UUID.randomUUID());
        when(event.getEntity()).thenReturn(cart);
        when(event.getLocation()).thenReturn(harness.location);
        when(event.isCancelled()).thenReturn(true);

        harness.listener.onEntityExplosion(event);

        verify(event, never()).setCancelled(false);
        verify(event, never()).blockList();
    }

    @Test void allowedCartExplosionClearsBlocksBeforeAndAfterWorldGuard() {
        CartHarness harness = cartHarness();
        Entity cart = mock(Entity.class);
        EntityExplodeEvent event = mock(EntityExplodeEvent.class);
        java.util.List<Block> blocks = new java.util.ArrayList<>();
        blocks.add(mock(Block.class));
        when(cart.getType()).thenReturn(EntityType.TNT_MINECART);
        when(cart.getLocation()).thenReturn(harness.location);
        when(cart.getUniqueId()).thenReturn(UUID.randomUUID());
        when(event.getEntity()).thenReturn(cart);
        when(event.getLocation()).thenReturn(harness.location);
        when(event.isCancelled()).thenReturn(false);
        when(event.blockList()).thenReturn(blocks);

        harness.listener.onCartExplosionPrepare(event);
        assertTrue(blocks.isEmpty());
        harness.listener.onEntityExplosion(event);

        assertTrue(blocks.isEmpty());
        verify(event, never()).setCancelled(false);
        verify(event, never()).setCancelled(true);
    }

    @Test void ownedCartExplosionDamageCannotCrossOutOfWarzone() {
        CartHarness harness = cartHarness();
        Entity cart = mock(Entity.class);
        Entity victim = mock(Entity.class);
        DamageSource source = mock(DamageSource.class);
        EntityDamageEvent event = mock(EntityDamageEvent.class);
        Location outside = mock(Location.class);
        when(cart.getType()).thenReturn(EntityType.TNT_MINECART);
        when(cart.getLocation()).thenReturn(harness.location);
        when(source.getDirectEntity()).thenReturn(cart);
        when(event.getDamageSource()).thenReturn(source);
        when(event.getCause()).thenReturn(EntityDamageEvent.DamageCause.ENTITY_EXPLOSION);
        when(event.getEntity()).thenReturn(victim);
        when(victim.getLocation()).thenReturn(outside);
        when(harness.runtime.appliesAt(outside)).thenReturn(false);

        harness.listener.onExplosionDamage(event);

        verify(event).setCancelled(true);
    }

    @Test void ownedCartExplosionDamageRemainsAllowedInsideWarzone() {
        CartHarness harness = cartHarness();
        Entity cart = mock(Entity.class);
        Entity victim = mock(Entity.class);
        DamageSource source = mock(DamageSource.class);
        EntityDamageEvent event = mock(EntityDamageEvent.class);
        when(cart.getType()).thenReturn(EntityType.TNT_MINECART);
        when(cart.getLocation()).thenReturn(harness.location);
        when(source.getDirectEntity()).thenReturn(cart);
        when(event.getDamageSource()).thenReturn(source);
        when(event.getCause()).thenReturn(EntityDamageEvent.DamageCause.ENTITY_EXPLOSION);
        when(event.getEntity()).thenReturn(victim);
        when(victim.getLocation()).thenReturn(harness.location);

        harness.listener.onExplosionDamage(event);

        verify(event, never()).setCancelled(true);
    }

    @Test void worldGuardArrowGrantIncludesSelfDamageInsideWarzone() {
        CartHarness harness = cartHarness();
        Player shooter = mock(Player.class);
        Arrow arrow = mock(Arrow.class);
        EntityDamageByEntityEvent original = mock(EntityDamageByEntityEvent.class);
        com.sk89q.worldguard.bukkit.event.entity.DamageEntityEvent delegate =
                mock(com.sk89q.worldguard.bukkit.event.entity.DamageEntityEvent.class);
        when(arrow.getShooter()).thenReturn(shooter);
        when(original.getDamager()).thenReturn(arrow);
        when(original.getEntity()).thenReturn(shooter);
        when(original.isCancelled()).thenReturn(false);
        when(delegate.getOriginalEvent()).thenReturn(original);
        when(delegate.getEntity()).thenReturn(shooter);
        when(delegate.getTarget()).thenReturn(harness.location);
        when(shooter.getLocation()).thenReturn(harness.location);

        harness.listener.onWorldGuardWarzoneArrowDamage(delegate);

        verify(delegate).setAllowed(true);
    }

    @Test void worldGuardArrowGrantDoesNotReachOutsideWarzone() {
        CartHarness harness = cartHarness();
        Player shooter = mock(Player.class);
        Player target = mock(Player.class);
        Arrow arrow = mock(Arrow.class);
        Location outside = mock(Location.class);
        EntityDamageByEntityEvent original = mock(EntityDamageByEntityEvent.class);
        com.sk89q.worldguard.bukkit.event.entity.DamageEntityEvent delegate =
                mock(com.sk89q.worldguard.bukkit.event.entity.DamageEntityEvent.class);
        when(arrow.getShooter()).thenReturn(shooter);
        when(original.getDamager()).thenReturn(arrow);
        when(original.getEntity()).thenReturn(target);
        when(original.isCancelled()).thenReturn(false);
        when(delegate.getOriginalEvent()).thenReturn(original);
        when(delegate.getEntity()).thenReturn(target);
        when(delegate.getTarget()).thenReturn(outside);
        when(shooter.getLocation()).thenReturn(harness.location);
        when(harness.runtime.appliesAt(outside)).thenReturn(false);
        when(harness.module.appliesAt(outside)).thenReturn(false);

        harness.listener.onWorldGuardWarzoneArrowDamage(delegate);

        verify(delegate, never()).setAllowed(true);
    }

    @Test void windBurstClassificationRequiresMaceAndEnchant() {
        assertTrue(ExplosiveControlListener.isWindBurstMace(Material.MACE, true));
        assertFalse(ExplosiveControlListener.isWindBurstMace(Material.MACE, false));
        assertFalse(ExplosiveControlListener.isWindBurstMace(Material.DIAMOND_SWORD, true));
    }

    @Test
    void windBurstPrimeIsNotCancelledByExplosivesDeny() {
        MaceGuardPlugin plugin = mock(MaceGuardPlugin.class);
        WorldGuardQueryService worldGuard = mock(WorldGuardQueryService.class);
        ExplosiveControlListener listener = new ExplosiveControlListener(plugin, worldGuard, entity -> true);
        Player player = mock(Player.class);
        ExplosionPrimeEvent event = mock(ExplosionPrimeEvent.class);
        when(event.getEntity()).thenReturn(player);
        when(event.getEntityType()).thenReturn(EntityType.PLAYER);

        listener.onPrime(event);

        verify(event, never()).setCancelled(true);
        verify(worldGuard, never()).explosivesDenied(any(Location.class), isNull());
    }

    @Test
    void nonWindBurstPlayerExplosionStillRespectsExplosivesDeny() {
        MaceGuardPlugin plugin = mock(MaceGuardPlugin.class);
        WorldGuardQueryService worldGuard = mock(WorldGuardQueryService.class);
        ExplosiveControlListener listener = new ExplosiveControlListener(plugin, worldGuard, entity -> false);
        Player player = mock(Player.class);
        Location location = mock(Location.class);
        ExplosionPrimeEvent event = mock(ExplosionPrimeEvent.class);
        when(event.getEntity()).thenReturn(player);
        when(event.getEntityType()).thenReturn(EntityType.PLAYER);
        when(player.getLocation()).thenReturn(location);
        when(plugin.isFeatureEnabled()).thenReturn(true);
        when(worldGuard.explosivesDenied(location, null)).thenReturn(true);

        listener.onPrime(event);

        verify(event).setCancelled(true);
    }

    private CartHarness cartHarness() {
        MaceGuardPlugin plugin = mock(MaceGuardPlugin.class);
        WorldGuardQueryService worldGuard = mock(WorldGuardQueryService.class);
        PluginRuntime pluginRuntime = mock(PluginRuntime.class);
        WarzoneModule module = mock(WarzoneModule.class);
        WarzoneRuntime runtime = mock(WarzoneRuntime.class);
        RotationManager rotations = mock(RotationManager.class);
        Location location = mock(Location.class);
        WarzoneConfig.ActiveSet active = new WarzoneConfig.ActiveSet(
                java.util.List.of("carts"), "Carts", "Carts",
                Set.of(WarzoneConfig.Effect.CARTS), Map.of());

        when(plugin.isFeatureEnabled()).thenReturn(true);
        when(plugin.runtime()).thenReturn(pluginRuntime);
        var server = mock(org.bukkit.Server.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.getScheduler()).thenReturn(mock(org.bukkit.scheduler.BukkitScheduler.class));
        when(pluginRuntime.warzone()).thenReturn(module);
        when(module.runtime()).thenReturn(runtime);
        when(module.appliesAt(any(Location.class))).thenReturn(true);
        when(runtime.appliesAt(location)).thenReturn(true);
        when(runtime.rotations()).thenReturn(rotations);
        when(runtime.rulesAt(org.mockito.ArgumentMatchers.any())).thenAnswer(call -> rotations.active());
        when(runtime.selectionAt(org.mockito.ArgumentMatchers.any())).thenAnswer(call -> rotations.activeSelection());
        when(rotations.active()).thenReturn(active);

        return new CartHarness(org.mockito.Mockito.spy(new ExplosiveControlListener(plugin, worldGuard, entity -> false)),
                worldGuard, runtime, module, location, pluginRuntime);
    }

    private record CartHarness(ExplosiveControlListener listener,
                               WorldGuardQueryService worldGuard,
                               WarzoneRuntime runtime, WarzoneModule module, Location location,
                               PluginRuntime pluginRuntime) { }
}
