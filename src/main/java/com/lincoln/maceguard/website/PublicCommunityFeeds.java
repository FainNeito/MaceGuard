package com.lincoln.maceguard.website;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.plugin.Plugin;

/** Public bounty and vote data for the website. Setters, restricted and item bounties never leave the server. */
public final class PublicCommunityFeeds {
    private static final int MAX_BOUNTIES = 1000;
    private static final int MAX_SETTERS = 10_000;
    private static final double MAX_GOLD = 1e12;

    private PublicCommunityFeeds() { }

    /** Call on the server thread. NotBounties leaves its hidden names out of the public list. */
    static Map<String, Object> captureBounties(Plugin notBounties, long now) throws ReflectiveOperationException {
        Class<?> manager = Class.forName("me.jadenp.notbounties.utils.BountyManager", true,
                notBounties.getClass().getClassLoader());
        return bounties(collection(manager.getMethod("getPublicBounties", int.class).invoke(null, -1)), now);
    }

    static Map<String, Object> bounties(Collection<?> source, long now) throws ReflectiveOperationException {
        if (source.size() > MAX_BOUNTIES) throw new IllegalArgumentException("Too many bounties");
        var items = new ArrayList<Map<String, Object>>();
        int settersRead = 0;
        for (Object bounty : source) {
            var setters = collection(read(bounty, "getSetters"));
            settersRead += setters.size();
            if (settersRead > MAX_SETTERS) throw new IllegalArgumentException("Too many bounty setters");
            publicBounty(bounty, setters).ifPresent(items::add);
        }
        return Map.of("kind", "bounties", "schemaVersion", 1, "generatedAt", Instant.ofEpochMilli(now).toString(),
                "limited", true, "source", "server_export", "items", List.copyOf(items));
    }

    private static Optional<Map<String, Object>> publicBounty(Object bounty, Collection<?> setters)
            throws ReflectiveOperationException {
        double gold = 0;
        for (Object setter : setters) gold += publicGold(setter);
        if (!Double.isFinite(gold) || gold > MAX_GOLD) throw new IllegalArgumentException("Invalid bounty total");
        if (gold <= 0) return Optional.empty();
        if (!(read(bounty, "getUUID") instanceof UUID id)
                || !(read(bounty, "getName") instanceof String name) || name.isBlank() || name.length() > 80)
            throw new IllegalArgumentException("Invalid bounty target");
        return Optional.of(Map.of("id", id.toString(), "name", name, "gold", gold, "state", "open"));
    }

    private static double publicGold(Object setter) throws ReflectiveOperationException {
        // A list on a bounty restricts who can claim it, whether it allows or blocks players.
        Object restriction = read(setter, "getWhitelist");
        if (!collection(read(restriction, "getList")).isEmpty() || !collection(read(setter, "getItems")).isEmpty())
            return 0;
        if (!(read(setter, "getAmount") instanceof Number amount) || !Double.isFinite(amount.doubleValue())
                || amount.doubleValue() < 0) throw new IllegalArgumentException("Invalid bounty amount");
        return amount.doubleValue();
    }

    /** Reads the vote database, so call it off the server thread. */
    static Map<String, Object> captureVotes(Plugin votes, long now) throws ReflectiveOperationException {
        return votes(votes.getClass().getMethod("websiteMonthlyVotes", long.class).invoke(votes, now), now);
    }

    static Map<String, Object> votes(Object source, long now) {
        if (!(source instanceof Map<?, ?> standings) || !(standings.get("month") instanceof String month))
            throw new IllegalArgumentException("Invalid vote standings");
        String generatedAt = Instant.ofEpochMilli(now).toString();
        if (!generatedAt.startsWith(month + "-")) throw new IllegalArgumentException("Vote standings are for another month");
        var history = new ArrayList<Map<String, Object>>();
        for (Object past : collection(standings.get("history"))) {
            if (!(past instanceof Map<?, ?> record) || !(record.get("month") instanceof String pastMonth))
                throw new IllegalArgumentException("Invalid vote history");
            history.add(Map.of("month", pastMonth, "items", voters(record.get("items"))));
        }
        return Map.of("kind", "monthly-votes", "generatedAt", generatedAt, "month", month,
                "items", voters(standings.get("items")), "history", List.copyOf(history));
    }

    private static List<Map<String, Object>> voters(Object source) {
        var rows = new ArrayList<Map<String, Object>>();
        for (Object value : collection(source)) {
            if (!(value instanceof Map<?, ?> row) || !(row.get("name") instanceof String name)
                    || !(row.get("votes") instanceof Number count)) throw new IllegalArgumentException("Invalid voter");
            rows.add(Map.of("name", name, "votes", count.longValue()));
        }
        return List.copyOf(rows);
    }

    private static Object read(Object target, String getter) throws ReflectiveOperationException {
        return target.getClass().getMethod(getter).invoke(target);
    }

    private static Collection<?> collection(Object value) {
        if (value instanceof Collection<?> values) return values;
        throw new IllegalArgumentException("Expected a list");
    }
}
