package com.lincoln.maceguard.explosive;

import com.lincoln.maceguard.MaceGuardPlugin;
import com.lincoln.maceguard.temporary.TemporaryBlock;
import com.lincoln.maceguard.temporary.TemporaryBlockAdmissionJournal;
import com.lincoln.maceguard.temporary.TemporaryBlockService;
import com.lincoln.maceguard.warzone.rotation.SelectionSourceType;
import com.lincoln.maceguard.warzone.runtime.WarzoneModule;
import com.lincoln.maceguard.warzone.runtime.WarzoneRuntime;
import com.lincoln.maceguard.worldguard.WorldGuardQueryService;
import com.sk89q.worldguard.bukkit.event.DelegateEvent;
import com.sk89q.worldguard.bukkit.event.block.UseBlockEvent;
import com.sk89q.worldguard.protection.flags.StateFlag;
import io.papermc.paper.event.entity.EntityInsideBlockEvent;
import org.bukkit.ExplosionResult;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.Event.Result;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.vehicle.VehicleCreateEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.time.Duration;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/** Enforces explosive controls and the narrowly-scoped Warzone carts grant. */
public final class ExplosiveControlListener implements Listener {
    static final long CART_FIRE_LIFETIME_MILLIS = 30_000L;
    private static final Set<Material> CART_RAILS = EnumSet.of(
            Material.RAIL,
            Material.POWERED_RAIL,
            Material.DETECTOR_RAIL,
            Material.ACTIVATOR_RAIL);

    private final MaceGuardPlugin plugin;
    private final WorldGuardQueryService worldGuard;
    private final Predicate<Entity> windBurstSource;
    private final WarzoneModule warzone;
    private final TemporaryBlockService temporary;
    private final TemporaryBlockAdmissionJournal admissions;
    private final CartArtifactGenerationStore cartGenerations;
    private final NamespacedKey cartGenerationKey;
    private final NamespacedKey cartExpiryKey;
    private final Map<UUID, Long> loadedCartDeadlines = new HashMap<>();
    private final Set<UUID> cartPrimeClearBeforeWorldGuard = new HashSet<>();
    private final Set<UUID> cartExplosionClearBeforeWorldGuard = new HashSet<>();
    private final Map<BlockPlaceEvent, List<StateFlag>> cartFlintGrants = new WeakHashMap<>();
    private final Map<UUID, EarlyFlintGrant> cartFlintSupportGrants = new HashMap<>();
    private final Map<UUID, EarlyFlintGrant> cartFlintIgnitionGrants = new HashMap<>();
    private boolean lifecycleActive;
    private boolean generationFenceReady;

    /** Production constructor. Shared runtime services are resolved lazily after atomic startup. */
    public ExplosiveControlListener(MaceGuardPlugin plugin, WorldGuardQueryService worldGuard) {
        this(plugin, worldGuard, ExplosiveControlListener::isWindBurstSource, null, null, null,
                new CartArtifactGenerationStore(plugin.getDataFolder().toPath().resolve("state")
                        .resolve("warzone-cart-generation.txt"), plugin.getLogger()),
                new NamespacedKey(plugin, "warzone-cart-generation"));
        scheduleLifecycleActivation();
    }

    public ExplosiveControlListener(MaceGuardPlugin plugin, WorldGuardQueryService worldGuard,
                                    WarzoneModule warzone, TemporaryBlockService temporary,
                                    TemporaryBlockAdmissionJournal admissions) {
        this(plugin, worldGuard, ExplosiveControlListener::isWindBurstSource, warzone, temporary,
                admissions,
                new CartArtifactGenerationStore(plugin.getDataFolder().toPath().resolve("state")
                        .resolve("warzone-cart-generation.txt"), plugin.getLogger()),
                new NamespacedKey(plugin, "warzone-cart-generation"));
        scheduleLifecycleActivation();
    }

    /** Lightweight constructor retained for isolated unit tests of non-lifecycle behavior. */
    ExplosiveControlListener(MaceGuardPlugin plugin, WorldGuardQueryService worldGuard,
                             Predicate<Entity> windBurstSource) {
        this(plugin, worldGuard, windBurstSource, null, null, null, null, null);
    }

    ExplosiveControlListener(MaceGuardPlugin plugin, WorldGuardQueryService worldGuard,
                             Predicate<Entity> windBurstSource, WarzoneModule warzone,
                             TemporaryBlockService temporary,
                             TemporaryBlockAdmissionJournal admissions,
                             CartArtifactGenerationStore cartGenerations,
                             NamespacedKey cartGenerationKey) {
        this.plugin = plugin;
        this.worldGuard = worldGuard;
        this.windBurstSource = windBurstSource;
        this.warzone = warzone;
        this.temporary = temporary;
        this.admissions = admissions;
        this.cartGenerations = cartGenerations;
        this.cartGenerationKey = cartGenerationKey;
        this.cartExpiryKey = cartGenerationKey == null ? null
                : new NamespacedKey(cartGenerationKey.getNamespace(), "warzone-cart-expires-at");
    }

    private void scheduleLifecycleActivation() {
        plugin.getServer().getScheduler().runTask(plugin, this::activateIfAuthoritative);
    }

    /** A rejected reload candidate must never take ownership of the active module's cleanup task. */
    private void activateIfAuthoritative() {
        var current = plugin.runtime();
        if (current == null || !current.listeners().contains(this)) return;
        activateLifecycle();
    }

