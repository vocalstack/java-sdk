package com.vocalstack;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jspecify.annotations.Nullable;

final class WsConn implements WebSocket.Listener {
    sealed interface In permits Text, Binary, Closed, Failed {
    }

    record Text(String text) implements In {
    }

    record Binary(byte[] data) implements In {
    }

    record Closed(int code, String reason) implements In {
    }

    record Failed(@Nullable Throwable cause) implements In {
    }

    static final class SendFailed extends Exception {
        private static final long serialVersionUID = 1L;

        SendFailed(@Nullable Throwable cause) {
            super(cause);
        }
    }

    final LinkedBlockingDeque<In> inbox = new LinkedBlockingDeque<>();
    volatile @Nullable WebSocket ws;
    volatile long heardAt = System.nanoTime();
    volatile boolean closeFrameSeen;
    volatile int closeCode = -1;
    volatile String closeReason = "";
    volatile boolean ended;
    volatile boolean wentSilent;
    volatile @Nullable JsonNode ready;
    private final StringBuilder textPart = new StringBuilder();
    private final ByteArrayOutputStream binPart = new ByteArrayOutputStream();
    private final Object sendLock = new Object();

    static CompletableFuture<WsConn> open(HttpClient http, String url, Map<String, String> headers, Duration timeout) {
        WsConn c = new WsConn();
        WebSocket.Builder b = http.newWebSocketBuilder().connectTimeout(timeout);
        for (Map.Entry<String, String> e : headers.entrySet()) {
            b.header(e.getKey(), e.getValue());
        }
        CompletableFuture<WsConn> out = new CompletableFuture<>();
        CompletableFuture<WebSocket> f;
        try {
            f = b.buildAsync(URI.create(url), c);
        } catch (IllegalArgumentException e) {
            out.completeExceptionally(e);
            return out;
        }
        f.orTimeout(timeout.toMillis() + 50, TimeUnit.MILLISECONDS).whenComplete((ws, err) -> {
            if (err != null) {
                out.completeExceptionally(Futures.unwrap(err));
            } else {
                c.ws = ws;
                if (out.isCancelled()) {
                    ws.abort();
                } else {
                    out.complete(c);
                }
            }
        });
        out.whenComplete((v, e) -> {
            if (out.isCancelled()) {
                f.cancel(true);
            }
        });
        return out;
    }

    @Override
    public void onOpen(WebSocket webSocket) {
        this.ws = webSocket;
        heardAt = System.nanoTime();
        webSocket.request(1);
    }

