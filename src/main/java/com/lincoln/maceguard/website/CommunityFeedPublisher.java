package com.lincoln.maceguard.website;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

/** One feed: a single read and delivery at a time, and one log line when it starts or stops failing. */
final class CommunityFeedPublisher implements AutoCloseable {
    private final String name;
    private final Consumer<Runnable> async;
    private final Function<String, CompletableFuture<Integer>> send;
    private final Consumer<String> log;
    private final WebsiteReadGate reads = new WebsiteReadGate();
    private volatile boolean closed;
    private volatile boolean failing;
    private CompletableFuture<?> pending;

    CommunityFeedPublisher(String name, Consumer<Runnable> async,
                           Function<String, CompletableFuture<Integer>> send, Consumer<String> log) {
        this.name = name;
        this.async = async;
        this.send = send;
        this.log = log;
    }

    void publish(Callable<String> read) {
        if (closed || pending != null && !pending.isDone() || reads.busy()) return;
        reads.submit(async, () -> {
            try { return read.call(); }
            catch (Exception error) { throw new IllegalStateException(error); }
        }).ifPresent(body -> pending = body.orTimeout(10, TimeUnit.SECONDS).thenCompose(send)
                .whenComplete((status, error) -> finished(error == null && status >= 200 && status < 300)));
    }

    void unavailable() { finished(false); }

    private void finished(boolean delivered) {
        if (closed || failing != delivered) return;
        failing = !delivered;
        log.accept(delivered ? "Website " + name + " export is working again."
                : "Website " + name + " export failed; retrying on each interval.");
    }

    @Override public void close() {
        closed = true;
        if (pending != null) pending.cancel(true);
        reads.close();
    }
}
