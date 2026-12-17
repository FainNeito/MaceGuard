package com.lincoln.maceguard.warzone.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import com.lincoln.maceguard.warzone.restriction.RestrictionTarget;
import com.lincoln.maceguard.warzone.restriction.RestrictionMode;
import com.lincoln.maceguard.warzone.rotation.ModifierSelector;

import static org.junit.jupiter.api.Assertions.*;

class WarzoneControlConfigLoaderTest {
    @TempDir Path directory;

    @Test void bundledSchemaSevenConfigurationIsValid() {
        ValidationResult<WarzoneControlConfig> result = loadDefault();
        assertTrue(result.valid(), result.errors().toString());
        assertEquals(7, result.value().version());
        assertEquals(List.of("cobwebs", "mace-disabled", "spear-disabled"),
                result.value().kits().get("smp").modifierIds());
        assertEquals(List.of("smp", "cart", "mace", "spear-mace"), result.value().schedule().cycle()
                .stream().map(WarzoneControlConfig.Entry::kitId).toList());
    }

    @Test void cartCoverRequiresAnExplicitEntranceReviewAndKeepsLegacyFilesValid() throws IOException {
        YamlConfiguration yaml = defaultYaml();
        yaml.set("cart-cover", null);
        assertFalse(load(yaml.saveToString()).value().cartCover().enabled());
        assertFalse(loadDefault().value().cartCover().enabled());
        yaml.set("cart-cover.enabled", true);
        assertFalse(load(yaml.saveToString()).valid());
        yaml.set("cart-cover.entrance-region-ids", List.of("west-gate"));
        var reviewed = load(yaml.saveToString());
        assertTrue(reviewed.valid(), reviewed.errors().toString());
        assertTrue(reviewed.value().cartCover().enabled());
        assertEquals(List.of("west-gate"), reviewed.value().cartCover().entranceRegionIds());
        for (var invalid : List.of(List.of("west-gate", "west-gate"), List.of("warzone"),
                List.of("spawn"), List.of("market"), List.of("*"))) {
            yaml.set("cart-cover.entrance-region-ids", invalid);
            assertFalse(load(yaml.saveToString()).valid(), invalid.toString());
        }
    }

    @Test void cartCoverLocalCuboidsReplaceOrSupplementWorldGuardMarkersOnlyWhenExplicit() throws IOException {
        var yaml = defaultYaml();
        var first = cuboid("entry", "world", -4, -64, -3, 3, 319, 4);
        yaml.set("cart-cover.entrance-cuboids", List.of(first));
        var off = load(yaml.saveToString());
        assertTrue(off.valid(), off.errors().toString());
        assertFalse(off.value().cartCover().enabled());
        yaml.set("cart-cover.enabled", true);
        yaml.set("cart-cover.entrance-region-ids", List.of());
        var local = load(yaml.saveToString());
        assertTrue(local.valid(), local.errors().toString());
        assertEquals(1, local.value().cartCover().entranceCuboids().size());
        assertEquals("world", local.value().cartCover().entranceCuboids().getFirst().world());
        yaml.set("cart-cover.entrance-region-ids", List.of("existing-gate"));
        var both = load(yaml.saveToString());
        assertTrue(both.valid(), both.errors().toString());
        assertEquals(List.of("existing-gate"), both.value().cartCover().entranceRegionIds());
        yaml.set("cart-cover.entrance-region-ids", List.of("entry"));
        assertFalse(load(yaml.saveToString()).valid());
    }

    @Test void unsafeOrOverlongCartCuboidInputsAreRejected() throws IOException {
        var yaml = defaultYaml();
        yaml.set("cart-cover.enabled", true);
        var first = cuboid("entry", "world", -4, -64, -3, 3, 319, 4);
        var wrongWorld = cuboid("entry", "another_world", -4, -64, -3, 3, 319, 4);
        var reversed = cuboid("entry", "world", -4, 319, -3, 3, -64, 4);
        var outside = cuboid("entry", "world", -30_000_001, -64, -3, 3, 319, 4);
        var badPosition = new java.util.LinkedHashMap<>(first);
        badPosition.put("min", Map.of("x", 0.5, "y", -64, "z", -3));
        var badKey = new java.util.LinkedHashMap<>(first);
        badKey.put("priority", -1000);
        var oversized = new java.util.ArrayList<Map<String, Object>>();
        for (int i = 0; i < 33; i++)
            oversized.add(cuboid("entry-" + i, "world", -4, -64, -3, 3, 319, 4));
        for (Object invalid : List.of(Map.of("entry", first), List.of(wrongWorld), List.of(reversed),
                List.of(outside), List.of(badPosition), List.of(badKey), List.of(first, first), oversized)) {
            yaml.set("cart-cover.entrance-cuboids", invalid);
            assertFalse(load(yaml.saveToString()).valid(), invalid.toString());
        }
    }