    @Override
    public @Nullable CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
        heardAt = System.nanoTime();
        textPart.append(data);
        if (last) {
            String s = textPart.toString();
            textPart.setLength(0);
            inbox.add(new Text(s));
        }
        webSocket.request(1);
        return null;
    }

    @Override
    public @Nullable CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer data, boolean last) {
        heardAt = System.nanoTime();
        byte[] b = new byte[data.remaining()];
        data.get(b);
        binPart.writeBytes(b);
        if (last) {
            byte[] all = binPart.toByteArray();
            binPart.reset();
            inbox.add(new Binary(all));
        }
        webSocket.request(1);
        return null;
    }

    @Override
    public @Nullable CompletionStage<?> onPing(WebSocket webSocket, ByteBuffer message) {
        heardAt = System.nanoTime();
        webSocket.request(1);
        return null;
    }

    @Override
    public @Nullable CompletionStage<?> onPong(WebSocket webSocket, ByteBuffer message) {
        heardAt = System.nanoTime();
        webSocket.request(1);
        return null;
    }

    @Override
    public @Nullable CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
        if (statusCode == 1006) {
            ended = true;
            inbox.add(new Failed(null));
            return null;
        }
        heardAt = System.nanoTime();
        closeCode = statusCode;
        closeReason = reason == null ? "" : reason;
        closeFrameSeen = true;
        ended = true;
        inbox.add(new Closed(statusCode, closeReason));
        return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
        ended = true;
        inbox.add(new Failed(error));
    }

    void sendText(String text) throws SendFailed {
        send(true, text.getBytes(StandardCharsets.UTF_8), text);
    }

    void sendBinary(byte[] data) throws SendFailed {
        send(false, data, null);
    }

    private void send(boolean text, byte[] data, @Nullable String s) throws SendFailed {
        WebSocket w = ws;
        if (w == null || w.isOutputClosed() || ended && !closeFrameSeen) {
            throw new SendFailed(null);
        }
        synchronized (sendLock) {
            CompletableFuture<WebSocket> f;
            try {
                f = text ? w.sendText(s == null ? "" : s, true) : w.sendBinary(ByteBuffer.wrap(data), true);
            } catch (RuntimeException e) {
                throw new SendFailed(e);
            }
            try {
                f.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new SendFailed(e);
            } catch (ExecutionException e) {
                throw new SendFailed(e.getCause());
            }
        }
    }

    boolean trySendText(String text) {
        try {
            sendText(text);
            return true;
        } catch (SendFailed e) {
            return false;
        }
    }

    void close() {
        WebSocket w = ws;
        if (w == null) {
            return;
        }
        try {
            if (!w.isOutputClosed()) {
                w.sendClose(WebSocket.NORMAL_CLOSURE, "").orTimeout(2, TimeUnit.SECONDS).whenComplete((v, e) -> {
                    CompletableFuture.delayedExecutor(2, TimeUnit.SECONDS).execute(w::abort);
                });
            } else {
                w.abort();
            }
        } catch (RuntimeException e) {
            w.abort();
        }
    }

    void abort() {
        ended = true;
        WebSocket w = ws;
        if (w != null) {
            w.abort();
        }
        inbox.add(new Failed(null));
    }

    @Nullable In poll(long nanos) {
        try {
            return nanos <= 0 ? inbox.poll() : inbox.poll(nanos, TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    static OpenFailure refusal(Throwable err, double deadlineS) {
        Throwable t = Futures.unwrap(err);
        if (t instanceof WebSocketHandshakeException h) {
            int status = h.getResponse().statusCode();
            Object body = h.getResponse().body();
            String text = body instanceof byte[] b ? new String(b, StandardCharsets.UTF_8) : body == null ? null : String.valueOf(body);
            OpenFailure f = upgradeRefused(status, text, h.getResponse().headers().map());
            f.answered = true;
            if (status == 503) {
                f.retryAfterS = retryAfter(h.getResponse().headers().firstValue("retry-after").orElse(null));
            }
            return f;
        }
        if (t instanceof HttpTimeoutException || t instanceof TimeoutException) {
            return new OpenFailure("capacity_exceeded", "the upgrade was not answered within " + seconds(deadlineS) + "s", true, null, null, null, t);
        }
        if (t instanceof IllegalArgumentException) {
            return new OpenFailure("engine_unavailable", "connect failed: " + t.getMessage(), false, null, null, null, t);
        }
        if (t instanceof IOException) {
            OpenFailure f = new OpenFailure("engine_unavailable", "connect failed: " + t, true, null, null, null, t);
            f.unanswered = true;
            return f;
        }
        return new OpenFailure("engine_unavailable", "connect failed: " + t, true, null, null, null, t);
    }

    static OpenFailure upgradeRefused(int status, @Nullable String body, @Nullable Map<String, java.util.List<String>> headers) {
        VocalStackException env = Transport.fromEnvelope(body, status, headers);
        boolean ours = !"internal".equals(env.code()) || isEnvelope(body);
        if (status == 503) {
            if ("unavailable".equals(env.code()) && ours) {
                return OpenFailure.of(env);
            }
            return new OpenFailure("capacity_exceeded", "stream host answered 503 (fleet saturated)", true, 503, null, headers, null);
        }
        if ((status == 502 || status == 504) && !ours) {
            return new OpenFailure("capacity_exceeded", "stream host answered " + status + " (no engine answered in time)", true, status, null, headers, null);
        }
        return OpenFailure.of(env);
    }

    private static boolean isEnvelope(@Nullable String body) {
        if (body == null || body.isEmpty()) {
            return false;
        }
        try {
            return Json.MAPPER.readTree(body).path("code").isTextual();
        } catch (IOException e) {
            return false;
        }
    }

    static @Nullable Double retryAfter(@Nullable String value) {
        if (value == null) {
            return null;
        }
        try {
            double s = Double.parseDouble(value.trim());
            if (!Double.isFinite(s)) {
                return null;
            }
            return Math.max(0.0, s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String seconds(double s) {
        return s == Math.rint(s) ? String.valueOf((long) s) + ".0" : String.valueOf(s);
    }

    static final class OpenFailure extends VocalStackException {
        private static final long serialVersionUID = 1L;
        boolean answered;
        boolean unanswered;
        @Nullable Double retryAfterS;
        boolean restart;
        @Nullable Long restartTaken;

        OpenFailure(String code, String message, boolean retryable, @Nullable Integer status, @Nullable Object details, @Nullable Map<String, java.util.List<String>> headers, @Nullable Throwable cause) {
            super(code, message, retryable, status, details, headers, null, cause);
        }

        static OpenFailure of(VocalStackException e) {
            return new OpenFailure(e.code(), e.getMessage() == null ? e.code() : e.getMessage(), e.retryable(), e.status(), e.details(), e.headers(), null);
        }
    }
}
