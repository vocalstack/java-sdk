package com.vocalstack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.vocalstack.model.TranscriptSnapshot;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(30)
class SubscriptionTest {
    static final String LINE = "{\"type\":\"transcript.committed\",\"cursor\":%d,\"segment\":{\"seq\":%d,\"speaker\":0,\"start\":0,\"end\":1,\"text\":\"line\",\"words\":[]}}";

    @Test
    void framesHeldDuringACatchUpArriveWhenTheSocketClosesMeanwhileAndClosedComesLast() throws Exception {
        CountDownLatch gone = new CountDownLatch(1);
        try (FakeWs ws = new FakeWs(List.of(c -> {
            c.text("{\"type\":\"subscribe.ready\",\"lastSeq\":0}");
            c.text(String.format(LINE, 2, 2));
            c.text(String.format(LINE, 3, 3));
            c.close(1000, "over");
            gone.countDown();
        }))) {
            Transport t = new Transport(null, "k", null, null, null, null, 0, Duration.ofSeconds(5));
            Subscription sub = Subscription.open(t, "tx", ws.url("/v1/transcriptions/tx/subscribe"), Map.of(), Subscription.Options.create(), after -> {
                if (after == null) {
                    return TranscriptSnapshot.builder().lastSeq(0L).build();
                }
                try {
                    gone.await(5, TimeUnit.SECONDS);
                    Thread.sleep(300);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return TranscriptSnapshot.builder().lastSeq(1L).build();
            });
            List<String> got = new ArrayList<>();
            for (Subscription.Event ev : sub) {
                if (ev instanceof Subscription.Snapshot s) {
                    got.add("snapshot:" + s.reason());
                } else if (ev instanceof Subscription.Frame f) {
                    got.add("frame" + f.seq());
                } else if (ev instanceof Subscription.Closed cl) {
                    got.add("closed:" + cl.reason());
                }
            }
            assertEquals(List.of("snapshot:initial", "snapshot:gap", "frame2", "frame3", "closed:over"), got);
            assertEquals(3, sub.cursor());
        }
    }
}
