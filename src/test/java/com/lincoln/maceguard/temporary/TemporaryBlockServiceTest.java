package com.lincoln.maceguard.temporary;

import com.lincoln.maceguard.storage.TemporaryBlockRepository;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TemporaryBlockServiceTest {
    private static final String AIR_DATA = "minecraft:air";
    private static final String COBWEB_DATA = "minecraft:cobweb";
    private static final String SOURCE_WATER_DATA = "minecraft:water[level=0]";

    @TempDir Path directory;

    private JavaPlugin plugin;
    private BukkitTask task;
    private final Map<UUID, WorldHarness> worlds = new ConcurrentHashMap<>();

    @BeforeEach
    void setUp() {
        plugin = mock(JavaPlugin.class);
        Server server = mock(Server.class);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        task = mock(BukkitTask.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.getScheduler()).thenReturn(scheduler);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("TemporaryBlockServiceTest"));
        when(scheduler.runTask(eq(plugin), any(Runnable.class))).thenAnswer(invocation -> {
            invocation.<Runnable>getArgument(1).run();
            return task;
        });
    }

    private TemporaryBlock cover(WorldHarness world, int x, UUID owner) {
        return new TemporaryBlock(world.uuid.toString(), x, 64, 1, "minecraft:stone", AIR_DATA,
                30_000L, false, true, TemporaryBlock.Kind.CART_COVER, owner);
    }

    private TemporaryBlock fire(WorldHarness world, int x) {
        return new TemporaryBlock(world.uuid.toString(), x, 64, 1, TemporaryBlock.CART_FIRE_RECEIPT,
                AIR_DATA, 30_000L, false, true, TemporaryBlock.Kind.CART_FIRE);
    }

    @Test void agedOwnedFireExpiresButMapFlamesAndReplacementsDoNot() {
        WorldHarness world = world();
        var service = service("fire-expiry.json", Runnable::run, 20);
        var owned = world.block(1, 64, 1, Material.FIRE, "minecraft:fire[age=0]");
        var map = world.block(2, 64, 1, Material.FIRE, "minecraft:fire[age=0]");
        var gone = world.block(3, 64, 1, Material.FIRE, "minecraft:fire[age=0]");
        var replaced = world.block(4, 64, 1, Material.FIRE, "minecraft:fire[age=0]");
        for (int x : List.of(1, 3, 4)) assertTrue(service.track(fire(world, x)));
        owned.set(Material.FIRE, "minecraft:fire[age=15,east=true]");
        gone.set(Material.AIR, AIR_DATA);
        replaced.set(Material.SOUL_FIRE, "minecraft:soul_fire");
        service.expireNow(29_999L);
        assertEquals(Material.FIRE, owned.material);
        assertTrue(service.ownsCartFire(owned.block));
        assertFalse(service.ownsCartFire(map.block));
        service.expireNow(30_000L);
        assertEquals(Material.AIR, owned.material);
        assertEquals(Material.FIRE, map.material);
        assertEquals(Material.SOUL_FIRE, replaced.material);
        org.mockito.Mockito.verify(gone.block, org.mockito.Mockito.never())
                .setBlockData(any(), org.mockito.ArgumentMatchers.anyBoolean());
        assertEquals(0, service.count());
    }

    @Test void previousFlameCannotClaimAnUnrelatedNewIgnitionAtTheSameSpot() {
        var world = world();
        var service = service("fire-reignition.json", Runnable::run, 20);
        var flame = world.block(1, 64, 1, Material.FIRE, "minecraft:fire[age=0]");
        assertTrue(service.track(fire(world, 1)));
        // The current pre-ignition state is real evidence of an intervening removal.
        flame.set(Material.AIR, AIR_DATA);
        var ignite = mock(org.bukkit.event.block.BlockIgniteEvent.class);
        when(ignite.getBlock()).thenReturn(flame.block);
        service.observeCartFireIgnition(ignite);
        flame.set(Material.FIRE, "minecraft:fire[age=0]");
        service.clearCartFire();
        assertFalse(CartCoverMarkers.ownsFire(flame.block));
        assertEquals(0, service.count());
        assertEquals(Material.FIRE, flame.material);
    }

    @Test void fireRecoveryFromAdmissionDoesNotLoadChunksAndKeepsLegacyRecords() throws Exception {
        var world = world();
        var initial = service("fire-primary.json", new QueuedExecutor(), 20);
        var flame = world.block(32, 64, 1, Material.FIRE, "minecraft:fire[age=2]");
        var web = world.block(1, 64, 1, Material.COBWEB, COBWEB_DATA);
        var journalFile = new TemporaryBlockRepository(directory.resolve("fire-wal.json"));
        var journal = new TemporaryBlockAdmissionJournal(journalFile, plugin.getLogger(), 5);
        assertTrue(journal.trackCartFire(initial, flame.block, 30_000L));
        assertTrue(journal.track(initial, web.block, AIR_DATA, Long.MAX_VALUE, true));
        var primary = new TemporaryBlockRepository(directory.resolve("fire-primary.json"));
        assertTrue(primary.load().isEmpty());
        assertEquals(2, TemporaryBlockAdmissionJournal.recoverIntoPrimary(primary, journalFile));
        world.setChunkLoaded(2, 0, false);
        var recovered = service("fire-primary.json", Runnable::run, 20);
        recovered.expireNow(30_002L);
        assertEquals(1, recovered.pendingClearCount());
        assertEquals(Material.FIRE, flame.material);
        world.setChunkLoaded(2, 0, true);
        recovered.processAvailable(world.world, 2, 0, 30_003L);
        assertEquals(Material.AIR, flame.material);
        assertEquals(Material.COBWEB, web.material);
        assertEquals(1, recovered.count());
        assertTrue(primary.load().values().stream().allMatch(e -> e.isKind(TemporaryBlock.Kind.COBWEB)));
    }

    @Test void savedOrphanFireReceiptNeverRemovesUnmarkedFireOrDifferentMaterial() {
        var world = world();
        var flame = world.block(-17, 64, -19, Material.FIRE, "minecraft:fire[age=4]");
        var chunk = flame.block.getChunk();
        when(chunk.getWorld()).thenReturn(world.world);
        when(world.world.getMaxHeight()).thenReturn(320);
        when(chunk.getBlock(15, 64, 13)).thenReturn(flame.block);
        CartCoverMarkers.sweepFire(chunk, ignored -> false);
        org.mockito.Mockito.verify(flame.block, org.mockito.Mockito.never()).setType(Material.AIR, false);
        assertTrue(CartCoverMarkers.markFire(flame.block));
        CartCoverMarkers.sweepFire(chunk, ignored -> true);
        assertTrue(CartCoverMarkers.ownsFire(flame.block));
        CartCoverMarkers.sweepFire(chunk, ignored -> false);
        org.mockito.Mockito.verify(flame.block).setType(Material.AIR, false);
        assertFalse(CartCoverMarkers.ownsFire(flame.block));
        assertTrue(CartCoverMarkers.markFire(flame.block));
        flame.set(Material.STONE, "minecraft:stone");
        CartCoverMarkers.sweepFire(chunk, ignored -> false);
        org.mockito.Mockito.verify(flame.block, org.mockito.Mockito.times(1)).setType(Material.AIR, false);
        assertFalse(CartCoverMarkers.ownsFire(flame.block));
    }

    @Test void fireCapDoesNotConsumeAnotherKindsTrackingCapacityOrPersistMissedFire() {
        var world = world();
        var service = service("fire-cap.json", Runnable::run, 100);
        for (int x = 0; x <= TemporaryBlockService.MAX_CART_FIRE; x++) {
            world.block(x, 64, 1, Material.FIRE, "minecraft:fire[age=0]");
            assertEquals(x < TemporaryBlockService.MAX_CART_FIRE, service.track(fire(world, x)));
        }
        assertFalse(service.acceptingNewCartFire());
        var web = world.block(100, 64, 1, Material.COBWEB, COBWEB_DATA);
        assertTrue(service.track(web.block, AIR_DATA, Long.MAX_VALUE, true));
        service.clearCartFire();
        assertTrue(service.acceptingNewCartFire());
        assertEquals(1, service.count());
    }

    @Test void coverExpiresAtDeadlineWithoutOverwritingReplacementsOrDroppingItems() {
        WorldHarness world = world();
        var service = service("cover-expiry.json", Runnable::run, 20);
        var owner = UUID.randomUUID();
        var stone = world.block(1, 64, 1, Material.STONE, "minecraft:stone");
        var removed = world.block(2, 64, 1, Material.STONE, "minecraft:stone");
        var replaced = world.block(3, 64, 1, Material.STONE, "minecraft:stone");
        for (int x = 1; x <= 3; x++) assertTrue(service.track(cover(world, x, owner)));
        removed.set(Material.AIR, AIR_DATA);
        replaced.set(Material.DIAMOND_BLOCK, "minecraft:diamond_block");
        service.expireNow(29_999L);
        assertEquals(3, service.coverCount(owner));
        assertEquals(0, service.coverCount(UUID.randomUUID()));
        assertEquals(Material.STONE, stone.material);
        service.expireNow(30_000L);
        assertEquals(0, service.count());
        assertFalse(service.hasCartCover());
        assertEquals(Material.AIR, stone.material);
        assertEquals(Material.DIAMOND_BLOCK, replaced.material);
        assertEquals(2L, service.terminalReasonCounts().get(
                TemporaryBlockService.TerminalReason.CURRENT_BLOCK_DIFFERENT));
        org.mockito.Mockito.verify(removed.block, org.mockito.Mockito.never())
                .setBlockData(any(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test void orphanReceiptRecoversAnOlderChunkSaveButNeverAChangedOrUnmarkedBlock() {
        var world = world();
        var stone = world.block(-17, 64, -19, Material.STONE, "minecraft:stone");
        var chunk = stone.block.getChunk();
        when(chunk.getWorld()).thenReturn(world.world);
        when(world.world.getMaxHeight()).thenReturn(320);
        when(chunk.getBlock(15, 64, 13)).thenReturn(stone.block);
        CartCoverMarkers.sweep(chunk, ignored -> false);
        org.mockito.Mockito.verify(stone.block, org.mockito.Mockito.never()).setType(Material.AIR, false);
        assertTrue(CartCoverMarkers.mark(stone.block));
        assertFalse(CartCoverMarkers.mark(stone.block));
        CartCoverMarkers.sweep(chunk, ignored -> true);
        assertTrue(CartCoverMarkers.owns(stone.block));
        CartCoverMarkers.sweep(chunk, ignored -> false);
        org.mockito.Mockito.verify(stone.block).setType(Material.AIR, false);
        assertFalse(CartCoverMarkers.owns(stone.block));
        assertTrue(CartCoverMarkers.mark(stone.block));
        stone.set(Material.DIAMOND_BLOCK, "minecraft:diamond_block");
        CartCoverMarkers.sweep(chunk, ignored -> false);
        org.mockito.Mockito.verify(stone.block, org.mockito.Mockito.times(1)).setType(Material.AIR, false);
        assertFalse(CartCoverMarkers.owns(stone.block));
    }

    @Test void coverRecoveryKeepsOwnerAndDefersWithoutLoadingChunksOrWorlds() throws Exception {
        WorldHarness world = world();
        var service = service("cover-recovery.json", Runnable::run, 20);
        var owner = UUID.randomUUID();
        var stone = world.block(32, 64, 1, Material.STONE, "minecraft:stone");
        assertTrue(service.track(cover(world, 32, owner)));
        world.setChunkLoaded(2, 0, false);
        service.shutdown();
        assertEquals(1, service.pendingClearCount());
        worlds.remove(world.uuid);
        var recovered = service("cover-recovery.json", Runnable::run, 20);
        assertEquals(owner, recovered.coverAt(stone.block).coverOwner());
        recovered.expireNow(31_000L);
        assertEquals(1, recovered.pendingClearCount());
        worlds.put(world.uuid, world);
        recovered.expireNow(32_000L);
        assertEquals(Material.STONE, stone.material);
        world.setChunkLoaded(2, 0, true);
        recovered.processAvailable(world.world, 2, 0, 32_001L);
        assertEquals(Material.AIR, stone.material);
        assertEquals(0, recovered.count());
        assertTrue(new TemporaryBlockRepository(directory.resolve("cover-recovery.json")).load().isEmpty());
    }

    @Test void coverJournalSurvivesInterruptedAdmissionAndClearsOnlyOwnedStone() throws Exception {
        WorldHarness world = world();
        var stone = world.block(4, 64, 1, Material.STONE, "minecraft:stone");
        var unrelated = world.block(5, 64, 1, Material.COBWEB, COBWEB_DATA);
        var service = service("cover-wal.json", new QueuedExecutor(), 20);
        var journalFile = new TemporaryBlockRepository(directory.resolve("admissions.json"));
        var journal = new TemporaryBlockAdmissionJournal(journalFile, plugin.getLogger(), 5);
        assertTrue(journal.track(service, cover(world, 4, UUID.randomUUID())));
        assertTrue(journal.track(service, unrelated.block, AIR_DATA, 100_000L, true));
        var primary = new TemporaryBlockRepository(directory.resolve("cover-wal.json"));
        assertTrue(primary.load().isEmpty());
        assertEquals(2, TemporaryBlockAdmissionJournal.recoverIntoPrimary(primary, journalFile));
        var recovered = service("cover-wal.json", Runnable::run, 20);
        assertEquals(Material.AIR, stone.material);
        assertEquals(Material.COBWEB, unrelated.material);
        assertEquals(1, recovered.count());
    }

    @Test void breakOrLatePlacementVetoFreesOnlyTheActualMissingCover() {
        WorldHarness world = world();
        var service = service("cover-break.json", Runnable::run, 20);
        var stone = world.block(4, 64, 1, Material.STONE, "minecraft:stone");
        var first = cover(world, 4, UUID.randomUUID());
        assertTrue(service.track(first));
        service.reconcileCoverNextTick(first);
        assertEquals(1, service.count());
        stone.set(Material.AIR, AIR_DATA);
        service.reconcileCoverNextTick(first);
        assertEquals(0, service.count());
        var newer = cover(world, 4, UUID.randomUUID());
        stone.set(Material.STONE, "minecraft:stone");
        assertTrue(service.track(newer));
        service.reconcileCoverNextTick(first);
        assertEquals(newer, service.coverAt(stone.block));
    }

    @Test
    void rapidPlacementTracksExactlyOneEntryPerCoordinate() throws Exception {
        WorldHarness world = world();
        QueuedExecutor io = new QueuedExecutor();
        TemporaryBlockService service = service("rapid.json", io, 10_000);

        for (int index = 0; index < 125; index++) {
            BlockHarness block = world.block(index, 64, 0, Material.COBWEB, COBWEB_DATA);
            assertTrue(service.track(block.block, AIR_DATA, 2_000L));
        }

        assertEquals(125, service.count());
        io.runAll();
        assertEquals(125, new TemporaryBlockRepository(directory.resolve("rapid.json")).load().size());
    }

    @Test
    void expirationRestoresEveryRapidlyTrackedCobweb() {
        WorldHarness world = world();
        TemporaryBlockService service = service("expire.json", Runnable::run, 10_000);
        List<BlockHarness> blocks = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            BlockHarness block = world.block(index, 64, 1, Material.COBWEB, COBWEB_DATA);
            blocks.add(block);
            assertTrue(service.track(block.block, AIR_DATA, 1_000L));
        }

        service.expireNow(1_001L);

        assertEquals(0, service.count());
        assertTrue(blocks.stream().allMatch(block -> block.material == Material.AIR));
        assertEquals(100L, service.terminalReasonCounts()
                .get(TemporaryBlockService.TerminalReason.EXPIRED_RESTORED));
    }

    @Test
    void liveRegressionCannotReportZeroWhileManagedCobwebsRemain() {
        WorldHarness world = world();
        TemporaryBlockService service = service("regression.json", Runnable::run, 10_000);
        List<BlockHarness> blocks = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            BlockHarness block = world.block(index, 70, 2, Material.COBWEB, COBWEB_DATA);
            blocks.add(block);
            assertTrue(service.track(block.block, AIR_DATA, 60_000L));
        }

        service.expireNow(60_001L);

        long remainingCobwebs = blocks.stream()
                .filter(block -> block.material == Material.COBWEB).count();
        assertEquals(0, service.count());
        assertEquals(0, remainingCobwebs);
    }

    @Test
    void equivalentSerializationDifferenceDoesNotStrandCobweb() {
        WorldHarness world = world();
        TemporaryBlockService service = service("serialization.json", Runnable::run, 10);
        BlockHarness block = world.block(1, 64, 1, Material.COBWEB, COBWEB_DATA);
        assertTrue(service.track(block.block, AIR_DATA, 10L));
        block.set(Material.COBWEB, "minecraft:cobweb[synthetic-default=true]");

        service.expireNow(11L);

        assertEquals(Material.AIR, block.material);
        assertEquals(0, service.count());
        assertEquals(1L, service.terminalReasonCounts()
                .get(TemporaryBlockService.TerminalReason.EXPIRED_RESTORED));
    }

    @Test
    void genuinelyPlayerReplacedBlockIsNotOverwritten() {
        WorldHarness world = world();
        TemporaryBlockService service = service("stale.json", Runnable::run, 10);
        BlockHarness block = world.block(2, 64, 2, Material.COBWEB, COBWEB_DATA);
        assertTrue(service.track(block.block, AIR_DATA, 10L));
        block.set(Material.STONE, "minecraft:stone");

        service.expireNow(11L);

        assertEquals(Material.STONE, block.material);
        assertEquals(0, service.count());
        assertEquals(1L, service.terminalReasonCounts()
                .get(TemporaryBlockService.TerminalReason.CURRENT_BLOCK_DIFFERENT));
    }

    @Test
    void airRestorationPreservesRecordedData() {
        assertRestores("air.json", AIR_DATA, Material.AIR);
    }

    @Test
    void sourceWaterRestorationPreservesRecordedData() {
        assertRestores("source-water.json", SOURCE_WATER_DATA, Material.WATER);
    }

    @Test
    void warzoneWaterSourcesExpireIndependently() {
        WorldHarness world = world();
        TemporaryBlockService service = service("water-expiry.json", Runnable::run, 10);
        BlockHarness early = world.block(1, 64, 1, Material.WATER, SOURCE_WATER_DATA);
        BlockHarness later = world.block(3, 64, 1, Material.WATER, SOURCE_WATER_DATA);
        BlockHarness natural = world.block(8, 64, 1, Material.WATER, SOURCE_WATER_DATA);
        assertTrue(service.track(new TemporaryBlock(world.uuid.toString(), 1, 64, 1,
                SOURCE_WATER_DATA, AIR_DATA, 100L, false, true, TemporaryBlock.Kind.WARZONE_WATER)));
        assertTrue(service.track(new TemporaryBlock(world.uuid.toString(), 3, 64, 1,
                SOURCE_WATER_DATA, AIR_DATA, 200L, false, true, TemporaryBlock.Kind.WARZONE_WATER)));

        service.expireNow(99L);
        assertEquals(Material.WATER, early.material);
        service.expireNow(100L);
        assertEquals(Material.AIR, early.material);
        assertEquals(Material.WATER, later.material);
        service.expireNow(200L);
        assertEquals(Material.AIR, later.material);
        assertEquals(Material.WATER, natural.material);
        org.mockito.Mockito.verify(early.block).setBlockData(any(BlockData.class), eq(true));
        assertEquals(0, service.count());
    }

    @Test
    void clearingWarzoneWaterDrainsOwnedSourcesAndPreservesOtherBlocks() throws Exception {
        WorldHarness world = world();
        String file = "warzone-water.json";
        TemporaryBlockService service = service(file, Runnable::run, 10);
        BlockHarness owned = world.block(1, 64, 1, Material.WATER, SOURCE_WATER_DATA);
        BlockHarness natural = world.block(2, 64, 1, Material.WATER, SOURCE_WATER_DATA);
        BlockHarness changed = world.block(3, 64, 1, Material.WATER, "minecraft:water[level=4]");
        BlockHarness unloaded = world.block(16, 64, 1, Material.WATER, SOURCE_WATER_DATA);
        for (BlockHarness source : List.of(owned, changed, unloaded)) {
            assertTrue(service.track(new TemporaryBlock(world.uuid.toString(), source.block.getX(),
                    64, 1, SOURCE_WATER_DATA, AIR_DATA, Long.MAX_VALUE, false, true,
                    TemporaryBlock.Kind.WARZONE_WATER)));
        }
        world.setChunkLoaded(1, 0, false);

        assertEquals(3, service.clearMatching(entry -> entry.isKind(TemporaryBlock.Kind.WARZONE_WATER)));

        assertEquals(Material.AIR, owned.material);
        org.mockito.Mockito.verify(owned.block).setBlockData(any(BlockData.class), eq(true));
        assertEquals(SOURCE_WATER_DATA, natural.data);
        assertEquals("minecraft:water[level=4]", changed.data);
        assertEquals(SOURCE_WATER_DATA, unloaded.data);
        assertEquals(1, new TemporaryBlockRepository(directory.resolve(file)).load().values().stream()
                .filter(TemporaryBlock::pendingClear).count());

        TemporaryBlockService restarted = service(file, Runnable::run, 10);
        world.setChunkLoaded(1, 0, true);
        restarted.processAvailable(world.world, 1, 0, 0L);
        assertEquals(Material.AIR, unloaded.material);
        assertEquals(0, restarted.count());
    }

    @Test
    void breakingWarzoneWebConsumesDisplacedSourceWater() {
        WorldHarness world = world();
        TemporaryBlockService service = service("broken-source.json", Runnable::run, 10);
        BlockHarness block = world.block(4, 64, 9, Material.COBWEB, COBWEB_DATA);
        assertTrue(service.track(block.block, SOURCE_WATER_DATA, 100L, true));

        assertEquals(1, service.clearBrokenCobweb(entry -> true));

        assertEquals(Material.AIR, block.material);
        assertEquals(0, service.count());
    }

    @Test
    void breakingNonWarzoneWebRestoresDisplacedSourceWater() {
        WorldHarness world = world();
        TemporaryBlockService service = service("broken-policy-source.json", Runnable::run, 10);
        BlockHarness block = world.block(5, 64, 9, Material.COBWEB, COBWEB_DATA);
        assertTrue(service.track(block.block, SOURCE_WATER_DATA, 100L, false));

        service.clearBrokenCobweb(entry -> true);

        assertEquals(Material.WATER, block.material);
    }

    @Test
    void breakingWarzoneWebOverFlowingWaterKeepsExistingRestoration() {
        WorldHarness world = world();
        TemporaryBlockService service = service("broken-flow.json", Runnable::run, 10);
        BlockHarness block = world.block(6, 64, 9, Material.COBWEB, COBWEB_DATA);
        assertTrue(service.track(block.block, "minecraft:water[level=5]", 100L, true));

        service.clearBrokenCobweb(entry -> true);

        assertEquals("minecraft:water[level=5]", block.data);
    }

    @Test
    void flowingWaterRestorationPreservesRecordedData() {
        assertRestores("flowing-water.json", "minecraft:water[level=5]", Material.WATER);
    }

    @Test
    void unloadedChunkWaitsAndRestoresOnChunkLoad() {
        WorldHarness world = world();
        TemporaryBlockService service = service("chunk.json", Runnable::run, 10);
        BlockHarness block = world.block(32, 64, 0, Material.COBWEB, COBWEB_DATA);
        assertTrue(service.track(block.block, AIR_DATA, 10L));
        world.setChunkLoaded(2, 0, false);

        service.expireNow(11L);
        assertEquals(1, service.count());
        assertEquals(Material.COBWEB, block.material);

        world.setChunkLoaded(2, 0, true);
        service.processAvailable(world.world, 2, 0, 11L);
        assertEquals(0, service.count());
        assertEquals(Material.AIR, block.material);
    }

    @Test
    void restartBeforeExpirationLoadsAndCleansPersistedEntry() {
        WorldHarness world = world();
        TemporaryBlockService first = service("restart.json", Runnable::run, 10);
        BlockHarness block = world.block(3, 64, 3, Material.COBWEB, COBWEB_DATA);
        assertTrue(first.track(block.block, AIR_DATA, 100L));
        first.shutdown();

        TemporaryBlockService restarted = service("restart.json", Runnable::run, 10);
        assertEquals(1, restarted.count());
        restarted.expireNow(101L);
        assertEquals(0, restarted.count());
        assertEquals(Material.AIR, block.material);
    }

    @Test
    void reloadBeforeExpirationPreservesTrackingUntilDue() {
        WorldHarness world = world();
        TemporaryBlockService first = service("reload.json", Runnable::run, 10);
        BlockHarness block = world.block(4, 64, 4, Material.COBWEB, COBWEB_DATA);
        assertTrue(first.track(block.block, AIR_DATA, 200L));
        first.shutdown();

        TemporaryBlockService reloaded = service("reload.json", Runnable::run, 10);
        reloaded.expireNow(199L);
        assertEquals(1, reloaded.count());
        assertEquals(Material.COBWEB, block.material);
        reloaded.expireNow(200L);
        assertEquals(0, reloaded.count());
        assertEquals(Material.AIR, block.material);
    }

    @Test
    void persistenceFailureRollsBackAcceptedPhysicalCobweb() throws Exception {
        WorldHarness world = world();
        Path invalidParent = directory.resolve("not-a-directory");
        Files.writeString(invalidParent, "blocker");
        TemporaryBlockService service = new TemporaryBlockService(plugin,
                new TemporaryBlockRepository(invalidParent.resolve("temporary.json")),
                Runnable::run, 10, uuid -> worlds.get(uuid).world, this::blockData, false);
        BlockHarness block = world.block(5, 64, 5, Material.COBWEB, COBWEB_DATA);

        assertFalse(service.track(block.block, AIR_DATA, 100L));
        assertFalse(service.persistenceHealthy());
        assertEquals(0, service.count());
        assertEquals(Material.AIR, block.material);
        assertEquals(1L, service.terminalReasonCounts()
                .get(TemporaryBlockService.TerminalReason.PERSISTENCE_ROLLBACK));
    }

    @Test
    void maximumCapacityRejectsAdditionalCoordinateWithoutOverwrite() {
        WorldHarness world = world();
        TemporaryBlockService service = service("capacity.json", Runnable::run, 1);
        BlockHarness first = world.block(6, 64, 6, Material.COBWEB, COBWEB_DATA);
        BlockHarness second = world.block(7, 64, 6, Material.COBWEB, COBWEB_DATA);

        assertTrue(service.track(first.block, AIR_DATA, 100L));
        assertFalse(service.track(second.block, AIR_DATA, 100L));
        assertEquals(1, service.count());
        assertEquals(1, service.diagnostics(0L).capacityCurrent());
        assertEquals(1, service.diagnostics(0L).capacityMaximum());
    }

    @Test
    void rapidlyQueuedPersistenceWritesFinishWithNewestSnapshot() throws Exception {
        WorldHarness world = world();
        QueuedExecutor io = new QueuedExecutor();
        TemporaryBlockService service = service("queued.json", io, 10);
        for (int index = 0; index < 4; index++) {
            BlockHarness block = world.block(index, 80, 8, Material.COBWEB, COBWEB_DATA);
            assertTrue(service.track(block.block, AIR_DATA, 1_000L));
        }

        io.runAll();

        int persistedCount = new TemporaryBlockRepository(
                directory.resolve("queued.json")).load().size();
        assertEquals(4, persistedCount);
        assertTrue(service.persistenceHealthy());
    }

    @Test
    void successfulResetDiscardsOnlyCoordinatesConfirmedAtOriginalData() {
        WorldHarness world = world();
        TemporaryBlockService service = service("reset.json", Runnable::run, 10);
        BlockHarness restored = world.block(8, 64, 8, Material.COBWEB, COBWEB_DATA);
        BlockHarness leftover = world.block(9, 64, 8, Material.COBWEB, COBWEB_DATA);
        assertTrue(service.track(restored.block, AIR_DATA, 100L));
        assertTrue(service.track(leftover.block, AIR_DATA, 100L));
        restored.set(Material.AIR, AIR_DATA);

        assertEquals(1, service.discardResetRestored(entry -> true));
        assertEquals(1, service.count());
        assertEquals(Material.COBWEB, leftover.material);
        service.expireNow(101L);
        assertEquals(Material.AIR, leftover.material);
        assertEquals(0, service.count());
    }

    @Test
    void adjacentAndCrossChunkEntriesRemainIndependent() {
        WorldHarness world = world();
        TemporaryBlockService service = service("boundary.json", Runnable::run, 10);
        BlockHarness west = world.block(15, 64, 0, Material.COBWEB, COBWEB_DATA);
        BlockHarness east = world.block(16, 64, 0, Material.COBWEB, COBWEB_DATA);
        assertTrue(service.track(west.block, AIR_DATA, 10L));
        assertTrue(service.track(east.block, SOURCE_WATER_DATA, 10L));
        world.setChunkLoaded(1, 0, false);

        service.expireNow(11L);
        assertEquals(Material.AIR, west.material);
        assertEquals(Material.COBWEB, east.material);
        assertEquals(1, service.count());

        world.setChunkLoaded(1, 0, true);
        service.processAvailable(world.world, 1, 0, 11L);
        assertEquals(Material.WATER, east.material);
        assertEquals(SOURCE_WATER_DATA, east.data);
        assertEquals(0, service.count());
    }

    @Test
    void everyRemovedEntryHasOneSpecificTerminalReason() {
        WorldHarness world = world();
        TemporaryBlockService service = service("reasons.json", Runnable::run, 10);
        BlockHarness restored = world.block(10, 64, 10, Material.COBWEB, COBWEB_DATA);
        BlockHarness replaced = world.block(11, 64, 10, Material.COBWEB, COBWEB_DATA);
        BlockHarness reset = world.block(12, 64, 10, Material.COBWEB, COBWEB_DATA);
        assertTrue(service.track(restored.block, AIR_DATA, 10L));
        assertTrue(service.track(replaced.block, AIR_DATA, 10L));
        assertTrue(service.track(reset.block, AIR_DATA, 100L));
        replaced.set(Material.STONE, "minecraft:stone");
        reset.set(Material.AIR, AIR_DATA);

        service.discardResetRestored(entry -> entry.x() == 12);
        service.expireNow(11L);

        long terminalTotal = service.terminalReasonCounts().values().stream()
                .mapToLong(Long::longValue).sum();
        assertEquals(3, terminalTotal);
        assertEquals(0, service.count());
    }

    @Test
    void duplicateCoordinateCannotOverwriteOriginalTrackingRecord() {
        WorldHarness world = world();
        TemporaryBlockService service = service("duplicate.json", Runnable::run, 10);
        BlockHarness block = world.block(13, 64, 13, Material.COBWEB, COBWEB_DATA);
        assertTrue(service.track(block.block, AIR_DATA, 10L));
        assertFalse(service.track(block.block, SOURCE_WATER_DATA, 10L));

        service.expireNow(11L);

        assertEquals(Material.AIR, block.material);
        assertEquals(AIR_DATA, block.data);
        assertEquals(0, service.count());
    }

    @Test
    void waterRemovedWebReleasesItsCoordinateWithoutRestoringTheOriginalBlock() {
        WorldHarness world = world();
        TemporaryBlockService service = service("water-removed.json", Runnable::run, 10);
        BlockHarness target = world.block(14, 64, 14, Material.COBWEB, COBWEB_DATA);
        assertTrue(service.track(target.block, AIR_DATA, 60_000L, true));
        Block water = mock(Block.class);
        when(water.getType()).thenReturn(Material.WATER);
        BlockFromToEvent event = mock(BlockFromToEvent.class);
        when(event.getBlock()).thenReturn(water);
        when(event.getToBlock()).thenReturn(target.block);
        Deque<Runnable> deferred = new ArrayDeque<>();
        when(plugin.getServer().getScheduler().runTask(eq(plugin), any(Runnable.class)))
                .thenAnswer(call -> { deferred.add(call.getArgument(1)); return task; });
        service.onWaterFlow(event);
        assertEquals(1, service.count());
        target.set(Material.WATER, SOURCE_WATER_DATA);
        deferred.removeFirst().run();
        assertEquals(Material.WATER, target.material);
        assertEquals(0, service.count());
        target.set(Material.COBWEB, COBWEB_DATA);
        assertTrue(service.track(target.block, SOURCE_WATER_DATA, 70_000L, true));
    }

    @Test
    void waterFlowThatDoesNotRemoveTheWebKeepsItsOriginalRecord() {
        WorldHarness world = world();
        TemporaryBlockService service = service("water-kept.json", Runnable::run, 10);
        BlockHarness target = world.block(15, 64, 15, Material.COBWEB, COBWEB_DATA);
        assertTrue(service.track(target.block, AIR_DATA, 60_000L, true));
        Block water = mock(Block.class);
        when(water.getType()).thenReturn(Material.WATER);
        BlockFromToEvent event = mock(BlockFromToEvent.class);
        when(event.getBlock()).thenReturn(water);
        when(event.getToBlock()).thenReturn(target.block);
        service.onWaterFlow(event);
        assertEquals(1, service.count());
        assertFalse(service.track(target.block, SOURCE_WATER_DATA, 70_000L, true));
    }

    @Test
    void cancelledWaterAndNonWarzoneWebsDoNotScheduleCleanup() {
        WorldHarness world = world();
        TemporaryBlockService service = service("water-scope.json", Runnable::run, 10);
        BlockHarness target = world.block(16, 64, 16, Material.COBWEB, COBWEB_DATA);
        assertTrue(service.track(target.block, AIR_DATA, 60_000L, false));
        Block water = mock(Block.class);
        when(water.getType()).thenReturn(Material.WATER);
        BlockFromToEvent event = mock(BlockFromToEvent.class);
        when(event.getBlock()).thenReturn(water);
        when(event.getToBlock()).thenReturn(target.block);
        when(event.isCancelled()).thenReturn(true);
        service.onWaterFlow(event);
        when(event.isCancelled()).thenReturn(false);
        service.onWaterFlow(event);
        org.mockito.Mockito.verify(plugin.getServer().getScheduler(), org.mockito.Mockito.never())
                .runTask(eq(plugin), any(Runnable.class));
        assertEquals(1, service.count());
    }

    private void assertRestores(String file, String originalData, Material material) {
        WorldHarness world = world();
        TemporaryBlockService service = service(file, Runnable::run, 10);
        BlockHarness block = world.block(20, 64, file.hashCode(), Material.COBWEB,
                COBWEB_DATA);
        assertTrue(service.track(block.block, originalData, 10L));
        service.expireNow(11L);
        assertEquals(material, block.material);
        assertEquals(originalData, block.data);
        assertEquals(0, service.count());
    }

    private TemporaryBlockService service(String file, Executor io, int maximum) {
        return new TemporaryBlockService(plugin,
                new TemporaryBlockRepository(directory.resolve(file)), io, maximum,
                uuid -> {
                    WorldHarness world = worlds.get(uuid);
                    return world == null ? null : world.world;
                }, this::blockData, false);
    }

    private WorldHarness world() {
        WorldHarness world = new WorldHarness();
        worlds.put(world.uuid, world);
        return world;
    }

    private BlockData blockData(String serialized) {
        Material material = Material.valueOf(TemporaryBlockService.materialName(serialized));
        BlockData data = material == Material.WATER ? waterData(serialized) : mock(BlockData.class);
        when(data.getMaterial()).thenReturn(material);
        when(data.getAsString(true)).thenReturn(serialized);
        when(data.matches(any(BlockData.class))).thenAnswer(invocation ->
                invocation.<BlockData>getArgument(0).getMaterial() == material);
        return data;
    }

    private BlockData waterData(String serialized) {
        var data = mock(org.bukkit.block.data.Levelled.class);
        if (serialized.contains("[level="))
            when(data.getLevel()).thenReturn(Integer.parseInt(
                    serialized.substring(serialized.indexOf('=') + 1, serialized.indexOf(']'))));
        return data;
    }

    private final class WorldHarness {
        private final UUID uuid = UUID.randomUUID();
        private final World world = mock(World.class);
        private final Map<String, BlockHarness> blocks = new ConcurrentHashMap<>();
        private final Map<String, Boolean> loadedChunks = new ConcurrentHashMap<>();

        private WorldHarness() {
            when(world.getUID()).thenReturn(uuid);
            when(world.isChunkLoaded(anyInt(), anyInt())).thenAnswer(invocation ->
                    loadedChunks.getOrDefault(chunkKey(invocation.getArgument(0),
                            invocation.getArgument(1)), true));
            when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenAnswer(invocation ->
                    blocks.get(blockKey(invocation.getArgument(0), invocation.getArgument(1),
                            invocation.getArgument(2))).block);
        }

        private BlockHarness block(int x, int y, int z, Material material, String data) {
            BlockHarness block = new BlockHarness(this, x, y, z, material, data);
            blocks.put(blockKey(x, y, z), block);
            return block;
        }

        private void setChunkLoaded(int x, int z, boolean loaded) {
            loadedChunks.put(chunkKey(x, z), loaded);
        }
    }

    private final class BlockHarness {
        private final Block block = mock(Block.class);
        private Material material;
        private String data;

        private BlockHarness(WorldHarness testWorld, int x, int y, int z,
                          Material material, String data) {
            this.material = material;
            this.data = data;
            if (material == Material.STONE || material == Material.FIRE) {
                var chunk = mock(org.bukkit.Chunk.class);
                var container = mock(org.bukkit.persistence.PersistentDataContainer.class);
                var markers = new java.util.concurrent.atomic.AtomicReference<int[]>();
                var type = org.bukkit.persistence.PersistentDataType.INTEGER_ARRAY;
                when(block.getChunk()).thenReturn(chunk);
                when(chunk.getPersistentDataContainer()).thenReturn(container);
                when(container.get(any(), eq(type))).thenAnswer(i -> markers.get());
                when(container.getOrDefault(any(), eq(type), any())).thenAnswer(i ->
                        markers.get() == null ? i.getArgument(2) : markers.get());
                doAnswer(i -> { markers.set(i.getArgument(2)); return null; })
                        .when(container).set(any(), eq(type), any());
                doAnswer(i -> { markers.set(null); return null; }).when(container).remove(any());
            }
            when(block.getWorld()).thenReturn(testWorld.world);
            when(block.getX()).thenReturn(x);
            when(block.getY()).thenReturn(y);
            when(block.getZ()).thenReturn(z);
            when(block.getType()).thenAnswer(ignored -> this.material);
            when(block.getBlockData()).thenAnswer(ignored -> blockData(this.data));
            when(block.getLocation()).thenReturn(new Location(testWorld.world, x, y, z));
            doAnswer(invocation -> {
                BlockData replacement = invocation.getArgument(0);
                this.material = replacement.getMaterial();
                this.data = replacement.getAsString(true);
                return null;
            }).when(block).setBlockData(any(BlockData.class), org.mockito.ArgumentMatchers.anyBoolean());
        }

        private void set(Material material, String data) {
            this.material = material;
            this.data = data;
        }
    }

    private static final class QueuedExecutor implements Executor {
        private final Deque<Runnable> queued = new ArrayDeque<>();

        @Override public void execute(Runnable command) { queued.addLast(command); }

        private void runAll() {
            while (!queued.isEmpty()) queued.removeFirst().run();
        }
    }

    private static String blockKey(int x, int y, int z) { return x + ":" + y + ":" + z; }
    private static String chunkKey(int x, int z) { return x + ":" + z; }
}
