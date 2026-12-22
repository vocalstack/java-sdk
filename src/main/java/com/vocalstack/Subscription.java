package com.vocalstack;

import com.fasterxml.jackson.databind.JsonNode;
import com.vocalstack.model.SegmentView;
import com.vocalstack.model.SentenceView;
import com.vocalstack.model.ServerFrame;
import com.vocalstack.model.SubscriberFrame;
import com.vocalstack.model.TranscriptSnapshot;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

public final class Subscription implements AutoCloseable, Iterable<Subscription.Event> {
    public static final String CATCH_UP_FAILED = "catch-up failed";
    static final long[] CATCH_UP_WAITS_MS = {1_000, 2_000, 4_000, 8_000, 16_000, 30_000};
    static final long CATCH_UP_GIVE_UP_MS = 60_000;
    static final int MOST_HELD = 5_000;
    static final long READY_MS = 15_000;
    private static final Object END = new Object();

    public sealed interface Event permits Snapshot, Frame, Audio, Closed {
    }

    public record Snapshot(TranscriptSnapshot snapshot, String reason) implements Event {
    }

    public record Frame(String type, @Nullable Long seq, String json) implements Event {
        public @Nullable ServerFrame serverFrame() {
            return Frames.parseServerFrame(json);
        }

        public @Nullable SubscriberFrame subscriberFrame() {
            return Frames.parseSubscriberFrame(json);
        }

        public Map<String, Object> fields() {
            return Frames.parseJson(json);
        }
    }

    public record Audio(byte[] bytes) implements Event {
    }

    public record Closed(@Nullable String reason) implements Event {
    }

    public static final class Options {
        private @Nullable String lang;
        private @Nullable ListenerAccess access;
        private boolean asOwner = true;
        private boolean audio;
        private boolean background;
        private @Nullable Long since;

        public static Options create() {
            return new Options();
        }

        public Options lang(@Nullable String lang) {
            this.lang = lang;
            return this;
        }

        public Options access(@Nullable ListenerAccess access) {
            this.access = access;
            return this;
        }

        public Options asOwner(boolean asOwner) {
            this.asOwner = asOwner;
            return this;
        }

        public Options audio(boolean audio) {
            this.audio = audio;
            return this;
        }

        public Options background(boolean background) {
            this.background = background;
            return this;
        }

        public Options since(@Nullable Long since) {
            this.since = since;
            return this;
        }

        @Nullable String lang() {
            return lang;
        }

        @Nullable ListenerAccess access() {
            return access;
        }

        boolean asOwner() {
            return asOwner;
        }
    }

    private record Held(@Nullable Long seq, String type, String json) {
    }

    private final String transcriptionId;
    private final WsConn conn;
    private final Function<@Nullable Long, TranscriptSnapshot> snap;
    private final LinkedBlockingQueue<Object> queue = new LinkedBlockingQueue<>();
    private final Object mu = new Object();
    private long cursor = -1;
    private @Nullable TranscriptSnapshot snapshot;
    private List<String> sealed = List.of();
    private volatile boolean closed;
    private boolean saidClosed;
    private @Nullable List<Held> buffering = new ArrayList<>();
    private boolean endPushed;
    private boolean endSeen;
    private boolean gone;
    private @Nullable String goneWhy;

    private Subscription(String transcriptionId, WsConn conn, Function<@Nullable Long, TranscriptSnapshot> snap) {
        this.transcriptionId = transcriptionId;
        this.conn = conn;
        this.snap = snap;
    }

    static Subscription open(Transport t, String transcriptionId, String url, Map<String, String> headers, Options opts, Function<@Nullable Long, TranscriptSnapshot> snap) {
        WsConn conn;
        try {
            conn = Futures.await(WsConn.open(t.http, url, headers, Duration.ofSeconds(30)));
        } catch (RuntimeException e) {
            throw WsConn.refusal(e, 30);
        }
        Subscription sub = new Subscription(transcriptionId, conn, snap);
        try {
            sub.ready();
            if (opts.audio) {
                sub.setAudio(true);
            }
            if (opts.background) {
                sub.setBackground(true);
            }
            if (opts.since != null && opts.since >= 0) {
                synchronized (sub.mu) {
                    sub.cursor = opts.since;
                }
                sub.resnapshot("gap");
                if (sub.snapshot() == null) {
                    throw new VocalStackException("engine_unavailable", "socket closed before the catch-up", true);
                }
            } else {
                sub.resnapshot("initial");
            }
            Thread reader = new Thread(sub::read, "vocalstack-subscription-" + transcriptionId);
            reader.setDaemon(true);
            reader.start();
        } catch (RuntimeException e) {
            sub.close();
            throw e;
        }
        return sub;
    }

