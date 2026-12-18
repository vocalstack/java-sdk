---
name: vocalstack
description: Use when writing Java or Kotlin code that calls the VocalStack speech API with the com.vocalstack:vocalstack library, for example to transcribe an audio or video URL or a local file, stream live audio for realtime transcription, fetch or export a transcript (PDF, XLSX, SRT, VTT, text, Markdown, JSON), or search transcripts. Covers installing, API keys, base URLs, five copy-paste programs and error handling (401, 402, 403, 429).
---

# VocalStack Java SDK

The VocalStack API transcribes speech (files, links, live audio), with speaker
labels and translation. The `com.vocalstack:vocalstack` library (Java 17 or
newer) has one client, `VocalStack`, with one group per resource:
`vs.transcriptions()`, `vs.broadcasts()`, `vs.search()`, `vs.realtime()` and a
few more (listed at the end). Answers are records in `com.vocalstack.model`
with the wire's camelCase names (`tx.shareCode()`). Every call blocks; each has
an `Async` twin returning a `CompletableFuture`.

## What is what

- A **transcription** is a file, a link, a microphone or a stream, transcribed
  and stored. Create one with `vs.transcriptions().create(...)`. Its id is what
  you read the transcript and exports with:
  `vs.transcriptions().transcript(tx.id())`. A live one is one continuous
  transcript however often it is paused and resumed.
- A **job** is a file or link transcription's work:
  `vs.transcriptions().waitForJob(tx.id())` polls it until it is `done` or
  `failed` (`Transcriptions.WaitOptions.create().onProgress(job -> ...)` sees
  each read: `job.state()`, `job.progress().pct()`).
- A **broadcast** is a link listeners open to follow a live transcription.
- A **realtime session** (`vs.realtime()`) is a socket you stream audio into
  and read the transcript from. Nothing is stored. "Session" means only this.

## Install

```xml
<dependency>
    <groupId>com.vocalstack</groupId>
    <artifactId>vocalstack</artifactId>
    <version>2.9.0</version>
</dependency>
```

Gradle: `implementation("com.vocalstack:vocalstack:2.9.0")`. Live
transcription (program 4) also needs `ffmpeg` on PATH.

Speaker numbers start at 0. A speaker of `-1` means speaker labels were off
for that transcription, so print the text without a speaker.

## Auth and base URL

- Read the key from `VOCALSTACK_API_KEY` and pass it to `.apiKey(...)`. It goes
  out as `Authorization: Bearer <key>`, also on sockets.
- An API key starts with `vs_key_`. Every call is real usage on the account's
  plan and limits.
- Keys are for servers. Never ship a key in an app people install or in a URL.
  A client app uses a signed-in person's token instead:
  `.token(() -> currentAccessToken())`, read before every request.
- Scopes: `read` (read transcripts, search, export), `write` (transcribe files
  and links, open realtime sessions, change things), `recordings:publish`
  (start, pause and stop a stored live transcription and send it audio), or `*`.
- Base URL: `https://api.vocalstack.com` (the default). Override it with
  `VOCALSTACK_BASE_URL` (for example, a local or staging server).

Every program below opens the client the same way (`VocalStack.fromEnv()`
reads both variables), and closes it with try-with-resources.

## 1. Transcribe a URL and wait for the result

The server fetches the link itself, so it must be a public http(s) address.
Private, loopback and cloud-metadata addresses are refused.

