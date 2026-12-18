package com.vocalstack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.vocalstack.model.Broadcast;
import com.vocalstack.model.CreateBroadcast;
import com.vocalstack.model.Health;
import com.vocalstack.model.LatencyMode;
import com.vocalstack.model.ServerFrame;
import com.vocalstack.model.SessionOptions;
import com.vocalstack.model.Transcription;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ClientTest {
    record Seen(String method, String uri, com.sun.net.httpserver.Headers headers, String body) {
    }

    record Answer(int status, Map<String, String> headers, String body) {
        static Answer json(int status, String body) {
            return new Answer(status, Map.of("content-type", "application/json"), body);
        }
    }

    HttpServer server;
    final List<Seen> seen = new CopyOnWriteArrayList<>();

    String serve(Function<Seen, Answer> handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", (HttpExchange ex) -> {
            Seen s = new Seen(ex.getRequestMethod(), ex.getRequestURI().toString(), ex.getRequestHeaders(), new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            seen.add(s);
            Answer a = handler.apply(s);
            a.headers().forEach((k, v) -> ex.getResponseHeaders().add(k, v));
            byte[] b = a.body().getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(a.status(), b.length == 0 ? -1 : b.length);
            if (b.length > 0) {
                ex.getResponseBody().write(b);
            }
            ex.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    static final String ERR = "{\"defined\":true,\"code\":\"%s\",\"status\":%d,\"message\":\"%s\",\"data\":{\"retryable\":%s%s}}";

    @Test
    void sendsTheKeyAndReadsAModel() throws Exception {
        String base = serve(s -> Answer.json(200, "{\"status\":\"ok\",\"future\":1}"));
        try (VocalStack vs = VocalStack.builder().baseUrl(base).apiKey("vs_key_1").actingPrincipal("ws-1").deviceId("dev").build()) {
            Health h = vs.meta().health();
            assertEquals("ok", String.valueOf(h.status()));
            Seen s = seen.get(0);
            assertEquals("Bearer vs_key_1", s.headers().getFirst("authorization"));
            assertEquals("ws-1", s.headers().getFirst("x-acting-principal"));
            assertEquals("dev", s.headers().getFirst("x-device-id"));
        }
    }

    @Test
    void tokenSupplierIsReadPerRequest() throws Exception {
        String base = serve(s -> Answer.json(200, "{\"status\":\"ok\"}"));
        int[] n = {0};
        try (VocalStack vs = VocalStack.builder().baseUrl(base).token(() -> "tok-" + (++n[0])).build()) {
            vs.meta().health();
            vs.meta().health();
        }
        assertEquals("Bearer tok-1", seen.get(0).headers().getFirst("authorization"));
        assertEquals("Bearer tok-2", seen.get(1).headers().getFirst("authorization"));
        assertThrows(IllegalArgumentException.class, () -> VocalStack.builder().apiKey("a").token("b").build());
    }

    @Test
    void errorsKeepStatusCodeDetailsAndBody() throws Exception {
        String base = serve(s -> Answer.json(409, String.format(ERR, "conflict", 409, "taken", "false", ",\"details\":{\"suggestions\":[\"x-2\"]}")));
        try (VocalStack vs = VocalStack.builder().baseUrl(base).apiKey("k").build()) {
            VocalStackException e = assertThrows(VocalStackException.class, () -> vs.broadcasts().create(CreateBroadcast.builder().name("x").build()));
            assertEquals("conflict", e.code());
            assertEquals(409, e.status());
            assertEquals("taken", e.getMessage());
            assertEquals(Map.of("suggestions", List.of("x-2")), e.details());
            assertTrue(e.body().contains("\"conflict\""));
            CompletionException async = assertThrows(CompletionException.class, () -> vs.broadcasts().getAsync("b").join());
            assertInstanceOf(VocalStackException.class, async.getCause());
        }
    }

    @Test
    void retriesARateLimitAfterRetryAfter() throws Exception {
        int[] n = {0};
        String base = serve(s -> ++n[0] == 1
                ? new Answer(429, Map.of("content-type", "application/json", "retry-after", "0"), String.format(ERR, "rate_limited", 429, "slow down", "true", ""))
                : Answer.json(200, "{\"id\":\"b1\",\"name\":\"B\"}"));
        try (VocalStack vs = VocalStack.builder().baseUrl(base).apiKey("k").build()) {
            Broadcast b = vs.broadcasts().get("b1");
            assertEquals("b1", b.id());
            assertEquals(2, seen.size());
        }
    }

    @Test
    void unavailableIsRetriedOnlyWhenItCannotRunTwice() throws Exception {
        String base = serve(s -> new Answer(503, Map.of("content-type", "application/json", "retry-after", "0"), String.format(ERR, "unavailable", 503, "waking", "true", "")));
        try (VocalStack vs = VocalStack.builder().baseUrl(base).apiKey("k").maxRetries(1).build()) {
            VocalStackException post = assertThrows(VocalStackException.class, () -> vs.broadcasts().create(CreateBroadcast.builder().name("x").build()));
            assertEquals("unavailable", post.code());
            assertEquals(0.0, post.retryAfterSeconds());
            assertEquals(1, seen.size());
            assertThrows(VocalStackException.class, () -> vs.broadcasts().create(CreateBroadcast.builder().name("x").build(), RequestOptions.idempotencyKey("idem")));
            assertEquals(3, seen.size());
            assertEquals("idem", seen.get(2).headers().getFirst("idempotency-key"));
        }
    }

    @Test
    void oauthErrorsUseTheirErrorField() throws Exception {
        String base = serve(s -> Answer.json(400, "{\"error\":\"invalid_grant\",\"error_description\":\"used\"}"));
        try (VocalStack vs = VocalStack.builder().baseUrl(base).apiKey("k").build()) {
            VocalStackException e = assertThrows(VocalStackException.class, () -> vs.connect().token("c", "v", "https://x/cb"));
            assertEquals("invalid_grant", e.code());
            assertEquals("used", e.getMessage());
            assertNull(seen.get(0).headers().getFirst("authorization"));
            assertTrue(seen.get(0).body().contains("grant_type=authorization_code"));
        }
    }

    @Test
    void listsReadEveryPageAndEncodeQueries() throws Exception {
        String base = serve(s -> s.uri().contains("cursor=c2")
                ? Answer.json(200, "{\"transcriptions\":[{\"id\":\"t2\"}],\"nextCursor\":null}")
                : Answer.json(200, "{\"transcriptions\":[{\"id\":\"t1\"}],\"nextCursor\":\"c2\"}"));
        try (VocalStack vs = VocalStack.builder().baseUrl(base).apiKey("k").build()) {
            List<Transcription> all = vs.transcriptions().list("all", TranscriptionFilters.create().q("a b").shared(true).createdAfter(LocalDate.of(2026, 1, 2)).metadata("preacher", "John"));
            assertEquals(List.of("t1", "t2"), Transcriptions.ids(all));
            String first = seen.get(0).uri();
            assertTrue(first.contains("lifecycle=all"), first);
            assertTrue(first.contains("q=a+b"), first);
            assertTrue(first.contains("shared=true"), first);
            assertTrue(first.contains("createdAfter=2026-01-02"), first);
            assertTrue(first.contains("metadata%5Bpreacher%5D=John"), first);
        }
    }

    @Test
    void pathSegmentsAreEscapedAndRedirectsGiveTheirLocation() throws Exception {
        String base = serve(s -> s.uri().contains("/audio")
                ? new Answer(302, Map.of("location", "https://media.example.com/a.mp3"), "")
                : new Answer(204, Map.of(), ""));
        try (VocalStack vs = VocalStack.builder().baseUrl(base).apiKey("k").build()) {
            vs.billing().deletePaymentMethod("pm_1/a b");
            assertEquals("/v1/billing/payment-methods/pm_1%2Fa%20b", seen.get(0).uri());
            assertEquals("https://media.example.com/a.mp3", vs.transcriptions().audio("t1", Transcriptions.AudioOptions.create().kind("source")));
        }
    }

    @Test
    void cancellingAnAsyncCallCancelsIt() throws Exception {
        String base = serve(s -> {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException ignored) {
            }
            return Answer.json(200, "{\"status\":\"ok\"}");
        });
        try (VocalStack vs = VocalStack.builder().baseUrl(base).apiKey("k").build()) {
            CompletableFuture<Health> f = vs.meta().healthAsync();
            assertTrue(f.cancel(true));
            assertTrue(f.isCancelled());
        }
    }

    @Test
    void modelsAreOpenAndRoundTrip() throws Exception {
        assertEquals("fast", LatencyMode.of("fast").value());
        assertEquals(LatencyMode.FAST, LatencyMode.of("fast"));
        String json = Json.write(SessionOptions.builder().latencyMode(LatencyMode.of("turbo-2030")).spokenLanguage("en").build());
        assertEquals("{\"latencyMode\":\"turbo-2030\",\"spokenLanguage\":\"en\"}", json);
        assertNull(Frames.parseServerFrame("{\"type\":\"future.thing\",\"x\":1}"));
        ServerFrame f = Frames.parseServerFrame("{\"type\":\"session.done\",\"reason\":\"brand_new\",\"stats\":{\"audioS\":1},\"extra\":true}");
        assertInstanceOf(ServerFrame.SessionDone.class, f);
        assertEquals("brand_new", ((ServerFrame.SessionDone) f).reason().value());
        com.vocalstack.model.CaptureSource other = Json.MAPPER.readValue("{\"kind\":\"satellite\",\"dish\":3}", com.vocalstack.model.CaptureSource.class);
        assertInstanceOf(com.vocalstack.model.CaptureSource.Other.class, other);
        assertEquals("{\"kind\":\"satellite\",\"dish\":3}", Json.write(other));
    }

    @Test
    void numbersInQueriesReadAsWritten() {
        assertEquals("0", Req.text(0.0));
        assertEquals("4.5", Req.text(4.5));
        assertEquals("0.00001", Req.text(1e-5));
        assertEquals("true", Req.text(true));
        List<String> out = new ArrayList<>();
        out.add(Req.seg("a/b c~*"));
        assertEquals(List.of("a%2Fb%20c~%2A"), out);
    }
}
