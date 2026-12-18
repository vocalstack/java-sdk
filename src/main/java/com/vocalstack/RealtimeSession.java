package com.vocalstack;

import com.fasterxml.jackson.databind.JsonNode;
import com.vocalstack.model.ServerFrame;
import com.vocalstack.model.SessionStats;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

public final class RealtimeSession implements AutoCloseable, Iterable<ServerFrame> {
    public static final double DEFAULT_READY_DEADLINE_S = 30.0;
    public static final int RESTART_CLOSE = 1012;
    static final double[] LOST_WAITS_S = {1.0, 2.0, 4.0, 8.0, 15.0, 15.0, 15.0, 15.0};
    static final int RESTART_TRIES = 3;
    static final double[] LOST_UNANSWERED_WAITS_S = {2.0, 3.0, 4.0};
    static final double STEADY_S = 30.0;
    static final int EARLY_RECOVERIES = 1;
    static final long MAX_PENDING_BYTES = 4L * 1024 * 1024;
    static final double REFUSED_TOTAL_S = 90.0;
    static final double LOST_TOTAL_S = 90.0;
    static final double LAST_TRY_S = 5.0;
    static final int FILE_FRAMES = 1024;
    static final double JITTER = 0.3;
    static final int KEPT_FRAMES = 32;
    static final int LIVE_FRAMES = 256;
    static final int OPUS_PACKET_BYTES = 1280;
    static final int HEARTBEATS_MISSED = 3;
    static final double WATCH_EVERY_MOST_S = 1.0;
    static final double WATCH_LATE_S = 2.0;
    static final double FIRST_RETRY_AFTER_MOST_S = 30.0;
    private static final Pattern TAKEN = Pattern.compile("^\\s*taken\\s*=\\s*([0-9]{1,15})\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Object RERUN = new Object();
    private static final Object END = new Object();
    private static final byte[] EMPTY = new byte[0];
    private static volatile @Nullable HttpClient shared;

    private record Chunk(byte[] data, int pcm) {
    }

    private static final class Entry {
        final long at;
        final String text;
        boolean sent;

        Entry(long at, String text) {
            this.at = at;
            this.text = text;
        }
    }

    private static final class FileRun {
        final @Nullable Path path;
        final byte @Nullable [] bytes;
        final @Nullable InputStream stream;
        final int chunkBytes;
        final long origin;
        @Nullable Long end;
        boolean eofQueued;
        boolean pumping;
        boolean opened;
        final @Nullable Object stamp;
        final boolean reread;

        FileRun(@Nullable Path path, byte @Nullable [] bytes, @Nullable InputStream stream, int chunkBytes, long origin) {
            this.path = path;
            this.bytes = bytes;
            this.stream = stream;
            this.chunkBytes = chunkBytes;
            this.origin = origin;
            this.stamp = stampNow();
            this.reread = stamp != null;
        }

        @Nullable Object stampNow() {
            if (bytes != null) {
                return (long) bytes.length;
            }
            if (path == null) {
                return null;
            }
            try {
                BasicFileAttributes a = Files.readAttributes(path, BasicFileAttributes.class);
                if (!a.isRegularFile()) {
                    return null;
                }
                return List.of(a.size(), a.lastModifiedTime().toMillis());
            } catch (IOException e) {
                return null;
            }
        }
    }

    private final String sessionId;
    private final boolean opus;
    private final String encoding;
    private final boolean heartbeat;
    private final boolean wholeFile;
    private final boolean refile;
    private final int bytesPerSecond;
    private final long ringBytes;
    private final @Nullable String streamUrl;
    private final double readyDeadlineS;
    private final @Nullable Consumer<ServerFrame> onFrame;
    private final @Nullable LongConsumer onAudioLost;
    private final HttpClient http;

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition changed = lock.newCondition();
    private final LinkedBlockingQueue<Object> events = new LinkedBlockingQueue<>();

    private WsConn ws;
    private long base;
    private long handed;
    private long started;
    private long sent;
    private long ringStart;
    private final ArrayList<Chunk> ring = new ArrayList<>();
    private @Nullable Long from;
    private @Nullable WsConn held;
    private @Nullable WsConn dead;
    private @Nullable Long resume;
    private boolean taken;
    private @Nullable Long kept;
    private final ArrayList<Entry> texts = new ArrayList<>();
    private int textsDone;
    private @Nullable FileRun file;
    private volatile @Nullable VocalStackException error;
    private volatile @Nullable String doneReason;
    private volatile @Nullable SessionStats stats;
    private volatile boolean closed;
    private @Nullable Long lastSeq;
    private volatile int reruns;
    private int reconnects;
    private long openedAt = System.nanoTime();
    private int earlyRecoveries;
    private boolean flushing;
    private long framesGone = -1;
    private boolean endSeen;
    private final Thread pump;

    private RealtimeSession(String sessionId, WsConn ws, HttpClient http, @Nullable String streamUrl, RealtimeOptions o, boolean opus) {
        this.sessionId = sessionId;
        String kind = o.inputKind();
        boolean fileKind = "file".equals(kind) || "url".equals(kind);
        this.opus = opus && !fileKind;
        this.encoding = this.opus ? "opus" : "pcm_f32le";
        this.heartbeat = o.heartbeat();
        this.wholeFile = fileKind;
        this.refile = o.refile() && fileKind;
        this.bytesPerSecond = Math.max(1, o.bytesPerSecond());
        this.ringBytes = o.resendBufferBytes() != null ? (long) size("resendBufferBytes", o.resendBufferBytes()) : resendBytes(null, o.resendBufferS());
        this.streamUrl = streamUrl;
        this.readyDeadlineS = seconds(o.readyDeadline());
        this.onFrame = o.onFrame();
        this.onAudioLost = o.onAudioLost();
        this.http = http;
        this.ws = ws;
        this.pump = new Thread(this::pumpLoop, "vocalstack-realtime-" + sessionId);
        this.pump.setDaemon(true);
    }

    static HttpClient defaultHttp() {
        HttpClient h = shared;
        if (h == null) {
            synchronized (RealtimeSession.class) {
                h = shared;
                if (h == null) {
                    h = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(30)).build();
                    shared = h;
                }
            }
        }
        return h;
    }

