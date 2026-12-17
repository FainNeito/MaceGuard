package com.lincoln.maceguard.temporary;

import com.lincoln.maceguard.config.MaceGuardConfig;
import com.lincoln.maceguard.policy.BlockPolicyResolver;
import com.lincoln.maceguard.warzone.runtime.WarzoneModule;
import com.lincoln.maceguard.worldguard.WorldGuardQueryService;
import com.sk89q.worldguard.bukkit.event.block.BreakBlockEvent;
import com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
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

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** A narrow WorldGuard exception for disposable, player-supplied stone, never a build bypass. */
public final class CartCoverListener implements Listener {
    static final int MAX_PER_PLAYER = 4;
    static final long LIFETIME_MILLIS = 30_000L;
    private static final Set<BlockFace> SIDES = Set.of(
            BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);
    private final WorldGuardQueryService queries;
    private final WarzoneModule warzone;
    private final TemporaryBlockService temporary;
    private final MaceGuardConfig config;
    private final BlockPolicyResolver policies;
    private final TemporaryBlockAdmissionJournal admissions;
    // The delegated event runs inside Bukkit's placement. Only grant recipients MUST
    // pass a second check even if the kit/scope was changed by another listener.
    private final Set<BlockPlaceEvent> grants = Collections.newSetFromMap(new WeakHashMap<>());

    public CartCoverListener(WorldGuardQueryService queries, WarzoneModule warzone,
                             TemporaryBlockService temporary, MaceGuardConfig config,
                             BlockPolicyResolver policies, TemporaryBlockAdmissionJournal admissions) {
        this.queries = queries;
        this.warzone = warzone;
        this.temporary = temporary;
        this.config = config;
        this.policies = policies;
        this.admissions = admissions;
    }

    private boolean inScope(Player player, Block target) {
        if (player.getGameMode() != GameMode.SURVIVAL || !config.enabled() || !config.validSchema()
                || !warzone.cartCoverActive()) return false;
        Location actor = player.getLocation();
        return actor.getWorld() == target.getWorld() && clearArea(actor, 0)
                && clearArea(target.getLocation(), 2);
    }

    private boolean clearArea(Location location, int margin) {
        var control = warzone.runtime().controlConfig();
        return warzone.appliesAt(location)
                && policies.resolve(location).status() == BlockPolicyResolver.Status.NO_EFFECTIVE_VALUE
                && queries.cartCoverArea(location, control.gameplay().region().id(),
                        control.cartCover().entranceRegionIds(), control.cartCover().entranceCuboids(), margin);
    }

