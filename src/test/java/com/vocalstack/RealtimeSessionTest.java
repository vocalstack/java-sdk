package com.vocalstack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vocalstack.model.ServerFrame;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(30)
class RealtimeSessionTest {
    static final String COMMIT = "{\"type\":\"transcript.committed\",\"segment\":{\"seq\":%d,\"speaker\":0,\"start\":0,\"end\":1,\"text\":\"%s\",\"words\":[]}}";
    static final String DONE = "{\"type\":\"session.done\",\"reason\":\"eof\",\"stats\":{\"audioS\":1,\"processingS\":1,\"realtimeFactor\":1}}";

    static List<String> texts(RealtimeSession s) {
        List<String> out = new ArrayList<>();
        for (ServerFrame f : s) {
            if (f instanceof ServerFrame.TranscriptCommitted c) {
                out.add(c.segment().text());
            }
        }
        return out;
    }

    static RealtimeOptions opts() {
        return RealtimeOptions.builder().readyDeadline(Duration.ofSeconds(5)).build();
    }

    @Test
    void restartCloseWithTakenResendsFromThatByte() throws Exception {
        try (FakeWs ws = new FakeWs(List.of(
                c -> {
                    c.text("{\"type\":\"session.ready\"}");
                    c.until(x -> x.bytes() >= 6400);
                    c.close(1012, "restart;taken=3200");
                },
                c -> {
                    c.text("{\"type\":\"session.ready\"}");
                    c.until(x -> x.bytes() >= 3200 && x.sawEof());
                    c.text(String.format(COMMIT, 0, "carried on"));
                    c.text(DONE);
                    c.close(1000, "");
                }))) {
            RealtimeSession s = RealtimeSession.connect("s1", ws.url("/socket"), opts());
            s.sendAudio(new byte[6400]);
            s.eof();
            assertEquals(List.of("carried on"), texts(s));
            assertEquals("eof", s.doneReason());
            assertEquals("3200", ws.conns.get(1).query.get("resume_from"));
            assertEquals("30000", ws.conns.get(1).query.get("resend"));
            assertEquals(3200, ws.conns.get(1).bytes());
            s.close();
        }
    }

    @Test
    void droppedSocketReconnectsWithKeptAudioAndLastSeq() throws Exception {
        try (FakeWs ws = new FakeWs(List.of(
                c -> {
                    c.text("{\"type\":\"session.ready\"}");
                    c.text(String.format(COMMIT, 4, "before"));
                    c.until(x -> x.bytes() >= 3200);
                    c.drop();
                },
                c -> {
                    c.text("{\"type\":\"session.ready\",\"resumeFrom\":1000}");
                    c.until(x -> x.sawEof());
                    c.text(String.format(COMMIT, 5, "after"));
                    c.text(DONE);
                    c.close(1000, "");
                }))) {
            RealtimeSession s = RealtimeSession.connect("s2", ws.url("/socket"), opts());
            s.sendAudio(new byte[3200]);
            Thread.sleep(300);
            s.sendAudio(new byte[800]);
            s.eof();
            assertEquals(List.of("before", "after"), texts(s));
            FakeWs.Conn second = ws.conns.get(1);
            assertEquals("0", second.query.get("kept_from"));
            assertEquals("4", second.query.get("last_seq"));
            assertEquals(4000 - 1000, second.bytes());
            s.close();
        }
    }

    @Test
    void silentSocketIsDroppedAfterThreeHeartbeats() throws Exception {
        try (FakeWs ws = new FakeWs(List.of(
                c -> {
                    c.text("{\"type\":\"session.ready\",\"heartbeatS\":0.1}");
                    c.until(x -> false);
                },
                c -> {
                    c.text("{\"type\":\"session.ready\"}");
                    c.until(x -> x.sawEof());
                    c.text(String.format(COMMIT, 0, "back"));
                    c.text(DONE);
                    c.close(1000, "");
                }))) {
            RealtimeSession s = RealtimeSession.connect("s3", ws.url("/socket"), opts());
            assertEquals("1", ws.conns.get(0).query.get("heartbeat"));
            s.sendAudio(new byte[640]);
            Thread.sleep(1600);
            s.eof();
            assertEquals(List.of("back"), texts(s));
            assertEquals(2, ws.conns.size());
            assertTrue(ws.conns.get(1).query.containsKey("kept_from"));
            s.close();
        }
    }