    private void ready() {
        long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(READY_MS);
        while (true) {
            long left = until - System.nanoTime();
            if (left <= 0) {
                throw new VocalStackException("engine_unavailable", "no subscribe.ready", true);
            }
            WsConn.In in = conn.poll(left);
            if (in == null) {
                continue;
            }
            if (in instanceof WsConn.Binary b) {
                push(new Audio(b.data()));
                continue;
            }
            if (in instanceof WsConn.Closed || in instanceof WsConn.Failed) {
                String reason = in instanceof WsConn.Closed c ? c.reason() : null;
                sayClosed(reason);
                closed = true;
                pushEnd();
                throw new VocalStackException("engine_unavailable", "socket closed before subscribe.ready", true);
            }
            String text = ((WsConn.Text) in).text();
            JsonNode frame = Frames.tree(text);
            if (frame == null) {
                continue;
            }
            if ("subscribe.ready".equals(frame.get("type").asText())) {
                List<String> keys = new ArrayList<>();
                JsonNode s = frame.get("sealed");
                if (s != null && s.isArray()) {
                    for (JsonNode k : s) {
                        if (k.isTextual()) {
                            keys.add(k.asText());
                        }
                    }
                }
                synchronized (mu) {
                    sealed = Collections.unmodifiableList(keys);
                }
                return;
            }
            onFrame(frame, text);
        }
    }

    private void read() {
        while (!closed) {
            WsConn.In in = conn.poll(TimeUnit.SECONDS.toNanos(1));
            if (in == null) {
                continue;
            }
            if (in instanceof WsConn.Binary b) {
                push(new Audio(b.data()));
                continue;
            }
            if (in instanceof WsConn.Closed || in instanceof WsConn.Failed) {
                String reason = in instanceof WsConn.Closed c ? c.reason() : null;
                boolean now;
                synchronized (mu) {
                    gone = true;
                    goneWhy = reason;
                    now = buffering == null;
                }
                if (now) {
                    sayClosed(reason);
                    closed = true;
                    pushEnd();
                }
                return;
            }
            String text = ((WsConn.Text) in).text();
            JsonNode frame = Frames.tree(text);
            if (frame != null) {
                onFrame(frame, text);
            }
        }
        pushEnd();
    }

    public String transcriptionId() {
        return transcriptionId;
    }

    public long cursor() {
        synchronized (mu) {
            return cursor;
        }
    }

    public @Nullable TranscriptSnapshot snapshot() {
        synchronized (mu) {
            return snapshot;
        }
    }

    public List<String> sealed() {
        synchronized (mu) {
            return sealed;
        }
    }

    private void push(Event ev) {
        queue.add(ev);
    }

    private void pushEnd() {
        synchronized (mu) {
            if (endPushed) {
                return;
            }
            endPushed = true;
        }
        queue.add(END);
    }

    private void sayClosed(@Nullable String reason) {
        synchronized (mu) {
            if (saidClosed) {
                return;
            }
            saidClosed = true;
        }
        push(new Closed(reason == null || reason.isEmpty() ? null : reason));
    }

    private void giveUp() {
        if (closed) {
            return;
        }
        synchronized (mu) {
            buffering = null;
        }
        sayClosed(CATCH_UP_FAILED);
        close();
    }

    private void onFrame(JsonNode frame, String text) {
        if (closed) {
            return;
        }
        String type = frame.get("type").asText();
        Long seq = frame.path("cursor").isIntegralNumber() ? Long.valueOf(frame.get("cursor").asLong()) : frame.path("seq").isIntegralNumber() ? Long.valueOf(frame.get("seq").asLong()) : null;
        boolean catchUp = false;
        boolean give = false;
        synchronized (mu) {
            if (buffering != null) {
                if (buffering.size() >= MOST_HELD) {
                    give = true;
                } else {
                    buffering.add(new Held(seq, type, text));
                }
            } else if (seq != null) {
                if (seq <= cursor) {
                    return;
                }
                if (seq > cursor + 1) {
                    buffering = new ArrayList<>();
                    buffering.add(new Held(seq, type, text));
                    catchUp = true;
                } else {
                    cursor = seq;
                    if ("noop".equals(type)) {
                        return;
                    }
                    push(new Frame(type, seq, text));
                }
            } else {
                push(new Frame(type, null, text));
            }
        }
        if (give) {
            giveUp();
        }
        if (catchUp) {
            Thread t = new Thread(this::catchUp, "vocalstack-catch-up-" + transcriptionId);
            t.setDaemon(true);
            t.start();
        }
    }