    private static Map<String, Object> cuboid(String id, String world, int minX, int minY, int minZ,
                                              int maxX, int maxY, int maxZ) {
        return Map.of("id", id, "world", world, "min", Map.of("x", minX, "y", minY, "z", minZ),
                "max", Map.of("x", maxX, "y", maxY, "z", maxZ));
    }

    @Test void waterLifetimeInheritsCobwebsUnlessOverridden() throws IOException {
        YamlConfiguration yaml = defaultYaml();
        yaml.set("cobwebs.clear-after", "37s");
        var inherited = load(yaml.saveToString());
        assertTrue(inherited.valid(), inherited.errors().toString());
        assertEquals(java.time.Duration.ofSeconds(37),
                inherited.value().gameplay().cobwebs().waterClearAfter());

        yaml.set("cobwebs.water-clear-after", "15s");
        var overridden = load(yaml.saveToString());
        assertTrue(overridden.valid(), overridden.errors().toString());
        assertEquals(java.time.Duration.ofSeconds(15),
                overridden.value().gameplay().cobwebs().waterClearAfter());

        yaml.set("cobwebs.water-clear-after", "0s");
        var invalid = load(yaml.saveToString());
        assertFalse(invalid.valid());
        assertTrue(invalid.errors().stream().anyMatch(e -> e.contains("cobwebs.water-clear-after")));
    }

    @Test void fourScheduledKitsComposeTheRequestedCombatRules() {
        var result = loadDefault();
        assertTrue(result.valid(), result.errors().toString());
        var control = result.value();
        var selector = new ModifierSelector(new java.util.Random(5));
        var pearl = RestrictionTarget.parse("ENDER_PEARL").orElseThrow();
        var wind = RestrictionTarget.parse("WIND_CHARGE").orElseThrow();
        var mace = RestrictionTarget.parse("MACE").orElseThrow();
        assertFalse(control.gameplay().modifiers().get("ender-pearl-disabled").enabled());
        assertFalse(control.gameplay().modifiers().get("ender-pearl-cooldown-5").enabled());
        assertFalse(control.gameplay().modifiers().get("ender-pearl-cooldown-10").enabled());
        for (String id : List.of("smp", "cart", "mace", "spear-mace")) {
            var active = selector.composeExact(control.gameplay(), control.kits().get(id).modifierIds());
            assertEquals(id.equals("smp") || id.equals("cart"), active.cobwebsAllowed(), id);
            assertFalse(active.restrictions().containsKey(pearl), id);
            assertFalse(active.restrictions().containsKey(wind), id);
            assertEquals(id.equals("cart"), active.cartsAllowed(), id);
            assertFalse(active.elytraGlidingAllowed(), id);
            if (id.equals("smp") || id.equals("cart")) {
                assertEquals(RestrictionMode.DISABLED, active.restrictions().get(mace).mode());
            } else {
                assertFalse(active.restrictions().containsKey(mace), id);
            }
            if (id.equals("spear-mace")) {
                assertFalse(active.restrictions().containsKey(RestrictionTarget.SPEAR), id);
            } else {
                assertEquals(RestrictionMode.DISABLED, active.restrictions().get(RestrictionTarget.SPEAR).mode(), id);
            }
            assertFalse(active.restrictions().containsKey(RestrictionTarget.SPEAR_LUNGE), id);
        }
    }

    @Test void schemaSevenRequiresExplicitCombatStasisConfiguration() throws IOException {
        YamlConfiguration yaml = defaultYaml();
        yaml.set("combat", null);
        ValidationResult<WarzoneControlConfig> missingCombat = load(yaml.saveToString());
        assertFalse(missingCombat.valid());
        assertTrue(missingCombat.errors().stream().anyMatch(value ->
                value.contains("combat must be a section in schema 7")));

        yaml = defaultYaml();
        yaml.set("combat.stasis.minimum-age", null);
        ValidationResult<WarzoneControlConfig> missingAge = load(yaml.saveToString());
        assertFalse(missingAge.valid());
        assertTrue(missingAge.errors().stream().anyMatch(value ->
                value.contains("combat.stasis.minimum-age is required")));
    }