    @Test
    void errorFrameEndsTheIteratorWithItsCode() throws Exception {
        AtomicLong lost = new AtomicLong();
        try (FakeWs ws = new FakeWs(List.of(c -> {
            c.text("{\"type\":\"session.ready\"}");
            c.text(String.format(COMMIT, 0, "first"));
            c.text("{\"type\":\"error\",\"code\":\"slow_consumer\",\"message\":\"too slow\",\"retryable\":false}");
            c.close(1011, "");
        }))) {
            RealtimeSession s = RealtimeSession.connect("s4", ws.url("/socket"), opts().toBuilder().onAudioLost(lost::addAndGet).build());
            List<String> got = new ArrayList<>();
            VocalStackException e = assertThrows(VocalStackException.class, () -> {
                for (ServerFrame f : s) {
                    if (f instanceof ServerFrame.TranscriptCommitted c) {
                        got.add(c.segment().text());
                    }
                }
            });
            assertEquals("slow_consumer", e.code());
            assertEquals(List.of("first"), got);
            s.sendAudio(new byte[100]);
            assertEquals(100, lost.get());
            s.close();
        }
    }

    @Test
    void closeStopsTheSessionThread() throws Exception {
        try (FakeWs ws = new FakeWs(List.of(c -> {
            c.text("{\"type\":\"session.ready\"}");
            c.until(x -> false);
        }))) {
            RealtimeSession s = RealtimeSession.connect("closing", ws.url("/socket"), opts());
            s.close();
            assertNull(s.next(Duration.ofSeconds(5)));
            long deadline = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < deadline && Thread.getAllStackTraces().keySet().stream().anyMatch(t -> t.getName().equals("vocalstack-realtime-closing"))) {
                Thread.sleep(20);
            }
            assertFalse(Thread.getAllStackTraces().keySet().stream().anyMatch(t -> t.getName().equals("vocalstack-realtime-closing")));
        }
    }

    @Test
    void fileSessionSendsTheWholeFileAgainAfterARestart(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("talk.mp3");
        byte[] data = new byte[300_000];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) i;
        }
        Files.write(file, data);
        try (FakeWs ws = new FakeWs(List.of(
                c -> {
                    c.text("{\"type\":\"session.ready\"}");
                    c.until(x -> x.sawEof());
                    c.text(String.format(COMMIT, 0, "dropped run"));
                    c.close(1012, "restart");
                },
                c -> {
                    c.text("{\"type\":\"session.ready\"}");
                    c.until(x -> x.sawEof());
                    c.text(String.format(COMMIT, 0, "second run"));
                    c.text(DONE);
                    c.close(1000, "");
                }))) {
            RealtimeSession s = RealtimeSession.connect("file", ws.url("/socket"), opts().toBuilder().inputKind("file").refile(true).resendBufferBytes(0L).build());
            s.sendFile(file);
            RealtimeTranscript t = Realtime.collect(s, null);
            assertEquals("second run", t.text());
            assertEquals(1, s.reruns());
            assertEquals("1", ws.conns.get(1).query.get("refile"));
            assertEquals(data.length, ws.conns.get(0).bytes());
            assertEquals(data.length, ws.conns.get(1).bytes());
            s.close();
        }
    }

    @Test
    void refusedUpgradeCarriesTheEnvelope() throws Exception {
        WsConn.OpenFailure f = WsConn.upgradeRefused(410, "{\"code\":\"session_expired\",\"message\":\"late\",\"data\":{\"retryable\":false}}", null);
        assertEquals("session_expired", f.code());
        assertEquals("capacity_exceeded", WsConn.upgradeRefused(503, "", null).code());
        assertEquals("unavailable", WsConn.upgradeRefused(503, "{\"code\":\"unavailable\",\"message\":\"waking\",\"data\":{\"retryable\":true}}", null).code());
        assertEquals("capacity_exceeded", WsConn.upgradeRefused(502, "<html>", null).code());
    }

    @Test
    void helpers() {
        assertEquals(48000L, RealtimeSession.takenFrom("restart; TAKEN = 48000"));
        assertNull(RealtimeSession.takenFrom("restart"));
        assertEquals("ws://x/s?a=1&resume_from=5#h", RealtimeSession.withResume("ws://x/s?a=1#h", 5));
        assertEquals("ws://x/s?audio=opus", RealtimeSession.withOpus("ws://x/s"));
        assertEquals("ws://x/s", RealtimeSession.withResend("ws://x/s", 0.5));
        assertEquals(0, RealtimeSession.resendBytes(java.util.Map.of("input", java.util.Map.of("kind", "file")), 30));
        assertEquals(1_920_000, RealtimeSession.resendBytes(null, 30));
    }
}