    private void catchUp() {
        long until = System.currentTimeMillis() + CATCH_UP_GIVE_UP_MS;
        for (int n = 0; !closed; n++) {
            try {
                resnapshot("gap");
                return;
            } catch (RuntimeException e) {
                if (closed) {
                    return;
                }
                if (refusedForGood(e)) {
                    break;
                }
                Double asked = e instanceof VocalStackException v ? v.retryAfterSeconds() : null;
                long wait = Math.max(CATCH_UP_WAITS_MS[Math.min(n, CATCH_UP_WAITS_MS.length - 1)], asked != null ? Math.round(asked * 1000) : 0);
                if (System.currentTimeMillis() + wait > until) {
                    break;
                }
                long end = System.currentTimeMillis() + wait;
                while (!closed && System.currentTimeMillis() < end) {
                    try {
                        Thread.sleep(Math.min(100, Math.max(1, end - System.currentTimeMillis())));
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }
        giveUp();
    }

    private static boolean refusedForGood(Throwable e) {
        if (!(e instanceof VocalStackException v) || v.retryable() || v.status() == null) {
            return false;
        }
        int s = v.status();
        return s >= 400 && s < 500 && s != 408 && s != 429;
    }

    private void resnapshot(String reason) {
        Long after;
        synchronized (mu) {
            after = "gap".equals(reason) ? Long.valueOf(cursor) : null;
        }
        TranscriptSnapshot s = snap.apply(after);
        boolean finish;
        String why;
        synchronized (mu) {
            if (closed && "gap".equals(reason)) {
                return;
            }
            snapshot = "initial".equals(reason) || snapshot == null ? s : merge(snapshot, s);
            cursor = Math.max(cursor, s.lastSeq() == null ? -1 : s.lastSeq());
            push(new Snapshot(s, reason));
            List<Held> held = buffering == null ? List.of() : buffering;
            buffering = null;
            for (Held h : held) {
                JsonNode frame = Frames.tree(h.json());
                if (frame != null) {
                    onFrame(frame, h.json());
                }
            }
            finish = gone && buffering == null && !closed;
            why = goneWhy;
        }
        if (finish) {
            sayClosed(why);
            closed = true;
            pushEnd();
        }
    }

    static TranscriptSnapshot merge(TranscriptSnapshot base, TranscriptSnapshot delta) {
        Map<Long, SegmentView> segs = new LinkedHashMap<>();
        for (SegmentView s : orEmpty(base.segments())) {
            segs.put(s.seq(), s);
        }
        for (SegmentView s : orEmpty(delta.segments())) {
            segs.put(s.seq(), s);
        }
        Map<Long, SentenceView> sents = new LinkedHashMap<>();
        for (SentenceView s : orEmpty(base.sentences())) {
            sents.put(s.sentenceId(), s);
        }
        for (SentenceView s : orEmpty(delta.sentences())) {
            sents.put(s.sentenceId(), s);
        }
        List<SegmentView> segList = new ArrayList<>(segs.values());
        segList.sort(Comparator.comparing(SegmentView::seq, Comparator.nullsFirst(Comparator.naturalOrder())));
        List<SentenceView> sentList = new ArrayList<>(sents.values());
        sentList.sort(Comparator.comparing(SentenceView::sentenceId, Comparator.nullsFirst(Comparator.naturalOrder())));
        return delta.toBuilder()
                .segments(segList)
                .sentences(sentList)
                .speakers(orEmpty(delta.speakers()).isEmpty() ? base.speakers() : delta.speakers())
                .spans(orEmpty(delta.spans()).isEmpty() ? base.spans() : delta.spans())
                .build();
    }

    private static <X> List<X> orEmpty(@Nullable List<X> l) {
        return l == null ? List.of() : l;
    }

    public void setLanguage(@Nullable String lang) {
        send(Map.of("type", "subscribe.update", "lang", lang == null ? "none" : lang));
    }

    public void setAudio(boolean enabled) {
        send(Map.of("type", "subscribe.update", "audio", enabled));
    }

    public void setBackground(boolean enabled) {
        send(Map.of("type", "subscribe.update", "background", enabled));
    }

    public void askBackground(double fromS) {
        if (!Double.isFinite(fromS) || fromS < 0) {
            return;
        }
        send(Map.of("type", "subscribe.update", "backgroundFromS", fromS));
    }

    public void askVoiceFrom(long sentenceId) {
        if (sentenceId < 0) {
            return;
        }
        send(Map.of("type", "subscribe.update", "voiceFromSentenceId", sentenceId));
    }

    private void send(Object frame) {
        if (!closed) {
            conn.trySendText(Json.write(frame));
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        conn.close();
        pushEnd();
    }

    public @Nullable Event next(Duration timeout) {
        if (endSeen) {
            return null;
        }
        Object o;
        try {
            o = queue.poll(timeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new java.util.concurrent.CancellationException("interrupted");
        }
        if (o == END) {
            endSeen = true;
            return drainLeft();
        }
        return (Event) o;
    }

    public @Nullable Event next() {
        if (endSeen) {
            return drainLeft();
        }
        Object o;
        try {
            o = queue.take();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new java.util.concurrent.CancellationException("interrupted");
        }
        if (o == END) {
            endSeen = true;
            return drainLeft();
        }
        return (Event) o;
    }

    private @Nullable Event drainLeft() {
        Object o = queue.poll();
        while (o == END) {
            o = queue.poll();
        }
        return (Event) o;
    }

    @Override
    public Iterator<Event> iterator() {
        return new Iterator<>() {
            private @Nullable Event pending;

            @Override
            public boolean hasNext() {
                if (pending == null) {
                    pending = Subscription.this.next();
                }
                return pending != null;
            }

            @Override
            public Event next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                Event e = Objects.requireNonNull(pending);
                pending = null;
                return e;
            }
        };
    }

    static CompletableFuture<Subscription> openAsync(Transport t, String transcriptionId, String url, Map<String, String> headers, Options opts, Function<@Nullable Long, TranscriptSnapshot> snap) {
        return CompletableFuture.supplyAsync(() -> open(t, transcriptionId, url, headers, opts, snap));
    }
}