```java
import com.vocalstack.VocalStack;
import com.vocalstack.model.CreateTranscription;
import com.vocalstack.model.SentenceView;
import com.vocalstack.model.Transcription;
import com.vocalstack.model.TranscriptionJob;

public class FromUrl {
    public static void main(String[] args) {
        try (VocalStack vs = VocalStack.fromEnv()) {
            Transcription tx = vs.transcriptions().create(CreateTranscription.builder()
                    .url("https://raw.githubusercontent.com/openai/whisper/main/tests/jfk.flac")
                    .name("JFK sample")
                    .build());
            TranscriptionJob job = vs.transcriptions().waitForJob(tx.id()); // queued -> fetching -> transcribing -> done | failed
            if (!"done".equals(job.state().value())) {
                throw new IllegalStateException("transcription " + job.state() + ": " + job.error());
            }
            for (SentenceView s : vs.transcriptions().transcript(tx.id()).sentences()) {
                System.out.println(s.speaker() >= 0 ? "[speaker " + s.speaker() + "] " + s.text() : s.text());
            }
            System.out.println("transcription id " + tx.id());
        }
    }
}
```

## 2. Transcribe a local file

```java
import com.vocalstack.Upload;
import com.vocalstack.VocalStack;
import com.vocalstack.model.CreateTranscription;
import com.vocalstack.model.SentenceView;
import com.vocalstack.model.SettingsPatch;
import com.vocalstack.model.SpeakerLabels;
import com.vocalstack.model.Transcription;
import com.vocalstack.model.TranscriptionJob;
import java.nio.file.Path;
import java.util.stream.Collectors;

public class FromFile {
    public static void main(String[] args) { // mp3, wav, flac, ogg, m4a, mp4 ...
        try (VocalStack vs = VocalStack.fromEnv()) {
            Transcription tx = vs.transcriptions().create(
                    Upload.of(Path.of(args[0])), // also Upload.of(bytes, "name.mp3") or Upload.of(inputStream, "name.mp3")
                    CreateTranscription.builder()
                            // Both optional; "auto" (default) | "on" | "off". Off unless asked for: settings summary,
                            // title, summaryTranslations, translationTts, and shareLink(true) (a public share link).
                            .settings(SettingsPatch.builder().spokenLanguage("en").speakerLabels(SpeakerLabels.of("on")).build())
                            .build());
            TranscriptionJob job = vs.transcriptions().waitForJob(tx.id());
            if (!"done".equals(job.state().value())) {
                throw new IllegalStateException("transcription " + job.state() + ": " + job.error());
            }
            System.out.println(vs.transcriptions().transcript(tx.id()).sentences().stream()
                    .map(SentenceView::text).collect(Collectors.joining(" ")));
        }
    }
}
```

## 3. Fetch a transcript or an export file

The transcript holds segments (with word timings), sentences and speakers.
Export formats are `pdf`, `xlsx`, `srt`, `vtt`, `txt`, `md` and `json`; pass
`Transcriptions.ExportOptions.create()` with `.lang("<code>")` for a translated
file, `.speakerLabels("off")` (or `"on"`, `"auto"`), `.timestamps("off")`,
`.startS(...)`/`.endS(...)` for one part and `.summary(true)`. `export` returns
the file's bytes. `transcriptions().get(id)` and `transcriptions().summary(id)`
carry `keyPoints()` (3 to 7 sentences) beside the summary of a transcription
over five minutes.

```java
import com.vocalstack.VocalStack;
import com.vocalstack.model.TranscriptSnapshot;
import java.nio.file.Files;
import java.nio.file.Path;

public class Fetch {
    public static void main(String[] args) throws Exception {
        try (VocalStack vs = VocalStack.fromEnv()) {
            TranscriptSnapshot snap = vs.transcriptions().transcript(args[0]);
            System.out.println(snap.segments().size() + " segments, " + snap.sentences().size() + " sentences, state " + snap.state());
            Files.write(Path.of("transcript.srt"), vs.transcriptions().export(args[0], "srt"));
        }
    }
}
```

## 4. Live transcription from a microphone or a file

A live transcription takes raw PCM: 32-bit float little-endian, 16 kHz, mono.
Create it, start it, and open the publisher socket the grant names. Here
ffmpeg decodes a file, and `RealtimeSession.paceRealtime` sends it at realtime
speed and then calls `eof()`. For a microphone, give ffmpeg's stdout to
`stream.sendStream(inputStream)` as it arrives (`-f avfoundation -i :0` on
macOS, `-f pulse -i default` on Linux).