    private static double seconds(@Nullable Duration d) {
        return d == null ? DEFAULT_READY_DEADLINE_S : d.toNanos() / 1e9;
    }

    public static RealtimeSession connect(String sessionId, String streamUrl) {
        return connect(sessionId, streamUrl, RealtimeOptions.defaults());
    }

    public static RealtimeSession connect(String sessionId, String streamUrl, RealtimeOptions options) {
        return connect(defaultHttp(), sessionId, streamUrl, options);
    }

    public static CompletableFuture<RealtimeSession> connectAsync(String sessionId, String streamUrl, RealtimeOptions options) {
        return CompletableFuture.supplyAsync(() -> connect(sessionId, streamUrl, options));
    }

    static RealtimeSession connect(HttpClient http, String sessionId, String streamUrl, RealtimeOptions o) {
        if (o.resendBufferBytes() != null) {
            size("resendBufferBytes", o.resendBufferBytes());
        }
        size("resendBufferS", o.resendBufferS());
        long ring = o.resendBufferBytes() != null ? o.resendBufferBytes() : resendBytes(null, o.resendBufferS());
        String kind = o.inputKind();
        boolean fileKind = "file".equals(kind) || "url".equals(kind);
        boolean opus = o.opus() && !fileKind;
        String stream = opus ? withOpus(streamUrl) : streamUrl;
        String plain = withResend(stream, ring * 1000.0 / Math.max(1, o.bytesPerSecond()));
        if (o.refile() && fileKind) {
            plain = withRefile(plain);
        }
        if (o.heartbeat()) {
            plain = withQuery(plain, "heartbeat", 1);
        }
        double deadline = seconds(o.readyDeadline());
        String url = plain;
        int tries = 0;
        WsConn ws;
        while (true) {
            try {
                ws = openReady(http, url, deadline, o.onFrame(), null);
                break;
            } catch (WsConn.OpenFailure e) {
                Double asked = e.retryAfterS != null && e.retryAfterS > 0 ? e.retryAfterS : null;
                if ((!e.restart && asked == null) || tries >= RESTART_TRIES) {
                    throw e;
                }
                double wait = asked == null ? jittered(Math.pow(2, tries)) : Math.min(asked, FIRST_RETRY_AFTER_MOST_S) * uniform(1, 1 + JITTER);
                sleepPlain(wait);
                tries++;
                url = ring > 0 && e.restartTaken != null && e.restartTaken == 0 ? withResume(plain, 0) : plain;
            }
        }
        RealtimeSession s = new RealtimeSession(sessionId, ws, http, stream, o, opus);
        s.pump.start();
        return s;
    }

    private static void sleepPlain(double seconds) {
        try {
            Thread.sleep(Math.max(0, Math.round(seconds * 1000)));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new java.util.concurrent.CancellationException("interrupted");
        }
    }

    private interface Stop {
        boolean stopped();
    }

    private static @Nullable WsConn openReady(HttpClient http, String url, double deadlineS, @Nullable Consumer<ServerFrame> onFrame, @Nullable Stop stop) {
        Duration d = Duration.ofMillis(Math.max(1, Math.round(deadlineS * 1000)));
        CompletableFuture<WsConn> opening;
        try {
            opening = WsConn.open(http, url, Map.of(), d);
        } catch (RuntimeException e) {
            throw WsConn.refusal(e, deadlineS);
        }
        WsConn ws;
        long until = System.nanoTime() + d.toNanos() + 100_000_000L;
        while (true) {
            if (stop != null && stop.stopped()) {
                opening.cancel(true);
                opening.thenAccept(WsConn::abort);
                return null;
            }
            try {
                ws = opening.get(100, TimeUnit.MILLISECONDS);
                break;
            } catch (TimeoutException e) {
                if (System.nanoTime() > until) {
                    opening.cancel(true);
                    throw WsConn.refusal(new java.net.http.HttpTimeoutException("timed out"), deadlineS);
                }
            } catch (InterruptedException e) {
                opening.cancel(true);
                Thread.currentThread().interrupt();
                throw new java.util.concurrent.CancellationException("interrupted");
            } catch (java.util.concurrent.ExecutionException e) {
                throw WsConn.refusal(e.getCause() == null ? e : e.getCause(), deadlineS);
            }
        }
        return untilReady(ws, deadlineS, onFrame, stop);
    }

    private static @Nullable WsConn untilReady(WsConn ws, double deadlineS, @Nullable Consumer<ServerFrame> onFrame, @Nullable Stop stop) {
        boolean sawFrame = false;
        long gap = Math.round(deadlineS * 1e9);
        long last = System.nanoTime();
        while (true) {
            if (stop != null && stop.stopped()) {
                ws.abort();
                return null;
            }
            long left = last + gap - System.nanoTime();
            if (left <= 0) {
                ws.close();
                if (sawFrame) {
                    throw new WsConn.OpenFailure("engine_unavailable", "engine did not become ready within " + WsConn.seconds(deadlineS) + "s", true, null, null, null, null);
                }
                throw new WsConn.OpenFailure("capacity_exceeded", "no response from stream host within " + WsConn.seconds(deadlineS) + "s (fleet may be saturated)", true, null, null, null, null);
            }
            WsConn.In in = ws.poll(Math.min(left, 100_000_000L));
            if (in == null) {
                if (Thread.currentThread().isInterrupted()) {
                    ws.abort();
                    throw new java.util.concurrent.CancellationException("interrupted");
                }
                continue;
            }
            if (in instanceof WsConn.Binary) {
                continue;
            }
            if (in instanceof WsConn.Closed c) {
                WsConn.OpenFailure err = new WsConn.OpenFailure("engine_unavailable", "connection closed before ready", true, null, null, null, null);
                if (c.code() == RESTART_CLOSE) {
                    err.restart = true;
                    err.restartTaken = takenFrom(c.reason());
                }
                throw err;
            }
            if (in instanceof WsConn.Failed f) {
                throw new WsConn.OpenFailure("engine_unavailable", "connection closed before ready", true, null, null, null, f.cause());
            }
            String raw = ((WsConn.Text) in).text();
            sawFrame = true;
            last = System.nanoTime();
            ServerFrame frame = Frames.parseServerFrame(raw);
            if (frame == null) {
                continue;
            }
            hand(onFrame, frame);
            if (frame instanceof ServerFrame.SessionReady) {
                ws.ready = Frames.tree(raw);
                return ws;
            }
            if (frame instanceof ServerFrame.ErrorFrame e) {
                ws.close();
                throw new WsConn.OpenFailure(String.valueOf(e.code()), e.message() == null ? String.valueOf(e.code()) : e.message(), Boolean.TRUE.equals(e.retryable()), null, null, null, null);
            }
        }
    }

