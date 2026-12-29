package com.lincoln.maceguard.website;

import com.google.gson.Gson;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PublicCommunityFeedsTest {
    private static final long NOW = Instant.parse("2026-12-29T07:00:00Z").toEpochMilli();
    public record Restriction(List<UUID> getList) { }
    public record Setter(double getAmount, List<String> getItems, Restriction getWhitelist, String getName) { }
    public record Bounty(UUID getUUID, String getName, List<Setter> getSetters) { }

    private static Setter open(double gold) { return new Setter(gold, List.of(), new Restriction(List.of()), "secret-setter"); }
    private static List<?> items(Map<String, Object> feed) { return (List<?>) feed.get("items"); }

    @Test void bountiesAddUpOpenGoldOnlyAndNeverNameTheSetter() throws Exception {
        var restricted = new Setter(500, List.of(), new Restriction(List.of(UUID.randomUUID())), "secret-setter");
        var item = new Setter(900, List.of("sword"), new Restriction(List.of()), "secret-setter");
        var target = UUID.randomUUID();
        var feed = PublicCommunityFeeds.bounties(List.of(
                new Bounty(target, "*Fains_Mom", List.of(open(100), open(50.5), restricted, item)),
                new Bounty(UUID.randomUUID(), "OnlyRestricted", List.of(restricted))), NOW);
        assertEquals(List.of(Map.of("id", target.toString(), "name", "*Fains_Mom", "gold", 150.5, "state", "open")), items(feed));
        assertEquals("2026-12-29T07:00:00Z", feed.get("generatedAt"));
        assertFalse(new Gson().toJson(feed).contains("secret-setter"));
    }

    @Test void damagedBountiesStopTheExportInsteadOfPublishingWrongTotals() {
        for (double gold : new double[] {-1, Double.NaN, Double.POSITIVE_INFINITY})
            assertThrows(IllegalArgumentException.class, () -> PublicCommunityFeeds.bounties(
                    List.of(new Bounty(UUID.randomUUID(), "Player", List.of(open(gold)))), NOW));
        assertThrows(ReflectiveOperationException.class, () -> PublicCommunityFeeds.bounties(List.of("unknown"), NOW));
    }

    @Test void noBountiesIsAnEmptyList() throws Exception {
        assertEquals(List.of(), items(PublicCommunityFeeds.bounties(List.of(), NOW)));
    }

    @Test void votesKeepOnlyNamesAndCountsForTheCurrentMonth() {
        var row = Map.of("name", "Timbob82", "votes", 46, "uuid", "private");
        var source = Map.of("month", "2026-12", "items", List.of(row),
                "history", List.of(Map.of("month", "2026-11", "items", List.of(row))));
        var feed = PublicCommunityFeeds.votes(source, NOW);
        assertEquals(List.of(Map.of("name", "Timbob82", "votes", 46L)), items(feed));
        assertEquals(List.of(Map.of("month", "2026-11", "items", items(feed))), feed.get("history"));
        assertFalse(feed.toString().contains("private"));
        assertThrows(IllegalArgumentException.class, () -> PublicCommunityFeeds.votes(source,
                Instant.parse("2027-01-01T00:00:00Z").toEpochMilli()));
        assertThrows(IllegalArgumentException.class, () -> PublicCommunityFeeds.votes(null, NOW));
    }

    @Test void aFailingFeedIsLoggedOnceAndOnceMoreWhenItRecovers() {
        var log = new ArrayList<String>();
        var status = new int[] {401};
        var publisher = new CommunityFeedPublisher("vote", Runnable::run,
                body -> CompletableFuture.completedFuture(status[0]), log::add);
        publisher.publish(() -> "{}");
        publisher.publish(() -> { throw new java.io.IOException("closed"); });
        assertEquals(1, log.size());
        status[0] = 200;
        publisher.publish(() -> "{}");
        publisher.publish(() -> "{}");
        assertEquals(List.of("Website vote export failed; retrying on each interval.",
                "Website vote export is working again."), log);
        publisher.close();
        publisher.publish(() -> fail("closed feeds must not read"));
    }

    @Test void aFeedNeverStartsASecondDeliveryWhileOneIsRunning() {
        var bodies = new ArrayList<String>();
        var delivery = new CompletableFuture<Integer>();
        var publisher = new CommunityFeedPublisher("bounty", Runnable::run,
                body -> { bodies.add(body); return delivery; }, message -> { });
        publisher.publish(() -> "first");
        publisher.publish(() -> "second");
        assertEquals(List.of("first"), bodies);
        delivery.complete(200);
        publisher.publish(() -> "third");
        assertEquals(List.of("first", "third"), bodies);
    }
}