    /**
     * Called only after this listener's runtime becomes authoritative. It fences carts from any
     * retired runtime/restart, binds CARTS-removal cleanup, and clears stale loaded artifacts.
     */
    public void activateLifecycle() {
        if (lifecycleActive || cartGenerations == null) return;
        lifecycleActive = true;
        WarzoneModule module = warzoneModule();
        if (module != null) module.bindCartCleanup(this::onCartsEnded, this::expireLoadedCarts);
        generationFenceReady = cartGenerations.advance();
        cleanupLoadedTaggedCarts();
        clearTrackedRails(cartsEffectActive());
    }

    /**
     * WorldGuard represents region decisions as delegate events. Pre-allowing those delegates is
     * deliberately narrower than uncancelling the original Bukkit event: unrelated Bukkit
     * protection plugins retain their own cancellation authority.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onWorldGuardCartBlockPlace(
            com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent event) {
        if (event.getOriginalEvent() instanceof PlayerInteractEvent original) {
            // WorldGuard checks lighting candles/campfires as a block modification before ignition.
            if (cartFlintInteraction(original)
                    && isIgnitableDecoration(event.getEffectiveMaterial())) {
                event.setAllowed(true);
            }
            return;
        }
        if (event.getOriginalEvent() instanceof BlockPlaceEvent original) {
            if (original.isCancelled()) return;
            if (original.getBlockPlaced().getType() == Material.FIRE) {
                grantFinalCartFlint(event, original);
            } else {
                grantCartRailPlacement(event, original);
            }
            return;
        }
        if (event.getOriginalEvent() instanceof BlockIgniteEvent original) {
            grantCartIgnition(event, original);
        }
    }

    private void grantFinalCartFlint(com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent delegate,
                                    BlockPlaceEvent original) {
        if (original instanceof BlockMultiPlaceEvent) return;
        Block flame = original.getBlockPlaced();
        Player actor = original.getPlayer();
        if (actor == null) return;
        var supportGrant = cartFlintSupportGrants.remove(actor.getUniqueId());
        var ignitionGrant = cartFlintIgnitionGrants.remove(actor.getUniqueId());
        if (delegate.isCancelled() || delegate.getEffectiveMaterial() != Material.FIRE
                || delegate.getBlocks().size() != 1 || !flame.equals(delegate.getBlocks().getFirst())
                || worldGuard.cartFlintPlayerBypasses(flame.getLocation(), actor))
            return;
        boolean inheritedGrant = inheritedCartFlintGrant(supportGrant, original)
                || inheritedCartFlintGrant(ignitionGrant, original);
        if (inheritedFlintFlagVeto(supportGrant, original) || inheritedFlintFlagVeto(ignitionGrant, original)) {
            original.setCancelled(true);
            return;
        }
        if (!cartFlintPlacement(original)) {
            if (inheritedGrant) original.setCancelled(true);
            return;
        }
        boolean grantPlacement = needsCartFlintFireGrant(delegate, flame.getLocation(), actor);
        if (grantPlacement || inheritedGrant) cartFlintGrants.put(original, delegate.getRelevantFlags());
        if (grantPlacement) delegate.setAllowed(true);
    }

    private boolean needsCartFlintFireGrant(com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent delegate,
                                           Location location, Player actor) {
        if (delegate.getExplicitResult() != Result.DEFAULT) return false;
        var flags = delegate.getRelevantFlags();
        if (worldGuard.cartFlintDelegateFlagsDenied(location, actor, flags)) return false;
        if (worldGuard.cartFlintPlacementNativelyAllowed(location, actor, flags)) return false;
        // A third party's additional flag is not ours to bypass when normal fire was permitted.
        return flags.isEmpty() || !worldGuard.cartFlintPlacementNativelyAllowed(location, actor, List.of());
    }

    // Leaf fires a second WorldGuard placement delegate after a successful BlockIgniteEvent.
    // Authorize only the actual flint-produced fire cell, not generic block or item use.
    private boolean cartFlintPlacement(BlockPlaceEvent original) {
        Block target = original.getBlockPlaced();
        if (!original.canBuild() || original instanceof BlockMultiPlaceEvent || target.getType() != Material.FIRE
                || original.getItemInHand().getType() != Material.FLINT_AND_STEEL
                || original.getBlockReplacedState().getType() != Material.AIR) return false;
        Block support = original.getBlockAgainst();
        return safeCartFlintFireSupport(support) && adjacent(support, target)
                && cartFlintLocation(original.getPlayer(), support, target);
    }

    private boolean safeCartFlintFireSupport(Block support) {
        var type = support.getType();
        return type != Material.TNT && type != Material.OBSIDIAN
                && !isIgnitableDecoration(type) && !isInteractableMaterial(type);
    }

    private boolean cartFlintLocation(Player player, Block support, Block target) {
        if (!cartModifierActive(target.getLocation())) return false;
        WarzoneRuntime active = warzoneRuntime();
        if (active == null) return false;
        var selection = active.selectionAt(target.getLocation());
        if (selection == null || selection.sourceType() != SelectionSourceType.KIT
                || !"cart".equals(selection.sourceId()) || !selection.activeSet().cartsAllowed()) return false;
        String id = active.config().region().id();
        Location actor = player.getLocation();
        return active.appliesAt(actor) && cartModifierActive(actor)
                && (support == null || active.appliesAt(support.getLocation())
                        && worldGuard.cartFireInterior(support.getLocation(), id))
                && worldGuard.cartFireInterior(actor, id)
                && worldGuard.cartFireInterior(target.getLocation(), id);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCartFlintPlacement(BlockPlaceEvent original) {
        var flags = cartFlintGrants.remove(original);
        if (flags == null || original.isCancelled()) return;
        if (worldGuard.cartFlintPlayerBypasses(original.getBlockPlaced().getLocation(), original.getPlayer()))
            return;
        if (worldGuard.cartFlintDelegateFlagsDenied(
                original.getBlockPlaced().getLocation(), original.getPlayer(), flags)) {
            original.setCancelled(true);
            return;
        }
        try {
            TemporaryBlockService service = temporaryBlocks();
            TemporaryBlockAdmissionJournal journal = admissionJournal();
            if (service != null && journal != null && cartFlintPlacement(original)) {
                Block flame = original.getBlockPlaced();
                service.retireStaleCartFire(flame, original.getBlockReplacedState().getType());
                if (journal.trackCartFire(service, flame,
                        System.currentTimeMillis() + CART_FIRE_LIFETIME_MILLIS)) return;
            }
        } catch (RuntimeException failure) {
            original.setCancelled(true);
            throw failure;
        }
        // No durable receipt means no accepted flame. Bukkit rolls the tentative block back.
        original.setCancelled(true);
    }

    private static boolean adjacent(Block a, Block b) {
        return a.getWorld() == b.getWorld()
                && Math.abs(a.getX() - b.getX()) + Math.abs(a.getY() - b.getY())
                + Math.abs(a.getZ() - b.getZ()) == 1;
    }

    private void grantCartRailPlacement(com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent event,
                                        BlockPlaceEvent original) {
        if (original.isCancelled()) return;
        Location location = original.getBlockPlaced().getLocation();
        if (isCartRail(original.getBlockPlaced().getType()) && cartModifierActive(location)
                && cartAppliesTo(original.getPlayer(), location)
                && !worldGuard.blockPlaceAllowed(location, original.getPlayer())) event.setAllowed(true);
    }

    private void grantCartIgnition(com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent event,
                                   BlockIgniteEvent original) {
            if (original.isCancelled()
                    || original.getCause() != BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL
                    || original.getPlayer() == null) return;
        Block flame = original.getBlock();
        Location location = flame.getLocation();
        Player player = original.getPlayer();
        if (!cartModifierActive(location) || !cartAppliesTo(player, location)
                || !needsCartFlintFireGrant(event, location, player)) return;
        if (flame.getType() == Material.AIR && cartFlintLocation(player, null, flame))
            rememberCartFlintGrant(cartFlintIgnitionGrants, player, flame, null, event);
        event.setAllowed(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onWorldGuardCartBlockBreak(
            com.sk89q.worldguard.bukkit.event.block.BreakBlockEvent event) {
        if (!(event.getOriginalEvent() instanceof BlockBreakEvent original)) return;
        if (!isCartRail(original.getBlock().getType())) return;
        if (isTrackedCartRail(original.getBlock())) event.setAllowed(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onWorldGuardCartUseBlock(
            com.sk89q.worldguard.bukkit.event.block.UseBlockEvent event) {
        if (event.getOriginalEvent() instanceof PlayerInteractEvent original)
            preAllowWorldGuardCartInteraction(event, original);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onWorldGuardCartUseItem(
            com.sk89q.worldguard.bukkit.event.inventory.UseItemEvent event) {
        if (event.getOriginalEvent() instanceof PlayerInteractEvent original)
            preAllowWorldGuardCartInteraction(event, original);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onWorldGuardCartSpawn(
            com.sk89q.worldguard.bukkit.event.entity.SpawnEntityEvent event) {
        if (event.getEffectiveType() != EntityType.TNT_MINECART) return;
        Player player = cartPlacementPlayer(event);
        if (player == null || !cartModifierActive(event.getTarget())
                || !cartAppliesTo(player, event.getTarget()) || !cartPlacementReady()) return;
        if (!worldGuard.vehiclePlaceAllowed(event.getTarget(), player)) event.setAllowed(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onWorldGuardCartUseEntity(
            com.sk89q.worldguard.bukkit.event.entity.UseEntityEvent event) {
        if (event.getEntity().getType() != EntityType.TNT_MINECART
                || !isCurrentCartArtifact(event.getEntity())
                || !(event.getOriginalEvent() instanceof PlayerInteractEntityEvent original)
                || original.isCancelled() || !cartModifierActive(event.getTarget())) return;
        EquipmentSlot hand = original.getHand();
        ItemStack item = hand == EquipmentSlot.HAND
                ? original.getPlayer().getInventory().getItemInMainHand()
                : original.getPlayer().getInventory().getItemInOffHand();
        if (item.getType() == Material.FLINT_AND_STEEL
                && cartAppliesTo(original.getPlayer(), event.getTarget())) {
            event.setAllowed(true);
        }
    }

    /**
     * WorldGuard routes entity combustion through DamageEntityEvent. Preserve Flame-arrow
     * combustion for players inside the effective Warzone, and for an owned TNT cart only while
     * WarzoneRotator's CARTS modifier is active. This grants only WorldGuard's delegate decision;
     * other Bukkit listeners can still cancel the original event.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onWorldGuardFlameArrowCombust(
            com.sk89q.worldguard.bukkit.event.entity.DamageEntityEvent event) {
        if (warzoneFlameArrowCombustAllowed(event)) event.setAllowed(true);
    }

    private boolean warzoneFlameArrowCombustAllowed(
            com.sk89q.worldguard.bukkit.event.entity.DamageEntityEvent event) {
        if (!(event.getOriginalEvent() instanceof EntityCombustByEntityEvent original)
                || original.isCancelled()) return false;
        Player shooter = flameArrowShooter(original.getCombuster());
        return shooter != null && warzoneAppliesTo(shooter, event.getTarget())
                && (event.getEntity() instanceof Player || cartModifierActive(shooter.getLocation()))
                && flameArrowTargetAllowed(event.getEntity(), event.getTarget());
    }

    private boolean flameArrowTargetAllowed(Entity target, Location location) {
        if (target instanceof Player) return true;
        return target.getType() == EntityType.TNT_MINECART
                && isCurrentCartArtifact(target) && cartModifierActive(location);
    }

    /** Paper does not reliably ignite arrows that pass through fire in protected regions. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onArrowInsideFire(EntityInsideBlockEvent event) {
        if (!(event.getEntity() instanceof Arrow arrow)) return;
        Material block = event.getBlock().getType();
        if (block != Material.FIRE && block != Material.SOUL_FIRE) return;
        if (arrow.getFireTicks() > 0 || !cartModifierActive(event.getBlock().getLocation())) return;
        arrow.setFireTicks(300);
    }

    /** WorldGuard's PvP delegate can reject an arrow hit before Bukkit damage listeners run. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onWorldGuardWarzoneArrowDamage(
            com.sk89q.worldguard.bukkit.event.entity.DamageEntityEvent event) {
        if (!(event.getOriginalEvent() instanceof EntityDamageByEntityEvent original)
                || original.isCancelled()
                || !(original.getDamager() instanceof Arrow arrow)
                || !(arrow.getShooter() instanceof Player shooter)
                || !(event.getEntity() instanceof Player target)
                || !warzoneAppliesTo(shooter, event.getTarget())) return;
        event.setAllowed(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onWorldGuardCartDamageEntity(
            com.sk89q.worldguard.bukkit.event.entity.DamageEntityEvent event) {
        if (!managedCartDamage(event)) return;
        VehicleDamageEvent original = (VehicleDamageEvent) event.getOriginalEvent();
        Player player = original.getAttacker() instanceof Player attacker
                ? attacker : flameArrowShooter(original.getAttacker());
        if (player == null || !cartAppliesTo(player, event.getTarget())) return;
        if (!worldGuard.vehicleDestroyAllowed(event.getTarget(), player)) event.setAllowed(true);
    }

    private boolean managedCartDamage(com.sk89q.worldguard.bukkit.event.entity.DamageEntityEvent event) {
        if (event.getEntity().getType() != EntityType.TNT_MINECART
                || !isCurrentCartArtifact(event.getEntity())
                || !(event.getOriginalEvent() instanceof VehicleDamageEvent original)
                || original.isCancelled()
                || !cartModifierActive(event.getTarget())) return false;
        return true;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onWorldGuardCartDestroyEntity(
            com.sk89q.worldguard.bukkit.event.entity.DestroyEntityEvent event) {
        if (event.getEntity().getType() != EntityType.TNT_MINECART
                || !isCurrentCartArtifact(event.getEntity())
                || !(event.getOriginalEvent() instanceof VehicleDestroyEvent original)
                || original.isCancelled()
                || !(original.getAttacker() instanceof Player player)
                || !cartModifierActive(event.getTarget())) return;
        if (!worldGuard.vehicleDestroyAllowed(event.getTarget(), player)) event.setAllowed(true);
    }

    private void preAllowWorldGuardCartInteraction(
            DelegateEvent delegate,
            PlayerInteractEvent original) {
        // Bukkit predicts block and item use separately. A noninteractive support block may
        // deny block use while still accepting the lighter item; never reopen item-use DENY.
        if (original.useItemInHand() == org.bukkit.event.Event.Result.DENY) return;
        ItemStack item = original.getItem();
        Block clicked = original.getClickedBlock();
        if (item == null || clicked == null) return;

        if (item.getType() == Material.TNT_MINECART && isCartRail(clicked.getType())
                && cartModifierActive(clicked.getLocation()) && cartPlacementReady()
                && cartAppliesTo(original.getPlayer(), clicked.getLocation())
                && !worldGuard.vehiclePlaceAllowed(clicked.getLocation(), original.getPlayer())) {
            delegate.setAllowed(true);
            return;
        }

        if (cartFlintInteraction(original)) {
            if (delegate instanceof UseBlockEvent use && use.getExplicitResult() == Result.DEFAULT
                    && original.useItemInHand() != Result.DENY
                    && use.getBlocks().size() == 1 && clicked.equals(use.getBlocks().getFirst())
                    && safeCartFlintFireSupport(clicked)) {
                Block flame = clicked.getRelative(original.getBlockFace());
                Player player = original.getPlayer();
                if (flame.getType() == Material.AIR && cartFlintLocation(player, clicked, flame)) {
                    var flags = use.getRelevantFlags();
                    if (worldGuard.cartFlintDelegateFlagsDenied(clicked.getLocation(), player, flags)) return;
                    if (!worldGuard.cartFlintSupportNativelyAllowed(clicked.getLocation(),
                            clicked.getType(), player, flags))
                        rememberCartFlintGrant(cartFlintSupportGrants, player, flame, clicked, use);
                }
            }
            delegate.setAllowed(true);
        }
    }

    // Bukkit emits these events synchronously during a click. Never carry a cancelled click's
    // authority into another click or another target, and expire unmatched receipts next tick.
    @EventHandler(priority = EventPriority.LOWEST)
    public void beginCartFlintClick(PlayerInteractEvent event) {
        if (cartFlintSupportGrants.isEmpty() && cartFlintIgnitionGrants.isEmpty()) return;
        var player = event.getPlayer().getUniqueId();
        cartFlintSupportGrants.computeIfPresent(player, (key, grant) ->
                grant.delegate().getOriginalEvent() == event ? grant : null);
        cartFlintIgnitionGrants.remove(player);
    }

    private void rememberCartFlintGrant(Map<UUID, EarlyFlintGrant> pending, Player player,
                                        Block flame, Block support, DelegateEvent delegate) {
        UUID id = player.getUniqueId();
        var grant = new EarlyFlintGrant(flame, support, delegate);
        pending.put(id, grant);
        plugin.getServer().getScheduler().runTask(plugin, () -> pending.remove(id, grant));
    }

    private static boolean inheritedCartFlintGrant(EarlyFlintGrant grant, BlockPlaceEvent placement) {
        if (grant == null || !grant.flame().equals(placement.getBlockPlaced())
                || (grant.support() != null && !grant.support().equals(placement.getBlockAgainst()))
                || grant.delegate().getResult() != Result.ALLOW) return false;
        return switch (grant.delegate().getOriginalEvent()) {
            case PlayerInteractEvent click -> click.getHand() == placement.getHand()
                    && click.useItemInHand() != Result.DENY;
            case BlockIgniteEvent ignite -> !ignite.isCancelled();
            default -> false;
        };
    }

    private boolean inheritedFlintFlagVeto(EarlyFlintGrant grant, BlockPlaceEvent placement) {
        if (!inheritedCartFlintGrant(grant, placement)) return false;
        Block permissionCell = grant.support() == null ? grant.flame() : grant.support();
        return worldGuard.cartFlintDelegateFlagsDenied(
                permissionCell.getLocation(), placement.getPlayer(), grant.delegate().getRelevantFlags());
    }

    private record EarlyFlintGrant(Block flame, Block support, DelegateEvent delegate) { }

    private boolean cartFlintInteraction(PlayerInteractEvent original) {
        if (!isFlintBlockUse(original)) return false;
        Block clicked = original.getClickedBlock();
        Material material = clicked.getType();
        // Holding a lighter must not grant chest/door access or ordinary TNT priming.
        if (material == Material.TNT
                || isInteractableMaterial(material) && !isIgnitableDecoration(material)) return false;
        Location fire = clicked.getRelative(original.getBlockFace()).getLocation();
        return cartModifierActive(clicked.getLocation()) && cartModifierActive(fire)
                && cartAppliesTo(original.getPlayer(), fire);
    }

    private boolean isFlintBlockUse(PlayerInteractEvent original) {
        if (original.useItemInHand() == org.bukkit.event.Event.Result.DENY
                || original.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK
                || original.getItem() == null
                || original.getItem().getType() != Material.FLINT_AND_STEEL
                || original.getClickedBlock() == null) return false;
        return true;
    }

    // Paper's material classification needs its live server registry; isolate it for routing tests.
    boolean isInteractableMaterial(Material material) {
        return material.isInteractable();
    }

    private static boolean isIgnitableDecoration(Material material) {
        return material != null && (material == Material.CAMPFIRE
                || material == Material.SOUL_CAMPFIRE || material.name().endsWith("CANDLE")
                || material.name().endsWith("CANDLE_CAKE"));
    }

    private static Player cartPlacementPlayer(
            com.sk89q.worldguard.bukkit.event.entity.SpawnEntityEvent event) {
        Player player = event.getCause().getFirstPlayer();
        if (player != null) return player;
        if (event.getOriginalEvent() instanceof EntityPlaceEvent original)
            return original.getPlayer();
        if (event.getOriginalEvent() instanceof PlayerInteractEvent original)
            return original.getPlayer();
        return null;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTntPlace(BlockPlaceEvent event) {
        if (event.getBlockPlaced().getType() == Material.TNT
                && denied(event.getBlockPlaced().getLocation(), event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    /** Rails granted by CARTS must be durably owned before the placement is allowed to remain. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCartRailPlace(BlockPlaceEvent event) {
        Block placed = event.getBlockPlaced();
        if (!isCartRail(placed.getType()) || !cartModifierActive(placed.getLocation())) return;
        TemporaryBlockService service = temporaryBlocks();
        if (service == null) return;
        String original = event.getBlockReplacedState().getBlockData().getAsString(true);
        TemporaryBlockAdmissionJournal journal = admissionJournal();
        long expiresAt = cartDeadline(placed.getLocation());
        boolean tracked = journal == null
                ? service.track(placed, original, expiresAt, true)
                : journal.track(service, placed, original, expiresAt, true);
        if (tracked) return;
        event.setCancelled(true);
        placed.setBlockData(event.getBlockReplacedState().getBlockData(), false);
    }

    /** Restore the block that a tracked modifier rail replaced instead of leaving protected air. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCartRailBreak(BlockBreakEvent event) {
        if (!isCartRail(event.getBlock().getType())) return;
        TemporaryBlockService service = temporaryBlocks();
        if (service == null) return;
        int affected = service.clearMatching(entry -> entry.warzoneOwned()
                && entry.isKind(TemporaryBlock.Kind.CART_RAIL)
                && sameCoordinate(entry, event.getBlock()));
        if (affected > 0) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onEntityPlace(EntityPlaceEvent event) {
        EntityType type = event.getEntityType();
        if (type == EntityType.TNT_MINECART && event.getPlayer() != null
                && cartModifierActive(event.getEntity().getLocation())) {
            if (!cartAppliesTo(event.getPlayer(), event.getEntity().getLocation())
                    || !cartPlacementReady()) event.setCancelled(true);
            return;
        }
        if (event.isCancelled()) return;
        if ((type == EntityType.END_CRYSTAL || type == EntityType.TNT_MINECART)
                && denied(event.getEntity().getLocation(), event.getPlayer())) event.setCancelled(true);
    }

    /** Tag only accepted player-placed carts; unrelated plugin/map carts never inherit CARTS grants. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAcceptedCartPlace(EntityPlaceEvent event) {
        Entity cart = event.getEntity();
        if (event.getPlayer() == null || cart.getType() != EntityType.TNT_MINECART
                || !cartModifierActive(cart.getLocation())) return;
        if (!cartPlacementReady() || cartGenerationKey == null) {
            cart.remove();
            return;
        }
        cart.getPersistentDataContainer().set(cartGenerationKey, PersistentDataType.LONG,
                cartGenerations.generation());
        long expiresAt = cartDeadline(cart.getLocation());
        cart.getPersistentDataContainer().set(cartExpiryKey, PersistentDataType.LONG, expiresAt);
        loadedCartDeadlines.put(cart.getUniqueId(), expiresAt);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onTntMinecartCreate(VehicleCreateEvent event) {
        if (event.getVehicle().getType() != EntityType.TNT_MINECART) return;
        if (cartModifierActive(event.getVehicle().getLocation())) {
            if (!cartPlacementReady()) event.setCancelled(true);
            return;
        }
        if (!event.isCancelled() && denied(event.getVehicle().getLocation(), null)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCartFireSpread(BlockSpreadEvent event) {
        Material source = event.getSource().getType();
        if ((source == Material.FIRE || source == Material.SOUL_FIRE)
                && (ownedCartFire(event.getSource()) || cartModifierActive(event.getSource().getLocation())
                || cartModifierActive(event.getBlock().getLocation()))) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCartFireBurn(BlockBurnEvent event) {
        Block source = event.getIgnitingBlock();
        if (cartModifierActive(event.getBlock().getLocation())
                || source != null && (ownedCartFire(source) || cartModifierActive(source.getLocation())))
            event.setCancelled(true);
    }

    private boolean ownedCartFire(Block block) {
        TemporaryBlockService service = temporaryBlocks();
        return service != null && service.ownsCartFire(block);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAnchorUse(PlayerInteractEvent event) {
        if (event.getClickedBlock() != null && event.getClickedBlock().getType() == Material.RESPAWN_ANCHOR
                && denied(event.getClickedBlock().getLocation(), event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCrystalDamage(EntityDamageByEntityEvent event) {
        if (event.getEntityType() == EntityType.END_CRYSTAL
                && denied(event.getEntity().getLocation(), player(event.getDamager()))) event.setCancelled(true);
    }

    /** Capture cancellations that already exist before WorldGuard's HIGH-priority global TNT hook. */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = false)
    public void onCartPrimeBeforeWorldGuard(ExplosionPrimeEvent event) {
        Entity entity = event.getEntity();
        if (!isCartExplosion(entity, entity.getLocation())) return;
        rememberClear(cartPrimeClearBeforeWorldGuard, entity.getUniqueId(), !event.isCancelled());
    }

    /**
     * WorldGuard is a hard dependency and registers before MaceGuard. Its 7.0.17 global TNT hook is
     * also HIGH priority, so this HIGH handler runs after it while still leaving HIGHEST/MONITOR
     * protection listeners able to veto the detonation. Never reopen an event already cancelled at
     * NORMAL priority, and never reopen WorldGuard's emergency activity-halt boundary.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = false)
    public void onCartPrimeWorldGuardBypass(ExplosionPrimeEvent event) {
        Entity entity = event.getEntity();
        if (!isCartExplosion(entity, entity.getLocation())) return;
        boolean wasClear = cartPrimeClearBeforeWorldGuard.remove(entity.getUniqueId());
        if (event.isCancelled() && wasClear
                && worldGuard.tntExplosionsGloballyBlocked(entity.getLocation())) {
            event.setCancelled(false);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPrime(ExplosionPrimeEvent event) {
        Entity entity = event.getEntity();
        Location location = entity.getLocation();
        if (entity.getType() == EntityType.TNT_MINECART && isCurrentCartArtifact(entity)) {
            cartPrimeClearBeforeWorldGuard.remove(entity.getUniqueId());
            if (cartModifierActive(location)) return;
            event.setCancelled(true);
            entity.remove();
            return;
        }
        if (event.isCancelled()) return;
        if (isWindCharge(event.getEntityType()) || windBurstSource.test(entity)) return;
        if (denied(location, null)) event.setCancelled(true);
    }

    /**
     * Empty cart terrain damage before WorldGuard converts the block list into bulk block-break
     * delegate checks. Entity/player damage is unchanged.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onCartExplosionPrepare(EntityExplodeEvent event) {
        Entity entity = event.getEntity();
        if (!isCartExplosion(entity, event.getLocation())) return;
        if (!event.isCancelled()) event.blockList().clear();
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = false)
    public void onCartExplosionBeforeWorldGuard(EntityExplodeEvent event) {
        Entity entity = event.getEntity();
        if (!isCartExplosion(entity, event.getLocation())) return;
        rememberClear(cartExplosionClearBeforeWorldGuard, entity.getUniqueId(), !event.isCancelled());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = false)
    public void onCartExplosionWorldGuardBypass(EntityExplodeEvent event) {
        Entity entity = event.getEntity();
        if (!isCartExplosion(entity, event.getLocation())) return;
        boolean wasClear = cartExplosionClearBeforeWorldGuard.remove(entity.getUniqueId());
        if (event.isCancelled() && wasClear
                && worldGuard.tntExplosionsGloballyBlocked(event.getLocation())) {
            event.setCancelled(false);
        }
        if (!event.isCancelled()) event.blockList().clear();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onEntityExplosion(EntityExplodeEvent event) {
        Entity entity = event.getEntity();
        if (isCartExplosion(entity, event.getLocation())) {
            cartExplosionClearBeforeWorldGuard.remove(entity.getUniqueId());
            if (!event.isCancelled()) event.blockList().clear();
            return;
        }
        if (entity.getType() == EntityType.TNT_MINECART && isCurrentCartArtifact(entity)) {
            cartExplosionClearBeforeWorldGuard.remove(entity.getUniqueId());
            event.blockList().clear();
            event.setCancelled(true);
            entity.remove();
            return;
        }
        if (event.isCancelled()) return;
        if (isWindCharge(event.getEntityType()) || windBurstSource.test(entity)) return;
        if (denied(event.getLocation(), null)) event.setCancelled(true);
        else event.blockList().removeIf(block -> denied(block.getLocation(), null));
    }

    /**
     * Wind Burst's enchantment explosion is exposed as a TRIGGER_BLOCK BlockExplodeEvent. Remove
     * protected block interactions before WorldGuard abstracts the event, but keep the explosion
     * itself alive so its knockback/launch behavior is preserved.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTriggerBlockExplosionPrepare(BlockExplodeEvent event) {
        if (!isTriggerBlockExplosion(event)) return;
        if (denied(event.getBlock().getLocation(), null)) {
            event.blockList().clear();
            return;
        }
        event.blockList().removeIf(block -> denied(block.getLocation(), null));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplosion(BlockExplodeEvent event) {
        if (isTriggerBlockExplosion(event)) {
            event.blockList().removeIf(block -> denied(block.getLocation(), null));
            return;
        }
        if (denied(event.getBlock().getLocation(), null)) event.setCancelled(true);
        else event.blockList().removeIf(block -> denied(block.getLocation(), null));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplosionDamage(EntityDamageEvent event) {
        Entity direct = event.getDamageSource().getDirectEntity();
        boolean explosionDamage = event.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
                || event.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION;
        if (cartExplosionSource(direct)) {
            if (explosionDamage && !cartModifierActive(event.getEntity().getLocation()))
                event.setCancelled(true);
            return;
        }
        if (isWindCharge(direct) || windBurstSource.test(direct)) return;
        if (explosionDamage && denied(event.getEntity().getLocation(), null)) event.setCancelled(true);
    }

    /** A modifier-owned cart cannot be exported from the effective Warzone for later detonation. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onCartMove(VehicleMoveEvent event) {
        Entity cart = event.getVehicle();
        if (cart.getType() == EntityType.TNT_MINECART && isCurrentCartArtifact(cart)
                && !cartModifierActive(event.getTo())) cart.remove();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCartEntitiesLoad(EntitiesLoadEvent event) {
        if (!lifecycleActive || cartGenerations == null || cartGenerationKey == null) return;
        for (Entity entity : event.getEntities()) restoreCartExpiry(entity);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCartEntitiesUnload(EntitiesUnloadEvent event) {
        if (loadedCartDeadlines.isEmpty()) return;
        for (Entity entity : event.getEntities())
            if (entity.getType() == EntityType.TNT_MINECART)
                loadedCartDeadlines.remove(entity.getUniqueId());
    }

    /** Retire the outgoing round before accepting any cart placements in the next round. */
    void onCartsEnded() {
        if (cartGenerations != null) generationFenceReady = cartGenerations.advance();
        clearTrackedRails(false);
        cleanupLoadedTaggedCarts();
        loadedCartDeadlines.clear();
    }

    private void clearTrackedRails(boolean legacyOnly) {
        TemporaryBlockService service = temporaryBlocks();
        if (service == null) return;
        service.clearMatching(entry -> entry.warzoneOwned()
                && entry.isKind(TemporaryBlock.Kind.CART_RAIL)
                && (!legacyOnly || entry.expiresAt() == Long.MAX_VALUE));
    }

    private void cleanupLoadedTaggedCarts() {
        if (cartGenerations == null || cartGenerationKey == null) return;
        java.util.List<World> worlds = plugin.getServer().getWorlds();
        if (worlds == null) return;
        for (World world : worlds)
            for (Entity entity : world.getEntities()) removeTaggedCart(entity);
    }

    private long cartDeadline(Location location) {
        long now = System.currentTimeMillis();
        long lifetimeMillis = warzoneModule().cobwebLifetime(Duration.ofSeconds(60), location).toMillis();
        // Leave Long.MAX_VALUE reserved for rails from builds that never expired them.
        return now + Math.min(lifetimeMillis, Long.MAX_VALUE - 1 - now);
    }

    void expireLoadedCarts() {
        if (loadedCartDeadlines.isEmpty()) return;
        long now = System.currentTimeMillis();
        var entries = loadedCartDeadlines.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            Entity cart = plugin.getServer().getEntity(entry.getKey());
            if (cart == null) {
                entries.remove();
            } else if (entry.getValue() <= now) {
                cart.remove();
                entries.remove();
            }
        }
    }

    private void restoreCartExpiry(Entity entity) {
        if (entity.getType() != EntityType.TNT_MINECART) return;
        Long generation = taggedGeneration(entity);
        if (generation == null) return;
        Long expiresAt = entity.getPersistentDataContainer().get(cartExpiryKey, PersistentDataType.LONG);
        if (!generationFenceReady || !cartGenerations.healthy()
                || generation.longValue() != cartGenerations.generation()
                || !cartModifierActive(entity.getLocation()) || expiresAt == null
                || expiresAt <= System.currentTimeMillis()) {
            entity.remove();
        } else {
            loadedCartDeadlines.put(entity.getUniqueId(), expiresAt);
        }
    }

    private void removeTaggedCart(Entity entity) {
        if (entity.getType() == EntityType.TNT_MINECART && taggedGeneration(entity) != null)
            entity.remove();
    }

    private Long taggedGeneration(Entity entity) {
        if (cartGenerationKey == null) return null;
        return entity.getPersistentDataContainer().get(cartGenerationKey, PersistentDataType.LONG);
    }

    private boolean cartPlacementReady() {
        if (cartGenerations == null) return true;
        if (!lifecycleActive) return false;
        if (generationFenceReady && cartGenerations.healthy()) return true;
        generationFenceReady = cartGenerations.ensurePersisted();
        return generationFenceReady;
    }

    private boolean isCurrentCartArtifact(Entity entity) {
        if (cartGenerations == null || cartGenerationKey == null) return true;
        if (!lifecycleActive || !generationFenceReady || !cartGenerations.healthy()) return false;
        Long generation = taggedGeneration(entity);
        return generation != null && generation.longValue() == cartGenerations.generation();
    }

    private boolean isTrackedCartRail(Block block) {
        TemporaryBlockService service = temporaryBlocks();
        return service != null && service.countMatching(entry -> entry.warzoneOwned()
                && entry.isKind(TemporaryBlock.Kind.CART_RAIL)
                && sameCoordinate(entry, block)) > 0;
    }

    private TemporaryBlockService temporaryBlocks() {
        if (temporary != null) return temporary;
        var current = plugin.runtime();
        return current == null ? null : current.temporaryBlocks();
    }

    private TemporaryBlockAdmissionJournal admissionJournal() {
        if (admissions != null) return admissions;
        var current = plugin.runtime();
        return current == null ? null : current.temporaryAdmissions();
    }

    private WarzoneModule warzoneModule() {
        if (warzone != null) return warzone;
        var current = plugin.runtime();
        return current == null ? null : current.warzone();
    }

    private static boolean sameCoordinate(TemporaryBlock entry, Block block) {
        return entry.worldUuid().equals(block.getWorld().getUID().toString())
                && entry.x() == block.getX() && entry.y() == block.getY()
                && entry.z() == block.getZ();
    }

    private static void rememberClear(Set<UUID> clearEvents, UUID id, boolean clear) {
        if (clear) clearEvents.add(id);
        else clearEvents.remove(id);
    }

    static boolean isWindCharge(EntityType type) {
        return type == EntityType.WIND_CHARGE || type == EntityType.BREEZE_WIND_CHARGE;
    }

    private static boolean isWindCharge(Entity entity) {
        return entity != null && isWindCharge(entity.getType());
    }

    static boolean isWindBurstSource(Entity entity) {
        if (!(entity instanceof Player player)) return false;
        var held = player.getInventory().getItemInMainHand();
        return isWindBurstMace(held.getType(), held.containsEnchantment(Enchantment.WIND_BURST));
    }

    static boolean isWindBurstMace(Material material, boolean hasWindBurst) {
        return material == Material.MACE && hasWindBurst;
    }

    static boolean isTriggerBlockExplosion(BlockExplodeEvent event) {
        return event.getExplosionResult() == ExplosionResult.TRIGGER_BLOCK;
    }

    static boolean isCartRail(Material material) {
        return CART_RAILS.contains(material);
    }

    private boolean cartExplosionSource(Entity entity) {
        return entity != null && isCartExplosion(entity, entity.getLocation());
    }

    private boolean isCartExplosion(Entity entity, Location location) {
        return entity != null && entity.getType() == EntityType.TNT_MINECART
                && isCurrentCartArtifact(entity) && cartModifierActive(location);
    }

    private boolean cartsEffectActive() {
        WarzoneRuntime runtime = warzoneRuntime();
        return runtime != null && runtime.rotations().active().cartsAllowed();
    }

    private boolean cartModifierActive(Location location) {
        if (cartGenerations != null && !lifecycleActive) return false;
        WarzoneRuntime runtime = warzoneRuntime();
        return runtime != null && runtime.appliesAt(location)
                && runtime.rulesAt(location).cartsAllowed();
    }

    private WarzoneRuntime warzoneRuntime() {
        if (warzone != null) return warzone.runtime();
        if (!plugin.isFeatureEnabled()) return null;
        WarzoneModule module = warzoneModule();
        return module == null ? null : module.runtime();
    }

    private boolean warzoneAppliesTo(Player player, Location target) {
        WarzoneModule module = warzoneModule();
        return module != null && module.appliesAt(player.getLocation()) && module.appliesAt(target);
    }

    private boolean cartAppliesTo(Player player, Location target) {
        return warzoneAppliesTo(player, target)
                && cartModifierActive(player.getLocation()) && cartModifierActive(target);
    }

    // A WorldGuard grant is not required in every region. Reject cross-boundary
    // attacks on managed carts even when another plugin permits vehicle damage.
    private boolean outsideCartAttack(Entity target, Entity source) {
        if (target.getType() != EntityType.TNT_MINECART || !cartModifierActive(target.getLocation())
                || !isCurrentCartArtifact(target)) return false;
        if (source instanceof Player attacker) return !cartAppliesTo(attacker, target.getLocation());
        if (source instanceof org.bukkit.entity.Projectile shot && shot.getShooter() instanceof Player shooter) {
            Location origin = shot.getOrigin();
            return !cartAppliesTo(shooter, target.getLocation())
                    || (origin != null && !cartModifierActive(origin));
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCartBoundaryDamage(VehicleDamageEvent event) {
        if (outsideCartAttack(event.getVehicle(), event.getAttacker())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCartBoundaryCombustion(EntityCombustByEntityEvent event) {
        if (outsideCartAttack(event.getEntity(), event.getCombuster())) event.setCancelled(true);
    }

    private static Player flameArrowShooter(Entity source) {
        if (!(source instanceof Arrow arrow) || arrow.getFireTicks() <= 0
                || !(arrow.getShooter() instanceof Player player)) return null;
        return player;
    }

    private boolean denied(Location location, Player player) {
        return plugin.isFeatureEnabled() && worldGuard.explosivesDenied(location, player);
    }

    private Player player(Entity entity) {
        return entity instanceof Player value ? value : null;
    }
}
