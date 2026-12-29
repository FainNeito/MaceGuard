package com.lincoln.maceguard.warzone.runtime;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class KothRotationTest {
    @Test void missingKitKeepsWeeklyRulesForAllDays() {
        var rules = new KothRotation<String>(id -> {
            if (id.equals("mace")) throw new IllegalArgumentException();
            return id;
        });
        assertFalse(rules.ready());
        assertEquals("weekly", rules.resolve("cart", "weekly"));
    }

    @Test void localOnlyAndNeverChangesWeeklySelection() {
        var rules = new KothRotation<String>(id -> "local-" + id);
        assertEquals("weekly", rules.resolve(null, "weekly"));
        assertEquals("local-cart", rules.resolve("cart", "weekly"));
        assertEquals("new-weekly", rules.resolve(null, "new-weekly"));
        assertEquals("weekly", rules.resolve("unknown", "weekly"));
    }
}
