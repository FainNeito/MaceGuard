package com.lincoln.maceguard.warzone.runtime;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Immutable kit previews scoped to a single runtime. Never writes the rotation store. */
final class KothRotation<T> {
    private final Map<String, T> kits;

    KothRotation(Function<String, T> preview) {
        Map<String, T> values = new HashMap<>();
        for (String id : Set.of("smp", "cart", "mace", "spear-mace")) {
            try {
                values.put(id, preview.apply(id));
            } catch (IllegalArgumentException unavailable) {
                // Legacy configurations may have no named kits.
            }
        }
        kits = Map.copyOf(values);
    }

    boolean ready() { return kits.size() == 4; }

    T resolve(String id, T weekly) {
        return id == null || !ready() ? weekly : kits.getOrDefault(id, weekly);
    }
}