    public String sessionId() {
        return sessionId;
    }

    public String encoding() {
        return encoding;
    }

    public @Nullable String doneReason() {
        return doneReason;
    }

    public @Nullable SessionStats stats() {
        return stats;
    }

    public int reruns() {
        return reruns;
    }

    public boolean isClosed() {
        return closed;
    }

    public void sendAudio(byte[] pcm) {
        sendAudio(pcm, 0, pcm.length);
    }

    public void sendAudio(ByteBuffer pcm) {
        byte[] b = new byte[pcm.remaining()];
        pcm.get(b);
        sendAudio(b, 0, b.length);
    }

    public CompletableFuture<Void> sendAudioAsync(byte[] pcm) {
        byte[] copy = pcm.clone();
        return CompletableFuture.runAsync(() -> sendAudio(copy));
    }

    public void sendAudio(byte[] pcm, int offset, int length) {
        byte[] data = Arrays.copyOfRange(pcm, offset, offset + length);
        if (opus && data.length == 0) {
            return;
        }
        int n = opus ? OPUS_PACKET_BYTES : data.length;
        lock.lock();
        try {
            if (closed || doneReason != null) {
                return;
            }
            if (error != null) {
                lose(n);
                return;
            }
            seeClose();
            boolean waiting = from != null || dead == ws;
            if (waiting) {
                long since = from != null ? from : handed;
                if (sent - since + n > Math.max(ringBytes, MAX_PENDING_BYTES)) {
                    lose(n);
                    return;
                }
            }
            if (n > 0) {
                ring.add(new Chunk(data, n));
                sent += n;
            }
            long end = sent;
            if (!waiting && data.length > 0) {
                WsConn c = ws;
                started = Math.max(started, end);
                try {
                    c.sendBinary(data);
                    went(c, end);
                } catch (WsConn.SendFailed e) {
                    sendFailed(c);
                }
            }
            trim();
        } finally {
            lock.unlock();
        }
    }

    public void sendStream(InputStream in) {
        sendStream(in, 256 * 1024);
    }

    public void sendStream(InputStream in, int chunkBytes) {
        byte[] buf = new byte[Math.max(4, chunkBytes)];
        try {
            while (turn()) {
                int r = in.readNBytes(buf, 0, buf.length);
                if (r <= 0) {
                    eof();
                    return;
                }
                if (!turn()) {
                    return;
                }
                sendAudio(buf, 0, r);
            }
        } catch (IOException e) {
            close();
            throw new UncheckedIOException(e);
        }
    }

    public Flow.Subscriber<ByteBuffer> audioSink() {
        return new Flow.Subscriber<>() {
            private Flow.@Nullable Subscription sub;

            @Override
            public void onSubscribe(Flow.Subscription subscription) {
                sub = subscription;
                subscription.request(1);
            }

            @Override
            public void onNext(ByteBuffer item) {
                Flow.Subscription s = sub;
                if (closed || doneReason != null || error != null) {
                    if (s != null) {
                        s.cancel();
                    }
                    return;
                }
                sendAudio(item);
                if (s != null) {
                    s.request(1);
                }
            }

            @Override
            public void onError(Throwable throwable) {
                close();
            }

            @Override
            public void onComplete() {
                eof();
            }
        };
    }

    public void sendFile(Path path) {
        sendFile(new FileRun(path, null, null, 256 * 1024, 0), 256 * 1024);
    }

    public void sendFile(byte[] bytes) {
        sendFile(new FileRun(null, bytes, null, 256 * 1024, 0), 256 * 1024);
    }

    public void sendFile(InputStream stream) {
        sendFile(new FileRun(null, null, stream, 256 * 1024, 0), 256 * 1024);
    }

    private void sendFile(FileRun probe, int chunkBytes) {
        FileRun run;
        lock.lock();
        try {
            run = new FileRun(probe.path, probe.bytes, probe.stream, chunkBytes, sent);
        } finally {
            lock.unlock();
        }
        if (!run.reread && ringBytes > 0) {
            sendOnce(run, chunkBytes);
            return;
        }
        lock.lock();
        try {
            file = run;
            ring.clear();
            ringStart = sent;
        } finally {
            lock.unlock();
        }
        pumpFile(run);
    }