    @Test void enabledKitRejectsUnknownModifier() throws IOException {
        ValidationResult<WarzoneControlConfig> result = load(defaultText().replace(
                "      - mace-disabled\n      - spear-disabled", "      - missing-modifier"));
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(value -> value.contains("kits.smp")
                && value.contains("Unknown modifier 'missing-modifier'")));
    }

    @Test void enabledKitRejectsDisabledModifier() throws IOException {
        YamlConfiguration yaml = defaultYaml();
        yaml.set("modifiers.cobwebs.enabled", false);
        ValidationResult<WarzoneControlConfig> result = load(yaml.saveToString());
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(value -> value.contains("kits.smp")
                && value.contains("disabled")));
    }

    @Test void kitRejectsDuplicateModifierEvenWhenCompositionWouldDeduplicate() throws IOException {
        String text = defaultText().replace(
                "      - mace-disabled\n      - spear-disabled", "      - mace-disabled\n      - spear-disabled\n      - cobwebs");
        ValidationResult<WarzoneControlConfig> result = load(text);
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(value -> value.contains("kits.smp.modifiers")
                && value.contains("duplicate")));
    }

    @Test void kitRejectsConflictingMembers() throws IOException {
        String text = defaultText().replace(
                "      - mace-disabled\n      - spear-disabled", "      - mace-disabled\n      - mace-cooldown");
        ValidationResult<WarzoneControlConfig> result = load(text);
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(value -> value.contains("kits.smp")
                && (value.toLowerCase().contains("conflict") || value.toLowerCase().contains("contradictory"))), result.errors().toString());
    }

    @Test void scheduleRejectsDisabledKitReference() throws IOException {
        ValidationResult<WarzoneControlConfig> result = load(defaultText().replace(
                "  smp:\n    enabled: true", "  smp:\n    enabled: false"));
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(value -> value.contains("references disabled kit 'smp'")));
    }

    @Test void scheduleRejectsKitPlusModifiers() throws IOException {
        String text = defaultText().replace(
                "      - type: KIT\n        kit: smp",
                "      - type: KIT\n        kit: smp\n        modifiers: [cobwebs]");
        ValidationResult<WarzoneControlConfig> result = load(text);
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(value -> value.contains("cannot combine a kit with modifiers")));
    }

    @Test void invalidGuiMaterialFailsValidation() throws IOException {
        ValidationResult<WarzoneControlConfig> result = load(defaultText().replace(
                "    icon: GRASS_BLOCK", "    icon: DEFINITELY_NOT_A_MATERIAL"));
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(value -> value.contains("kits.smp.icon")
                && value.contains("valid Bukkit material")));
    }


    @Test void disabledScheduleMayUseAnEmptyCycle() throws IOException {
        String text = emptyCycle(defaultText())
                .replace("  schedule:\n    enabled: true", "  schedule:\n    enabled: false");
        ValidationResult<WarzoneControlConfig> result = load(text);
        assertTrue(result.valid(), result.errors().toString());
        assertFalse(result.value().schedule().enabled());
        assertTrue(result.value().schedule().cycle().isEmpty());
    }

    @Test void enabledScheduleRejectsAnEmptyCycle() throws IOException {
        String text = emptyCycle(defaultText());
        ValidationResult<WarzoneControlConfig> result = load(text);
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(value -> value.contains("cycle must not be empty")));
    }

    @Test void cadenceRejectsValuesOutsideThirtyTwoBitRange() throws IOException {
        ValidationResult<WarzoneControlConfig> result = load(defaultText().replace(
                "      every: 1", "      every: 4294967297"));
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(value -> value.contains(
                "rotation.schedule.cadence.every must be a 32-bit integer")));
    }

    @Test void exactScheduleRejectsWholeSpearDisableCombinedWithLungeCooldown() throws IOException {
        String text = defaultText().replace(
                "      - type: KIT\n        kit: spear-mace",
                "      - type: MODIFIERS\n        modifiers:\n          - spear-disabled\n          - lunge-cooldown-10");
        ValidationResult<WarzoneControlConfig> result = load(text);
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(value -> value.contains("cycle")
                && (value.toLowerCase().contains("conflict") || value.toLowerCase().contains("contradictory"))), result.errors().toString());
    }

    private String emptyCycle(String text) {
        int start = text.indexOf("    cycle:\n");
        int end = text.indexOf("  selection:\n", start);
        assertTrue(start >= 0 && end > start, "Default schedule cycle must be present.");
        return text.substring(0, start) + "    cycle: []\n" + text.substring(end);
    }

    private YamlConfiguration defaultYaml() {
        return YamlConfiguration.loadConfiguration(
                Path.of("src", "main", "resources", "warzone.yml").toFile());
    }

    private ValidationResult<WarzoneControlConfig> loadDefault() {
        return new WarzoneControlConfigLoader().load(
                Path.of("src", "main", "resources", "warzone.yml"));
    }

    private String defaultText() throws IOException {
        return Files.readString(Path.of("src", "main", "resources", "warzone.yml")).replace("\r\n", "\n");
    }

    private ValidationResult<WarzoneControlConfig> load(String text) throws IOException {
        Path file = directory.resolve("warzone-" + System.nanoTime() + ".yml");
        Files.writeString(file, text);
        return new WarzoneControlConfigLoader().load(file);
    }
}
