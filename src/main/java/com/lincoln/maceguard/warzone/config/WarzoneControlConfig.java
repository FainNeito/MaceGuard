package com.lincoln.maceguard.warzone.config;

import com.lincoln.maceguard.warzone.rotation.ActiveSelection;
import com.lincoln.maceguard.warzone.rotation.SelectionSourceType;
import org.bukkit.Material;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;

/** Complete schema-7 configuration: gameplay modifiers plus operator-facing kits and cycle. */
public record WarzoneControlConfig(
        int version,
        WarzoneConfig gameplay,
        Map<String, Kit> kits,
        Schedule schedule,
        Gui gui,
        CartCover cartCover
) {
    public static final int VERSION = 7;

    public WarzoneControlConfig {
        kits = Map.copyOf(kits);
    }

    public WarzoneControlConfig(int version, WarzoneConfig gameplay, Map<String, Kit> kits,
                                Schedule schedule, Gui gui) {
        this(version, gameplay, kits, schedule, gui, new CartCover(false, List.of()));
    }

    public record CartCover(boolean enabled, List<String> entranceRegionIds, List<EntranceCuboid> entranceCuboids) {
        public CartCover {
            entranceRegionIds = List.copyOf(entranceRegionIds);
            entranceCuboids = List.copyOf(entranceCuboids);
        }

        public CartCover(boolean enabled, List<String> entranceRegionIds) {
            this(enabled, entranceRegionIds, List.of());
        }

        public boolean active(ActiveSelection selection) {
            return enabled && (!entranceRegionIds.isEmpty() || !entranceCuboids.isEmpty()) && selection != null
                    && selection.sourceType() == SelectionSourceType.KIT
                    && "cart".equals(selection.sourceId()) && selection.activeSet().cartsAllowed();
        }
    }

    /** A local veto volume, not a WorldGuard region or a permission grant. Inclusive block coordinates. */
    public record EntranceCuboid(String id, String world, BlockPoint min, BlockPoint max) {
        public boolean fitsHeight(int minHeight, int maxHeightExclusive) {
            return min.y() >= minHeight && max.y() < maxHeightExclusive;
        }

        public boolean intersects(int x, int y, int z, int margin) {
            int vertical = margin == 0 ? 0 : 1;
            return spans(x, margin, min.x(), max.x()) && spans(y, vertical, min.y(), max.y())
                    && spans(z, margin, min.z(), max.z());
        }

        private static boolean spans(int center, int margin, int min, int max) {
            return (long) center - margin <= max && (long) center + margin >= min;
        }
    }

    public record BlockPoint(int x, int y, int z) {
        public boolean atOrBefore(BlockPoint other) {
            return x <= other.x && y <= other.y && z <= other.z;
        }

        public boolean horizontallyBounded() {
            return Math.abs((long) x) <= 30_000_000L && Math.abs((long) z) <= 30_000_000L;
        }
    }

    public record Kit(
            String id,
            boolean enabled,
            String displayName,
            String description,
            Material icon,
            List<String> modifierIds
    ) {
        public Kit {
            modifierIds = List.copyOf(modifierIds);
        }
    }

    public record Schedule(
            boolean enabled,
            ZoneId timezone,
            LocalDate anchorDate,
            LocalTime time,
            Cadence cadence,
            List<Entry> cycle
    ) {
        public Schedule {
            cycle = List.copyOf(cycle);
        }
    }

    public record Cadence(int every, CadenceUnit unit) { }

    public enum CadenceUnit { DAYS, WEEKS, MONTHS }

    public record Entry(EntryType type, String kitId, List<String> modifierIds) {
        public Entry {
            modifierIds = List.copyOf(modifierIds);
        }

        public static Entry random() { return new Entry(EntryType.RANDOM, null, List.of()); }
        public static Entry kit(String id) { return new Entry(EntryType.KIT, id, List.of()); }
        public static Entry modifiers(List<String> ids) {
            return new Entry(EntryType.MODIFIERS, null, ids);
        }
        public static Entry none() { return new Entry(EntryType.NONE, null, List.of()); }
    }

    public enum EntryType { RANDOM, KIT, MODIFIERS, NONE }

    public record Gui(boolean showDisabledKits, int sessionTimeoutSeconds) { }

    /** Compatibility wrapper for tests and callers that still construct schema-5 gameplay directly. */
    public static WarzoneControlConfig legacy(WarzoneConfig gameplay) {
        DayOfWeek day = gameplay.schedule().day();
        LocalDate referenceMonday = LocalDate.of(1970, 1, 5);
        LocalDate anchor = referenceMonday.with(TemporalAdjusters.nextOrSame(day));
        Schedule schedule = new Schedule(true, gameplay.schedule().timezone(), anchor,
                gameplay.schedule().time(), new Cadence(1, CadenceUnit.WEEKS),
                List.of(Entry.random()));
        return new WarzoneControlConfig(VERSION, gameplay, Map.of(), schedule,
                new Gui(false, 60));
    }
}