    private void sendOnce(FileRun run, int chunkBytes) {
        InputStream in;
        try {
            in = run.stream != null ? run.stream : Files.newInputStream(Objects.requireNonNull(run.path));
        } catch (IOException e) {
            close();
            throw new UncheckedIOException(e);
        }
        try (InputStream src = in) {
            byte[] buf = new byte[Math.max(1, chunkBytes)];
            while (turn()) {
                int r;
                try {
                    r = src.readNBytes(buf, 0, buf.length);
                } catch (IOException e) {
                    close();
                    throw new UncheckedIOException(e);
                }
                if (r <= 0) {
                    eof();
                    return;
                }
                if (!turn()) {
                    return;
                }
                sendAudio(buf, 0, r);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private boolean turn() {
        lock.lock();
        try {
            while (true) {
                if (error != null || doneReason != null || closed) {
                    return false;
                }
                seeClose();
                if (from == null && dead != ws) {
                    return true;
                }
                try {
                    changed.await(100, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        } finally {
            lock.unlock();
        }
    }

    private void pumpFile(FileRun f) {
        RandomAccessFile fh = null;
        long pos = -1;
        byte[] carry = EMPTY;
        boolean first;
        lock.lock();
        try {
            f.pumping = true;
            first = !f.opened;
        } finally {
            lock.unlock();
        }
        try {
            while (true) {
                if (!turn()) {
                    return;
                }
                lock.lock();
                try {
                    if (sent != pos) {
                        first = !f.opened;
                        pos = sent;
                        carry = EMPTY;
                        if (pos < f.origin || (f.opened && !f.reread)) {
                            throw notReadable(pos - f.origin);
                        }
                        if (f.opened) {
                            Object stamp = f.stampNow();
                            if (stamp == null) {
                                throw notReadAgain("it is no longer there");
                            }
                            if (!stamp.equals(f.stamp)) {
                                throw fileChanged();
                            }
                        }
                        if (fh == null && f.path != null) {
                            fh = new RandomAccessFile(f.path.toFile(), "r");
                        }
                        f.opened = true;
                        if (fh != null && (pos > f.origin || !first)) {
                            fh.seek(pos - f.origin);
                        }
                        continue;
                    }
                    int size = f.chunkBytes;
                    if (textsDone < texts.size() && texts.get(textsDone).at > pos) {
                        size = (int) Math.min(size, texts.get(textsDone).at - pos);
                    }
                    byte[] chunk;
                    if (carry.length > 0) {
                        int take = Math.min(size, carry.length);
                        chunk = Arrays.copyOfRange(carry, 0, take);
                        carry = Arrays.copyOfRange(carry, take, carry.length);
                    } else if (fh != null) {
                        byte[] buf = new byte[size];
                        int r = fh.read(buf);
                        chunk = r <= 0 ? EMPTY : r == size ? buf : Arrays.copyOf(buf, r);
                    } else if (f.bytes != null) {
                        int at = (int) (pos - f.origin);
                        chunk = Arrays.copyOfRange(f.bytes, Math.min(at, f.bytes.length), Math.min(at + size, f.bytes.length));
                    } else if (f.stream != null) {
                        chunk = f.stream.readNBytes(size);
                    } else {
                        chunk = EMPTY;
                    }
                    if (sent != pos || from != null) {
                        carry = sent == pos ? concat(chunk, carry) : EMPTY;
                        continue;
                    }
                    if (chunk.length == 0) {
                        f.end = pos;
                        if (f.eofQueued) {
                            drain();
                        } else {
                            f.eofQueued = true;
                            send("{\"type\":\"eof\"}");
                        }
                        return;
                    }
                    drain();
                    if (sent != pos || from != null || dead == ws) {
                        carry = sent == pos ? concat(chunk, carry) : EMPTY;
                        continue;
                    }
                    WsConn c = ws;
                    long end = pos + chunk.length;
                    sent = end;
                    ringStart = end;
                    started = Math.max(started, end);
                    try {
                        c.sendBinary(chunk);
                    } catch (WsConn.SendFailed e) {
                        sendFailed(c);
                        carry = concat(chunk, carry);
                        continue;
                    }
                    if (went(c, end)) {
                        pos = end;
                    } else if (sent == end) {
                        pos = end;
                    } else {
                        carry = concat(chunk, carry);
                    }
                } finally {
                    lock.unlock();
                }
            }
        } catch (VocalStackException err) {
            fail(err);
        } catch (IOException err) {
            if (first) {
                close();
                throw new UncheckedIOException(err);
            }
            fail(notReadAgain(String.valueOf(err.getMessage())));
        } finally {
            lock.lock();
            try {
                f.pumping = false;
            } finally {
                lock.unlock();
            }
            if (fh != null) {
                try {
                    fh.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static byte[] concat(byte[] a, byte[] b) {
        if (b.length == 0) {
            return a;
        }
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    public void eof() {
        send("{\"type\":\"eof\"}");
    }

    public void cancel() {
        send("{\"type\":\"cancel\"}");
    }

    public void update(@Nullable String latencyMode, @Nullable String spokenLanguage, @Nullable String speakerLabels, @Nullable List<String> translate) {
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("type", "session.update");
        if (latencyMode != null) {
            frame.put("latencyMode", latencyMode);
        }
        if (spokenLanguage != null) {
            frame.put("spokenLanguage", spokenLanguage);
        }
        if (speakerLabels != null) {
            frame.put("speakerLabels", speakerLabels);
        }
        if (translate != null) {
            frame.put("translate", translate);
        }
        send(Json.write(frame));
    }

    public void sendFrame(Object frame) {
        send(Json.write(frame));
    }

    @Override
    public void close() {
        WsConn c;
        lock.lock();
        try {
            closed = true;
            c = ws;
            changed.signalAll();
        } finally {
            lock.unlock();
        }
        c.close();
        c.inbox.add(new WsConn.Failed(null));
    }

    private void send(String text) {
        lock.lock();
        try {
            if (closed) {
                return;
            }
            long at = sent;
            int i = textsDone;
            while (i < texts.size() && texts.get(i).at <= at) {
                i++;
            }
            texts.add(i, new Entry(at, text));
            seeClose();
            drain();
            trim();
        } finally {
            lock.unlock();
        }
    }

    private void drain() {
        while (from == null && dead != ws && textsDone < texts.size() && texts.get(textsDone).at <= sent) {
            WsConn c = ws;
            Entry e = texts.get(textsDone);
            textsDone++;
            try {
                c.sendText(e.text);
                e.sent = true;
            } catch (WsConn.SendFailed x) {
                sendFailed(c);
                return;
            }
        }
    }

    private boolean went(WsConn c, long end) {
        if (c == ws && from == null) {
            handed = Math.max(handed, end);
            return true;
        }
        return false;
    }

    private void lose(long n) {
        LongConsumer cb = onAudioLost;
        if (cb == null) {
            return;
        }
        try {
            cb.accept(n);
        } catch (RuntimeException ignored) {
        }
    }

    private void seeClose() {
        WsConn c = ws;
        if (c.closeFrameSeen) {
            closeFrame(c);
        }
    }

    private void closeFrame(WsConn c) {
        if (flushing || closed || c != ws || held == c) {
            return;
        }
        if (c.closeCode == RESTART_CLOSE) {
            hold(true, c.closeReason, false);
        }
    }

    private void sendFailed(WsConn c) {
        if (closed || c != ws || held == c) {
            return;
        }
        if (c.closeFrameSeen && c.closeCode == 1000) {
            return;
        }
        if (c.closeFrameSeen && c.closeCode == RESTART_CLOSE) {
            hold(true, c.closeReason, false);
        } else {
            dead = c;
            unclaim();
        }
        c.inbox.add(new WsConn.Failed(null));
        changed.signalAll();
    }

    private void unclaim() {
        while (textsDone > 0 && !texts.get(textsDone - 1).sent) {
            textsDone--;
        }
    }

    private void hold(boolean restart, @Nullable String reason, boolean silent) {
        Long t = restart ? takenFrom(reason) : null;
        boolean valid = t != null && base + t <= started;
        FileRun f = file;
        boolean whole = !valid && wholeFile && f != null;
        long start = valid ? base + t : whole ? f.origin : handed;
        if ((valid || whole) && f != null && f.reread && start <= framesGone) {
            fail(framesGoneError());
            return;
        }
        unclaim();
        if (valid || whole) {
            while (textsDone > 0 && texts.get(textsDone - 1).at >= start) {
                textsDone--;
            }
        }
        for (int i = textsDone; i < texts.size(); i++) {
            texts.get(i).sent = false;
        }
        long lost = 0;
        if (f != null) {
            sent = start;
            ring.clear();
            ringStart = start;
        } else if (start < ringStart) {
            lost = ringStart - start;
            start = ringStart;
        }
        if (opus && f == null) {
            start = ringStart + (start - ringStart) / OPUS_PACKET_BYTES * OPUS_PACKET_BYTES;
            if (valid) {
                start = Math.max(ringStart, start - OPUS_PACKET_BYTES);
            }
        }
        resume = valid ? start - base : null;
        taken = valid || whole;
        from = start;
        flushing = false;
        held = ws;
        dead = null;
        boolean keeps = silent && !valid && f == null && ringBytes > 0;
        kept = keeps ? Math.min(start, Math.max(ringStart, base)) : null;
        trim();
        changed.signalAll();
        if (lost > 0) {
            lose(lost);
        }
    }

    private void trim() {
        if (flushing) {
            return;
        }
        long floor = from != null ? from : Math.min(sent - ringBytes, handed);
        if (kept != null) {
            floor = Math.min(floor, kept);
        }
        int drop = 0;
        while (drop < ring.size() && ringStart + ring.get(drop).pcm() <= floor) {
            ringStart += ring.get(drop).pcm();
            drop++;
        }
        if (drop > 0) {
            ring.subList(0, drop).clear();
        }
        int done = textsDone;
        FileRun f = file;
        drop = 0;
        while (drop < done && texts.get(drop).sent) {
            Entry e = texts.get(drop);
            if (f != null && !f.reread) {
                drop++;
                continue;
            }
            if (f != null) {
                if (e.at >= base && done - drop <= FILE_FRAMES) {
                    break;
                }
                if (e.at >= base) {
                    framesGone = Math.max(framesGone, e.at);
                }
            } else if (done - drop <= KEPT_FRAMES || (e.at >= ringStart && done - drop <= LIVE_FRAMES)) {
                break;
            }
            drop++;
        }
        if (drop > 0) {
            texts.subList(0, drop).clear();
            textsDone -= drop;
        }
    }

    private void fail(VocalStackException err) {
        WsConn c;
        long lost;
        boolean failed;
        lock.lock();
        try {
            lost = waiting();
            failed = error == null && !closed && doneReason == null;
            if (failed) {
                error = err;
            }
            letGo();
            changed.signalAll();
            c = ws;
        } finally {
            lock.unlock();
        }
        if (failed && lost > 0) {
            lose(lost);
        }
        c.abort();
    }

    private long waiting() {
        if (file != null) {
            return 0;
        }
        return Math.max(0, sent - (from != null ? from : handed));
    }

    private void letGo() {
        kept = null;
        flushing = false;
        from = null;
        ring.clear();
        ringStart = sent;
        texts.clear();
        textsDone = 0;
    }

    private boolean pause(double seconds) {
        long until = System.nanoTime() + Math.round(seconds * 1e9);
        lock.lock();
        try {
            while (!closed && error == null) {
                long left = until - System.nanoTime();
                if (left <= 0) {
                    return true;
                }
                try {
                    changed.awaitNanos(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return false;
        } finally {
            lock.unlock();
        }
    }

    private String url() {
        String u = withResend(Objects.requireNonNull(streamUrl), ringBytes * 1000.0 / bytesPerSecond);
        if (refile) {
            u = withRefile(u);
        }
        if (heartbeat) {
            u = withQuery(u, "heartbeat", 1);
        }
        if (kept != null && resume == null) {
            u = withQuery(u, "kept_from", kept - base);
        }
        if (resume != null) {
            u = withResume(u, resume);
        }
        if (lastSeq != null && !wholeFile) {
            u = withQuery(u, "last_seq", lastSeq);
        }
        return u;
    }

    private @Nullable WsConn openAgain(@Nullable Double withinS) {
        double deadline = withinS == null ? readyDeadlineS : Math.min(readyDeadlineS, Math.max(LAST_TRY_S, withinS));
        String u;
        lock.lock();
        try {
            u = url();
        } finally {
            lock.unlock();
        }
        WsConn c;
        try {
            c = openReady(http, u, deadline, onFrame, () -> closed || error != null);
        } catch (VocalStackException e) {
            if (closed || error != null) {
                return null;
            }
            throw e;
        }
        if (c == null) {
            return null;
        }
        if (closed || error != null) {
            c.abort();
            return null;
        }
        return c;
    }

    private void reconnect() {
        if ((System.nanoTime() - openedAt) / 1e9 >= STEADY_S) {
            reconnects = 0;
        }
        int again = 0;
        Double wait = null;
        Double until = null;
        boolean last = false;
        while (!closed && error == null && streamUrl != null) {
            if (wait == null) {
                if (reconnects >= RESTART_TRIES) {
                    break;
                }
                wait = jittered(Math.pow(2, reconnects));
                reconnects++;
            }
            if (!pause(wait)) {
                return;
            }
            wait = null;
            WsConn next;
            try {
                next = openAgain(until == null ? null : until - now());
            } catch (VocalStackException e) {
                if (!e.retryable()) {
                    throw e;
                }
                if (last || (until != null && now() >= until)) {
                    break;
                }
                if (!(e instanceof WsConn.OpenFailure of) || !of.answered) {
                    continue;
                }
                Double asked = of.retryAfterS != null && of.retryAfterS > 0 ? of.retryAfterS : null;
                if (asked == null && again >= LOST_WAITS_S.length) {
                    break;
                }
                if (until == null) {
                    until = now() + REFUSED_TOTAL_S;
                }
                double left = until - now();
                if (left <= 0) {
                    break;
                }
                double w;
                if (asked == null) {
                    w = jittered(LOST_WAITS_S[again]);
                    again++;
                } else {
                    w = asked * uniform(1, 1 + JITTER);
                }
                last = w >= left;
                wait = Math.min(left, w);
                continue;
            }
            if (next == null) {
                return;
            }
            flush(next);
            return;
        }
        if (closed || error != null) {
            return;
        }
        throw engineLost(RESTART_CLOSE);
    }

    private void recover() {
        double until = now() + LOST_TOTAL_S;
        int unanswered = 0;
        Double after = null;
        for (double step : LOST_WAITS_S) {
            double wait = after == null ? step : after;
            after = null;
            double left = until - now();
            if (left <= 0) {
                break;
            }
            if (!pause(Math.min(left, jittered(wait)))) {
                return;
            }
            if (streamUrl == null) {
                break;
            }
            WsConn next;
            try {
                next = openAgain(until - now());
            } catch (RuntimeException e) {
                if (!(e instanceof VocalStackException v) || !v.retryable()) {
                    break;
                }
                WsConn.OpenFailure of = e instanceof WsConn.OpenFailure o ? o : null;
                if (of != null && of.answered) {
                    continue;
                }
                if (of == null || !of.unanswered) {
                    break;
                }
                if (unanswered >= LOST_UNANSWERED_WAITS_S.length) {
                    break;
                }
                after = LOST_UNANSWERED_WAITS_S[unanswered];
                unanswered++;
                continue;
            }
            if (next == null) {
                return;
            }
            flush(next);
            return;
        }
        if (closed || error != null) {
            return;
        }
        throw engineLost(null);
    }

    private void flush(WsConn next) {
        lock.lock();
        try {
            if (wholeFile && resume == null) {
                events.add(RERUN);
            }
            ws = next;
            openedAt = System.nanoTime();
            long start = from != null ? from : handed;
            Long k = kept;
            kept = null;
            Long againFrom = k != null && resume == null ? resumeFromOf(next.ready) : null;
            if (k != null && againFrom != null) {
                long at = Math.max(base + againFrom, k);
                if (at < start) {
                    while (textsDone > 0 && texts.get(textsDone - 1).at >= at) {
                        textsDone--;
                    }
                    for (int i = textsDone; i < texts.size(); i++) {
                        texts.get(i).sent = false;
                    }
                    start = at;
                }
            }
            from = start;
            trim();
            flushing = true;
            base = start;
            handed = start;
            started = start;
            resume = null;
            dead = null;
            int i = 0;
            long off = ringStart;
            try {
                while (true) {
                    long pos = from;
                    while (textsDone < texts.size() && texts.get(textsDone).at <= pos) {
                        Entry e = texts.get(textsDone);
                        textsDone++;
                        next.sendText(e.text);
                        e.sent = true;
                    }
                    while (i < ring.size() && off + ring.get(i).pcm() <= pos) {
                        off += ring.get(i).pcm();
                        i++;
                    }
                    if (i >= ring.size()) {
                        break;
                    }
                    Chunk chunk = ring.get(i);
                    long end = off + chunk.pcm();
                    started = end;
                    byte[] data = pos > off && !opus ? Arrays.copyOfRange(chunk.data(), (int) (pos - off), chunk.data().length) : chunk.data();
                    next.sendBinary(data);
                    from = end;
                    handed = end;
                }
            } catch (WsConn.SendFailed e) {
                flushing = false;
                unclaim();
                if (next.closeFrameSeen && next.closeCode == RESTART_CLOSE && !closed) {
                    hold(true, next.closeReason, false);
                }
                return;
            }
            flushing = false;
            from = null;
            if (next.closeFrameSeen) {
                closeFrame(next);
            }
            trim();
        } finally {
            changed.signalAll();
            lock.unlock();
        }
    }

    private void pumpLoop() {
        long lastCheck = System.nanoTime();
        WsConn guarded = null;
        try {
            while (true) {
                WsConn c;
                lock.lock();
                try {
                    if (closed || error != null || doneReason != null) {
                        return;
                    }
                    c = ws;
                } finally {
                    lock.unlock();
                }
                Double every = heartbeat ? heartbeatS(c.ready) : null;
                long tickNs;
                if (every != null) {
                    double deadS = every * HEARTBEATS_MISSED;
                    double tick = Math.min(WATCH_EVERY_MOST_S, Math.max(0.01, deadS / 12));
                    tickNs = Math.round(tick * 1e9);
                    if (guarded != c) {
                        guarded = c;
                        c.heardAt = System.nanoTime();
                        lastCheck = System.nanoTime();
                    }
                } else {
                    tickNs = 1_000_000_000L;
                    guarded = null;
                }
                WsConn.In in = c.poll(tickNs);
                if (every != null) {
                    long now = System.nanoTime();
                    double late = Math.min(WATCH_LATE_S, every / 2);
                    if (in == null) {
                        boolean cameLate = (now - lastCheck) / 1e9 > tickNs / 1e9 + late;
                        lastCheck = now;
                        if (cameLate) {
                            c.heardAt = now;
                        } else if ((now - c.heardAt) / 1e9 >= every * HEARTBEATS_MISSED && watching(c)) {
                            silent(c);
                        }
                        continue;
                    }
                    lastCheck = now;
                }
                if (in == null) {
                    continue;
                }
                if (in instanceof WsConn.Text t) {
                    take(t.text());
                    continue;
                }
                if (in instanceof WsConn.Binary) {
                    continue;
                }
                if (closed) {
                    return;
                }
                if (c != ws) {
                    continue;
                }
                boolean restart = c.closeFrameSeen && c.closeCode == RESTART_CLOSE;
                try {
                    carryOn(c, in, restart);
                } catch (VocalStackException err) {
                    return;
                }
            }
        } catch (RuntimeException e) {
            VocalStackException err = engineLost(null);
            err.initCause(e);
            fail(err);
        } finally {
            events.add(END);
        }
    }

    private boolean watching(WsConn c) {
        lock.lock();
        try {
            return c == ws && !closed && error == null && doneReason == null && held != c && dead != c && !c.closeFrameSeen;
        } finally {
            lock.unlock();
        }
    }

    private void silent(WsConn c) {
        c.wentSilent = true;
        lock.lock();
        try {
            dead = c;
            unclaim();
        } finally {
            lock.unlock();
        }
        c.abort();
    }

    private void carryOn(WsConn c, WsConn.In in, boolean restart) {
        lock.lock();
        try {
            if (closed) {
                return;
            }
            if (error != null) {
                throw error;
            }
            if (c != ws) {
                return;
            }
        } finally {
            lock.unlock();
        }
        try {
            if (restart) {
                lock.lock();
                try {
                    if (held != c) {
                        hold(true, c.closeReason, false);
                    }
                } finally {
                    lock.unlock();
                }
                reconnect();
            } else {
                boolean young = (System.nanoTime() - openedAt) / 1e9 < STEADY_S;
                boolean dropped = in instanceof WsConn.Failed && !c.closeFrameSeen;
                if (dropped && (!young || earlyRecoveries < EARLY_RECOVERIES)) {
                    if (young) {
                        earlyRecoveries++;
                    }
                    lock.lock();
                    try {
                        hold(false, null, !wholeFile || c.wentSilent);
                    } finally {
                        lock.unlock();
                    }
                    recover();
                } else {
                    throw engineLost(c.closeFrameSeen ? c.closeCode : null);
                }
            }
        } catch (VocalStackException err) {
            long lost;
            boolean set = false;
            lock.lock();
            try {
                lost = waiting();
                letGo();
                if (!closed && error == null) {
                    error = err;
                    set = true;
                }
                changed.signalAll();
            } finally {
                lock.unlock();
            }
            if (set && lost > 0) {
                lose(lost);
            }
            throw err;
        }
        FileRun f;
        boolean again;
        lock.lock();
        try {
            f = file;
            again = !closed && error == null && doneReason == null && f != null && !f.pumping && (f.end == null || sent < f.end);
            if (again) {
                f.pumping = true;
            }
        } finally {
            lock.unlock();
        }
        if (again) {
            FileRun run = f;
            Thread t = new Thread(() -> {
                lock.lock();
                try {
                    run.pumping = false;
                } finally {
                    lock.unlock();
                }
                try {
                    pumpFile(run);
                } catch (RuntimeException e) {
                    VocalStackException err = notReadAgain(String.valueOf(e.getMessage()));
                    fail(err);
                }
            }, "vocalstack-file-" + sessionId);
            t.setDaemon(true);
            t.start();
        }
    }

    private void take(String raw) {
        ServerFrame frame = Frames.parseServerFrame(raw);
        if (frame == null) {
            return;
        }
        hand(onFrame, frame);
        long lost = 0;
        lock.lock();
        try {
            if (frame instanceof ServerFrame.TranscriptCommitted tc && tc.segment() != null && tc.segment().seq() != null) {
                long seq = tc.segment().seq();
                if (seq >= 0) {
                    lastSeq = lastSeq == null ? seq : Math.max(lastSeq, seq);
                }
            }
            if (frame instanceof ServerFrame.SessionDone d) {
                doneReason = d.reason() == null ? "" : d.reason().value();
                stats = d.stats();
                changed.signalAll();
                return;
            }
            if (frame instanceof ServerFrame.ErrorFrame e) {
                boolean heldNow = from != null || dead == ws;
                lost = heldNow && !closed && doneReason == null ? waiting() : 0;
                error = new VocalStackException(String.valueOf(e.code()), e.message() == null ? String.valueOf(e.code()) : e.message(), Boolean.TRUE.equals(e.retryable()));
                changed.signalAll();
            } else if (frame.type().startsWith("transcript.")) {
                events.add(frame);
            }
        } finally {
            lock.unlock();
        }
        if (lost > 0) {
            lose(lost);
        }
    }

    public @Nullable ServerFrame next(Duration timeout) {
        long until = System.nanoTime() + timeout.toNanos();
        while (true) {
            if (endSeen) {
                return finish();
            }
            Object o;
            try {
                long left = until - System.nanoTime();
                o = left <= 0 ? events.poll() : events.poll(left, TimeUnit.NANOSECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new java.util.concurrent.CancellationException("interrupted");
            }
            if (o == null) {
                if (System.nanoTime() >= until) {
                    return null;
                }
                continue;
            }
            if (o == RERUN) {
                reruns++;
                continue;
            }
            if (o == END) {
                endSeen = true;
                return finish();
            }
            return (ServerFrame) o;
        }
    }

    private @Nullable ServerFrame finish() {
        VocalStackException e = error;
        if (e != null) {
            throw e;
        }
        return null;
    }

    public @Nullable ServerFrame next() {
        while (true) {
            if (endSeen) {
                return finish();
            }
            Object o;
            try {
                o = events.take();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new java.util.concurrent.CancellationException("interrupted");
            }
            if (o == RERUN) {
                reruns++;
                continue;
            }
            if (o == END) {
                endSeen = true;
                return finish();
            }
            return (ServerFrame) o;
        }
    }

    @Override
    public Iterator<ServerFrame> iterator() {
        return new Iterator<>() {
            private @Nullable ServerFrame pending;

            @Override
            public boolean hasNext() {
                if (pending != null) {
                    return true;
                }
                pending = RealtimeSession.this.next();
                return pending != null;
            }

            @Override
            public ServerFrame next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                ServerFrame f = Objects.requireNonNull(pending);
                pending = null;
                return f;
            }
        };
    }

    public static void paceRealtime(RealtimeSession session, byte[] pcm) {
        paceRealtime(session, pcm, 0.25, 1.0);
    }

    public static void paceRealtime(RealtimeSession session, byte[] pcm, double chunkSeconds, double speed) {
        int bps = 16000 * 4;
        int chunk = Math.max(4, ((int) (bps * chunkSeconds)) & ~3);
        long start = System.nanoTime();
        double sentS = 0;
        for (int off = 0; off < pcm.length; off += chunk) {
            int n = Math.min(chunk, pcm.length - off);
            session.sendAudio(pcm, off, n);
            sentS += n / (double) bps;
            long target = start + Math.round(sentS / speed * 1e9);
            long delay = target - System.nanoTime();
            if (delay > 0) {
                sleepPlain(delay / 1e9);
            }
        }
        session.eof();
    }

    private static double now() {
        return System.nanoTime() / 1e9;
    }

    private static void hand(@Nullable Consumer<ServerFrame> onFrame, ServerFrame frame) {
        if (onFrame == null) {
            return;
        }
        try {
            onFrame.accept(frame);
        } catch (RuntimeException ignored) {
        }
    }

    static double jittered(double seconds) {
        return seconds * uniform(1 - JITTER, 1 + JITTER);
    }

    static double uniform(double a, double b) {
        return a + (b - a) * ThreadLocalRandom.current().nextDouble();
    }

    static double size(String name, double value) {
        if (!Double.isFinite(value) || value < 0) {
            throw new IllegalArgumentException(name + " must be a finite number, 0 or more");
        }
        return value;
    }

    static @Nullable Long takenFrom(@Nullable String reason) {
        if (reason == null) {
            return null;
        }
        for (String part : reason.split(";")) {
            Matcher m = TAKEN.matcher(part);
            if (m.matches()) {
                return Long.parseLong(m.group(1));
            }
        }
        return null;
    }

    static @Nullable Double heartbeatS(@Nullable JsonNode ready) {
        if (ready == null) {
            return null;
        }
        JsonNode s = ready.get("heartbeatS");
        if (s == null || !s.isNumber()) {
            return null;
        }
        double v = s.asDouble();
        return Double.isFinite(v) && v > 0 ? v : null;
    }

    static @Nullable Long resumeFromOf(@Nullable JsonNode ready) {
        if (ready == null) {
            return null;
        }
        JsonNode n = ready.get("resumeFrom");
        if (n == null || !n.isIntegralNumber() || n.asLong() < 0) {
            return null;
        }
        return n.asLong();
    }

    static String withQuery(String url, String name, long value) {
        int hash = url.indexOf('#');
        String head = hash < 0 ? url : url.substring(0, hash);
        String tail = hash < 0 ? "" : url.substring(hash);
        return head + (head.contains("?") ? "&" : "?") + name + "=" + value + tail;
    }

    static String withResume(String url, long start) {
        return withQuery(url, "resume_from", start);
    }

    static String withResend(String url, double ms) {
        return ms >= 1 ? withQuery(url, "resend", (long) ms) : url;
    }

    static String withRefile(String url) {
        return withQuery(url, "refile", 1);
    }

    static String withOpus(String url) {
        int hash = url.indexOf('#');
        String head = hash < 0 ? url : url.substring(0, hash);
        String tail = hash < 0 ? "" : url.substring(hash);
        return head + (head.contains("?") ? "&" : "?") + "audio=opus" + tail;
    }

    static int bytesPerSecond(@Nullable Map<String, Object> options) {
        Object audio = options == null ? null : options.get("audio");
        long rate = 16000;
        long channels = 1;
        if (audio instanceof Map<?, ?> a) {
            Object r = a.get("sampleRate");
            Object c = a.get("channels");
            if (r instanceof Number n && n.longValue() > 0) {
                rate = n.longValue();
            }
            if (c instanceof Number n && n.longValue() > 0) {
                channels = n.longValue();
            }
        }
        return (int) (rate * channels * 4);
    }

    static long resendBytes(@Nullable Map<String, Object> options, double resendBufferS) {
        double s = size("resendBufferS", resendBufferS);
        Object input = options == null ? null : options.get("input");
        if (input instanceof Map<?, ?> m) {
            Object kind = m.get("kind");
            if ("file".equals(kind) || "url".equals(kind)) {
                return 0;
            }
        }
        return (long) Math.ceil(bytesPerSecond(options) * s);
    }

    static VocalStackException engineLost(@Nullable Integer closeCode) {
        String how = closeCode != null && closeCode != 0 ? " (close " + closeCode + ")" : "";
        return new VocalStackException("engine_lost", "The connection to the transcription engine closed before the realtime session finished" + how + "; open a new realtime session to continue.", true);
    }

    static VocalStackException framesGoneError() {
        return new VocalStackException("engine_lost", "The server restarted while the file was being sent and asked for it again from a byte before control frames that are no longer kept (the newest " + FILE_FRAMES + " are); send the file again in a new realtime session.", true);
    }

    static VocalStackException notReadable(long start) {
        return new VocalStackException("engine_lost", "The server restarted while the file was being sent and asked for it again from byte " + start + ", but this source can be read only once (a FIFO, a device, a stream); send the file again in a new realtime session.", true);
    }

    static VocalStackException fileChanged() {
        return new VocalStackException("engine_lost", "The server restarted while the file was being sent, and the file has changed since it was first read; send it again in a new realtime session.", true);
    }

    static VocalStackException notReadAgain(String cause) {
        return new VocalStackException("engine_lost", "The server restarted while the file was being sent, and the file could not be read again: " + cause, true);
    }
}