    private boolean canPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (event.isCancelled() || !event.canBuild() || event instanceof BlockMultiPlaceEvent
                || block.getType() != Material.STONE || event.getItemInHand().getType() != Material.STONE
                || event.getBlockReplacedState().getType() != Material.AIR
                || !CobwebListener.replacementAllowed(config, Material.AIR)
                || temporary.coverAt(block) != null || !temporary.acceptingNewTemporaryBlocks()
                || !inScope(event.getPlayer(), block) || !safeNeighbours(block)) return false;
        return temporary.coverCount(event.getPlayer().getUniqueId()) < MAX_PER_PLAYER;
    }

    // A solid block on paths/farmland or beside a cactus can change the map even if
    // the placed block itself is later removed. Do not request adjacent chunk loads.
    private static boolean safeNeighbours(Block block) {
        Material below = block.getRelative(BlockFace.DOWN).getType();
        if (below == Material.DIRT_PATH || below == Material.FARMLAND) return false;
        for (BlockFace side : SIDES) {
            int x = block.getX() + side.getModX(), z = block.getZ() + side.getModZ();
            if (!block.getWorld().isChunkLoaded(x >> 4, z >> 4)) return false;
            Material adjacent = block.getRelative(side).getType();
            if (adjacent == Material.CACTUS || adjacent == Material.CHORUS_PLANT) return false;
        }
        return true;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void preserveGround(BlockFadeEvent event) {
        if (!temporary.hasCartCover()) return;
        Block ground = event.getBlock();
        Material type = ground.getType();
        if ((type == Material.GRASS_BLOCK || type == Material.MYCELIUM)
                && event.getNewState().getType() == Material.DIRT && cover(ground.getRelative(BlockFace.UP)))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void allowPlace(PlaceBlockEvent event) {
        if (!(event.getOriginalEvent() instanceof BlockPlaceEvent original)
                || event.getEffectiveMaterial() != Material.STONE || event.getBlocks().size() != 1
                || !original.getBlockPlaced().equals(event.getBlocks().getFirst())
                || !canPlace(original)) return;
        grants.add(original);
        event.setAllowed(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void place(BlockPlaceEvent event) {
        boolean granted = grants.remove(event);
        if (event.isCancelled()) return;
        Block block = event.getBlockPlaced();
        if (!granted && (block.getType() != Material.STONE || !warzone.cartCoverActive()
                || !warzone.appliesAt(block.getLocation()))) {
            // Don't create persistent rail, redstone, button or web attachments on a
            // disposable support. Also guard side-clicks onto the air above it.
            if (temporary.hasCartCover() && (temporary.coverAt(block) != null
                    || cover(event.getBlockAgainst()) || cover(block.getRelative(BlockFace.DOWN))))
                event.setCancelled(true);
            return;
        }
        if (!canPlace(event)) {
            event.setCancelled(true);
            warzone.sendBlockPlaceDenied(event.getPlayer(), Material.STONE);
            return;
        }
        var entry = new TemporaryBlock(block.getWorld().getUID().toString(), block.getX(), block.getY(),
                block.getZ(), "minecraft:stone", "minecraft:air", System.currentTimeMillis() + LIFETIME_MILLIS,
                false, true, TemporaryBlock.Kind.CART_COVER, event.getPlayer().getUniqueId());
        // The synchronous journal must acknowledge BEFORE vanilla consumes one stone.
        // On a veto Bukkit rolls back both the tentative block and the held stack.
        try {
            if (admissions.track(temporary, entry)) {
                temporary.reconcileCoverNextTick(entry);
                return;
            }
        } catch (RuntimeException failure) {
            // A listener exception alone would allow Bukkit to commit an unmanaged block.
            event.setCancelled(true);
            throw failure;
        }
        event.setCancelled(true);
    }

    private boolean cover(Block block) {
        return block.getType() == Material.STONE && temporary.coverAt(block) != null;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void allowBreak(BreakBlockEvent event) {
        if (event.getOriginalEvent() instanceof BlockBreakEvent original && !original.isCancelled()
                && event.getBlocks().size() == 1 && original.getBlock().equals(event.getBlocks().getFirst())
                && cover(original.getBlock()) && inScope(original.getPlayer(), original.getBlock()))
            event.setAllowed(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void breakCover(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!cover(block)) return;
        if (!inScope(event.getPlayer(), block)) {
            event.setCancelled(true);
            return;
        }
        event.setDropItems(false);
        event.setExpToDrop(0);
        temporary.reconcileCoverNextTick(temporary.coverAt(block));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void preventDrops(BlockDropItemEvent event) {
        if (event.getBlockState().getType() == Material.STONE && temporary.coverAt(event.getBlock()) != null)
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void extend(BlockPistonExtendEvent event) {
        if (temporary.hasCartCover() && event.getBlocks().stream().anyMatch(this::cover))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void retract(BlockPistonRetractEvent event) {
        if (temporary.hasCartCover() && event.getBlocks().stream().anyMatch(this::cover))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void entityChange(EntityChangeBlockEvent event) {
        if (cover(event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void entityExplosion(EntityExplodeEvent event) {
        if (temporary.hasCartCover()) event.blockList().removeIf(this::cover);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void blockExplosion(BlockExplodeEvent event) {
        if (temporary.hasCartCover()) event.blockList().removeIf(this::cover);
    }
}
