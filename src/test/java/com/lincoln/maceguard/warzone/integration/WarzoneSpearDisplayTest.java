package com.lincoln.maceguard.warzone.integration;

import com.lincoln.maceguard.warzone.command.WarzoneCommand;
import com.lincoln.maceguard.warzone.config.WarzoneConfig;
import com.lincoln.maceguard.warzone.config.WarzoneControlConfigLoader;
import com.lincoln.maceguard.warzone.rotation.ModifierSelector;
import com.lincoln.maceguard.warzone.rotation.RotationManager;
import com.lincoln.maceguard.warzone.runtime.WarzoneModule;
import com.lincoln.maceguard.warzone.runtime.WarzoneRuntime;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Path;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WarzoneSpearDisplayTest {
    @ParameterizedTest
    @CsvSource({
            "smp,        true,  Disabled, <red>,       true",
            "cart,       true,  Disabled, <red>,       true",
            "mace,       true,  Disabled, <red>,       true",
            "spear-mace, true,  Allowed,  <green>,     false",
            "cart,       false, Inactive, <dark_gray>, false"
    })
    void hologramAndItemsAgreeForBundledKits(String kit, boolean scope, String expected,
                                            String color, String disabled) {
        var result = new WarzoneControlConfigLoader().load(Path.of("src/main/resources/warzone.yml"));
        assertTrue(result.valid(), result.errors().toString());
        var control = result.value();
        WarzoneConfig.ActiveSet active = new ModifierSelector(new Random(5)).composeExact(
                control.gameplay(), control.kits().get(kit).modifierIds());
        WarzoneRuntime runtime = mock(WarzoneRuntime.class);
        RotationManager rotations = mock(RotationManager.class);
        when(runtime.rotations()).thenReturn(rotations);
        when(runtime.config()).thenReturn(control.gameplay());
        when(runtime.gameplayScopeActive()).thenReturn(scope);
        when(rotations.active()).thenReturn(active);
        var expansion = new WarzonePlaceholderExpansion(mock(Plugin.class), () -> runtime);

        WarzoneModule module = mock(WarzoneModule.class);
        when(module.runtime()).thenReturn(runtime);
        CommandSender sender = mock(CommandSender.class);
        when(sender.hasPermission("warzonerotator.command.items")).thenReturn(true);
        new WarzoneCommand(module).onCommand(sender, null, "warzone", new String[]{"items"});

        assertAll(
                () -> assertEquals(expected, expansion.onRequest(null, "spear_status")),
                () -> assertEquals(expected, expansion.onRequest(null, "spear_lunge_status")),
                () -> assertEquals(expected, expansion.onRequest(null, "spear_damage_status")),
                () -> assertEquals(disabled, expansion.onRequest(null, "spear_lunge_disabled")),
                () -> verify(module).send(eq(sender), contains("Spear Lunge: " + color + expected)),
                () -> verify(module).send(eq(sender), contains("Spear damage: " + color + expected)));
    }
}