```java
import com.vocalstack.RealtimeOptions;
import com.vocalstack.RealtimeSession;
import com.vocalstack.VocalStack;
import com.vocalstack.model.CreateLiveTranscription;
import com.vocalstack.model.PublishGrant;
import com.vocalstack.model.SentenceView;
import com.vocalstack.model.ServerFrame;
import com.vocalstack.model.Settings;
import com.vocalstack.model.Transcription;
import java.time.Duration;
import java.util.stream.Collectors;

public class LiveDemo {
    public static void main(String[] args) throws Exception {
        try (VocalStack vs = VocalStack.fromEnv()) {
            Transcription tx = vs.transcriptions().createLive(CreateLiveTranscription.builder()
                    .name("Live demo").settings(Settings.builder().spokenLanguage("en").build()).build());
            PublishGrant grant = vs.transcriptions().start(tx.id());

            Process ffmpeg = new ProcessBuilder("ffmpeg", "-loglevel", "error", "-i", args[0],
                    "-f", "f32le", "-ac", "1", "-ar", "16000", "-").start();
            byte[] pcm = ffmpeg.getInputStream().readAllBytes();

            // A cold engine can take a while to load, so allow a long ready deadline.
            try (RealtimeSession stream = vs.transcriptions().publish(grant, RealtimeOptions.builder().readyDeadline(Duration.ofSeconds(180)).build())) {
                Thread feeder = new Thread(() -> RealtimeSession.paceRealtime(stream, pcm)); // then eof(), which ends the transcription
                feeder.start();
                for (ServerFrame event : stream) {
                    if (event instanceof ServerFrame.TranscriptCommitted c) {
                        System.out.println("[speaker " + c.segment().speaker() + "] " + c.segment().text());
                    }
                }
                feeder.join();
            }

            // To end it without eof(): vs.transcriptions().pause(tx.id()), then vs.transcriptions().stop(tx.id()).
            // A stopped transcription cannot be started again: create a new one.
            System.out.println("final: " + vs.transcriptions().transcript(tx.id()).sentences().stream()
                    .map(SentenceView::text).collect(Collectors.joining(" ")));
        }
    }
}
```

To transcribe without storing anything, use a realtime session instead:
`vs.realtime().transcribeFile(Path.of("talk.mp3"), SessionOptions.builder().build()).text()`.

## 5. Search transcripts

```java
import com.vocalstack.Search;
import com.vocalstack.VocalStack;
import com.vocalstack.model.SearchHit;
import com.vocalstack.model.VectorHit;

public class Find {
    public static void main(String[] args) { // 2+ characters
        try (VocalStack vs = VocalStack.fromEnv()) {
            for (SearchHit h : vs.search().query(args[0], Search.QueryOptions.create().limit(5)).hits()) {
                System.out.printf("%s @ %.1fs [speaker %s]: %s (transcription %s)%n", h.linkName(), h.mediaStart(), h.speaker(), h.text(), h.transcriptionId());
            }
            // By meaning, in any language, even with none of the words (vector search).
            for (VectorHit h : vs.search().vector("how much does housing cost").hits()) {
                System.out.printf("%.2f %s %s%n", h.similarity(), h.passage().mediaStart(), h.passage().text());
            }
        }
    }
}
```

Each vector hit's `passage()` is its whole paragraph: give the passages to
your own model as context to answer questions about what was said (RAG). Pay
as you go counts 60 an hour (`allowance()`); Premium and Enterprise have no
limit.

## Errors

A failed call throws `com.vocalstack.VocalStackException` (unchecked) with
`code()`, `getMessage()`, `status()`, `retryable()`, `details()` (the body's
`data.details`), `headers()`, `body()` and `retryAfterSeconds()` (from
`Retry-After`). A `429`, and a `503 unavailable` on a call that is safe to
repeat, is retried for you after its `Retry-After`, twice by default
(`.maxRetries(n)` on the builder). An `Async` call's future completes with the
same exception (wrapped in `CompletionException` by `join()`).

