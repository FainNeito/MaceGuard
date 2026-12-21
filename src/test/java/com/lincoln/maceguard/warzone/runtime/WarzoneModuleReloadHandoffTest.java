package com.lincoln.maceguard.warzone.runtime;

import com.lincoln.maceguard.temporary.TemporaryBlockService;
import com.lincoln.maceguard.warzone.config.WarzoneConfig;
import com.lincoln.maceguard.warzone.config.WarzoneControlConfig;
import com.lincoln.maceguard.warzone.rotation.ActiveSelection;
import com.lincoln.maceguard.warzone.rotation.RotationManager;
import com.lincoln.maceguard.warzone.rotation.SelectionSourceType;
import org.bukkit.Server;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WarzoneModuleReloadHandoffTest {
    @TempDir Path directory;

    @Test void oldCleanupFailuresCannotRestoreOldRuntimeAuthority() {
        JavaPlugin plugin = mock(JavaPlugin.class);
        TemporaryBlockService temporaryBlocks = mock(TemporaryBlockService.class);
        Logger logger = mock(Logger.class);
        when(plugin.getDataFolder()).thenReturn(directory.toFile());
        when(plugin.getLogger()).thenReturn(logger);
        WarzoneModule module = new WarzoneModule(plugin, temporaryBlocks,
                Runnable::run, Clock.systemUTC(), null, null);
        WarzoneRuntime old = mock(WarzoneRuntime.class);
        WarzoneRuntime replacement = mock(WarzoneRuntime.class);
        doThrow(new IllegalStateException("shutdown failed")).when(old).shutdown(false);
        doThrow(new IllegalStateException("cobweb cleanup failed")).when(old).clearTrackedCobwebs();

        assertDoesNotThrow(() -> module.activateReplacement(old, replacement, true));

        assertSame(replacement, module.runtime());
        verify(old).releaseReloadState();
        verify(old).shutdown(false);
        verify(old).clearTrackedCobwebs();
        verify(replacement).reconcileVisualCooldowns();
        verify(logger).severe(contains("Previous Warzone runtime cleanup failed"));
        verify(logger).severe(contains("Previous Warzone cobweb cleanup failed"));
    }

    @Test void cartFireRetiresOnScopeLossAndSameModifiersUnderAnotherSource() {
        JavaPlugin plugin = mock(JavaPlugin.class);
        TemporaryBlockService blocks = mock(TemporaryBlockService.class);
        var scheduler = mock(BukkitScheduler.class);
        var server = mock(Server.class);
        when(plugin.getDataFolder()).thenReturn(directory.toFile());
        when(plugin.getLogger()).thenReturn(Logger.getLogger("WarzoneCartFireTest"));
        when(plugin.getServer()).thenReturn(server);
        when(server.getScheduler()).thenReturn(scheduler);
        when(scheduler.runTaskTimer(eq(plugin), any(Runnable.class), eq(1L), eq(1L)))
                .thenReturn(mock(BukkitTask.class));
        var module = new WarzoneModule(plugin, blocks, Runnable::run, Clock.systemUTC(), null, null);
        var runtime = mock(WarzoneRuntime.class);
        var rotations = mock(RotationManager.class);
        var config = mock(WarzoneControlConfig.class);
        var effects = new WarzoneConfig.ActiveSet(List.of("carts"), "Cart", "Cart",
                Set.of(WarzoneConfig.Effect.CARTS), Map.of());
        var namedCart = new ActiveSelection(SelectionSourceType.KIT, "cart", effects, true);
        when(config.cartCover()).thenReturn(new WarzoneControlConfig.CartCover(false, List.of()));
        when(runtime.controlConfig()).thenReturn(config);
        when(runtime.gameplayScopeActive()).thenReturn(true);
        when(runtime.rotations()).thenReturn(rotations);
        when(rotations.active()).thenReturn(effects);
        when(rotations.activeSelection()).thenReturn(namedCart);
        module.activateReplacement(null, runtime, false);
        verify(blocks).clearCartFire();
        clearInvocations(blocks);

        var cartCleanup = mock(Runnable.class);
        module.bindCartCleanup(cartCleanup, () -> {});
        var tick = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).runTaskTimer(eq(plugin), tick.capture(), eq(1L), eq(1L));
        assertTrue(module.cartFireActive());
        assertFalse(module.cartCoverActive());
        when(rotations.activeSelection()).thenReturn(
                new ActiveSelection(SelectionSourceType.CUSTOM_OVERRIDE, "cart", effects, true));
        tick.getValue().run();
        assertFalse(module.cartFireActive());
        verify(blocks).clearCartFire();
        // RotationManager publishes this separately from the cover/fire maintenance tick.
        @SuppressWarnings("unchecked")
        var roundChange = (ArgumentCaptor<java.util.function.Consumer<WarzoneConfig.ActiveSet>>)
                (ArgumentCaptor<?>) ArgumentCaptor.forClass(java.util.function.Consumer.class);
        verify(rotations).onRoundChange(roundChange.capture());
        roundChange.getValue().accept(effects);
        verify(cartCleanup).run();

        when(rotations.activeSelection()).thenReturn(namedCart);
        tick.getValue().run();
        when(runtime.gameplayScopeActive()).thenReturn(false);
        tick.getValue().run();
        assertFalse(module.cartFireActive());
        verify(blocks, times(2)).clearCartFire();
    }
}
