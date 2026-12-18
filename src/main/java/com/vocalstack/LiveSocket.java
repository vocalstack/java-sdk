package com.vocalstack;

import java.time.Duration;
import java.util.Iterator;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;

public final class LiveSocket implements AutoCloseable, Iterable<String> {
    private final WsConn conn;
    private volatile boolean closed;
    private volatile boolean ended;
    private volatile int closeCode = -1;
    private volatile String closeReason = "";

    private LiveSocket(WsConn conn) {
        this.conn = conn;
    }

    static CompletableFuture<LiveSocket> open(Transport t, String url, Map<String, String> headers) {
        CompletableFuture<WsConn> f = WsConn.open(t.http, url, headers, Duration.ofSeconds(30));
        CompletableFuture<LiveSocket> out = new CompletableFuture<>();
        out.whenComplete((v, e) -> {
            if (out.isCancelled()) {
                f.cancel(true);
            }
        });
        f.whenComplete((c, err) -> {
            if (err != null) {
                out.completeExceptionally(WsConn.refusal(err, 30));
            } else {
                out.complete(new LiveSocket(c));
            }
        });
        return out;
    }

    public @Nullable String receive() {
        while (true) {
            String s = receive(Duration.ofSeconds(1));
            if (s != null || ended || closed) {
                return s;
            }
        }
    }

    public @Nullable String receive(Duration timeout) {
        if (ended) {
            return null;
        }
        long until = System.nanoTime() + timeout.toNanos();
        while (true) {
            long left = until - System.nanoTime();
            WsConn.In in;
            try {
                in = left <= 0 ? conn.inbox.poll() : conn.inbox.poll(left, TimeUnit.NANOSECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new java.util.concurrent.CancellationException("interrupted");
            }
            if (in == null) {
                return null;
            }
            if (in instanceof WsConn.Text t) {
                return t.text();
            }
            if (in instanceof WsConn.Binary) {
                continue;
            }
            if (in instanceof WsConn.Closed c) {
                closeCode = c.code();
                closeReason = c.reason();
            }
            ended = true;
            return null;
        }
    }

    public byte @Nullable [] receiveBinary(Duration timeout) {
        WsConn.In in = conn.poll(timeout.toNanos());
        if (in instanceof WsConn.Binary b) {
            return b.data();
        }
        if (in instanceof WsConn.Text t) {
            conn.inbox.addFirst(t);
        } else if (in != null) {
            conn.inbox.addFirst(in);
        }
        return null;
    }

    public boolean send(String text) {
        return conn.trySendText(text);
    }

    public boolean isOpen() {
        return !ended && !closed;
    }

    public int closeCode() {
        return closeCode;
    }

    public String closeReason() {
        return closeReason;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        conn.close();
    }

    @Override
    public Iterator<String> iterator() {
        return new Iterator<>() {
            private @Nullable String pending;

            @Override
            public boolean hasNext() {
                if (pending != null) {
                    return true;
                }
                pending = receive();
                return pending != null;
            }

            @Override
            public String next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                String s = Objects.requireNonNull(pending);
                pending = null;
                return s;
            }
        };
    }
}