| Status | `code` | What to do |
|---|---|---|
| 401 | `invalid_token`, `key_expired`, `key_revoked` | Check `VOCALSTACK_API_KEY`. Use the replacement key, or create a new one. |
| 403 | `forbidden` | Usually a missing scope: the message names it, and `e.header("www-authenticate")` lists the scopes the route needs. A suspended key or account gets `suspended`. |
| 403 | `terms_acceptance_required` | The account has not accepted the current Terms of Service and Privacy Policy: someone signs in to the Dashboard and accepts them. Not retryable until then. |
| 402 | `insufficient_credit` | The account's credit is out, or does not cover the transcription: every transcription is billed at least the plan's minimum (`rates.minimumSeconds`). `details`: `balance`, `plan`, `topUpUrl`, and `required` when the cost was known up front. Add credit; `vs.billing().get()` shows the balance. |
| 409 | `payment_method_required` | Auto top-up and the portal need a payment first (`vs.billing().createCheckout(...)` opens one; a signed-in person's token, never an API key). |
| 402 | `quota_exceeded` | The plan's transcriptions-at-once limit is reached. `details`: `metric`, `limit`, `used`, `plan`, `topUpUrl`. |
| 429 | `rate_limited` | Retried automatically; if it still fails, wait `e.retryAfterSeconds()` seconds. |
| 503 | `unavailable` | The service is waking. Retried automatically after `Retry-After` on calls that are safe to repeat: GET, HEAD, DELETE, or any call with `RequestOptions.idempotencyKey(...)`. A create without a key is not retried: retry it yourself, with an idempotency key so it cannot run twice. A realtime socket refused this way throws `unavailable`; a bare 503 there is `capacity_exceeded`. |

```java
try {
    vs.search().query("country");
} catch (VocalStackException e) {
    if (e.code().equals("insufficient_credit") || e.code().equals("quota_exceeded")) {
        System.out.println("billing: " + e.getMessage() + " " + e.details());
    } else {
        System.out.println(e.status() + " " + e.code() + " " + e.getMessage());
    }
}
```

## More

- The other groups: `vs.transcriptions()` (also `list`, `listPage`, `get`,
  `update`, `archive`, `restore`, `purge`, `listShareLinks`, `createShareLink`,
  `listScripts`, `pause`, `resume`, `stop`, `summarize`, `summary`,
  `translation`, `audio`, `subscribe`, `history`, `corrections`,
  `applyCorrections`, `requestVoice`), `vs.uploads()` (`send`: a large file in
  parts), `vs.corrections()` (`revert`), `vs.shareLinks()`, `vs.speakers()`
  (with `invite`, `listInvites`, `renewInvite`, `cancelInvite`),
  `vs.speakerInvites()` (the invited person's link, no key), `vs.voices()`,
  `vs.broadcasts()`, `vs.me()`, `vs.languages()`, `vs.rtmp()`, `vs.events()`,
  `vs.support()` (`createTicket`, `listTickets`, `getTicket`, `replyTicket`,
  `closeTicket`), `vs.tags()`, `vs.notion()`, `vs.metadataFields()` (the
  workspace's metadata fields;
  `TranscriptionFilters.create().metadata("preacher", "John Smith")` filters by
  them), `vs.billing()`, `vs.connect()`, `vs.meta()`. Each method is its
  operation's name in the OpenAPI document (`transcriptions.create` is
  `POST /v1/transcriptions`).
- Request bodies are the generated records' builders; enumerations are open
  value records (`LatencyMode.of("fast")`); frames are the sealed
  `ServerFrame` interface, read with `instanceof`.
- `<base>/llms.txt` lists every operation in a form written for agents.
  `<base>/llms-full.txt` adds parameters, auth mode, plan and scopes.
- `<base>/docs` is the interactive reference. `<base>/v1/openapi.json` is the
  OpenAPI document; the SDK's models are generated from it.
