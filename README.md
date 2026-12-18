# VocalStack Java SDK

The VocalStack speech API for Java 17 or newer: one client, `VocalStack`, with
one group per resource. Requests go through the JDK's `java.net.http`
(HTTP and WebSocket); answers are records generated from the API's one
OpenAPI document (`/v1/openapi.json`), read and written with Jackson. Every
call is blocking and has an `Async` twin that returns a `CompletableFuture`.
JSpecify annotations mark what may be null, so Kotlin sees the same types.

Read more about the [VocalStack SDKs](https://vocalstack.com/#developers) on the [VocalStack website](https://vocalstack.com/).

```java
try (VocalStack vs = VocalStack.builder().apiKey(System.getenv("VOCALSTACK_API_KEY")).build()) {  // https://api.vocalstack.com by default
    Transcription tx = vs.transcriptions().create(CreateTranscription.builder().url("https://example.com/talk.mp3").build());  // or create(Upload.of(Path.of("talk.mp3")))
    TranscriptionJob job = vs.transcriptions().waitForJob(tx.id());   // done | failed | cropping
    TranscriptSnapshot snap = vs.transcriptions().transcript(tx.id());
    snap.sentences().forEach(s -> System.out.println(s.text()));
    Files.write(Path.of("talk.srt"), vs.transcriptions().export(tx.id(), "srt"));
}
```

## Install

Maven:

```xml
<dependency>
    <groupId>com.vocalstack</groupId>
    <artifactId>vocalstack</artifactId>
    <version>2.9.1</version>
</dependency>
```

Gradle:

```kotlin
implementation("com.vocalstack:vocalstack:2.9.1")
```

It needs Java 17 or newer and brings two libraries: `jackson-databind` and
`jspecify` (annotations only).

<!-- sdk-docs: generated from the VocalStack API guides; edits here are overwritten -->

## Guides

- [Quickstart](https://github.com/vocalstack/java-sdk/blob/main/docs/quickstart.md): An API key, the SDK, and your first transcript in a dozen lines.
- [Transcribe a file](https://github.com/vocalstack/java-sdk/blob/main/docs/transcribe-a-file.md): Upload a file, wait for its job, read the transcript and export it. Asynchronous; nothing to keep open.
- [Transcribe a link](https://github.com/vocalstack/java-sdk/blob/main/docs/transcribe-a-link.md): The server fetches a public URL, a YouTube video or a post on a video or audio site, then transcribes it like a file. Asynchronous, with a fetch phase first.
- [Search your transcriptions](https://github.com/vocalstack/java-sdk/blob/main/docs/search-transcriptions.md): Find transcriptions by words in their name or link, site, language, kind, tag and date, keep the shared ones, and play each with its share code.
- [Stream a microphone](https://github.com/vocalstack/java-sdk/blob/main/docs/stream-a-microphone.md): Live audio in, transcript events out, over one WebSocket. Drafts replace the live tail; commits append.
- [Stream a file at full speed](https://github.com/vocalstack/java-sdk/blob/main/docs/stream-a-file.md): Send a file's bytes through a realtime session and read the transcript as fast as the server makes it. Nothing is stored.
- [Go live](https://github.com/vocalstack/java-sdk/blob/main/docs/go-live.md): Publish live audio to a stored transcription, and put it on a broadcast link listeners open. Control is HTTP; audio is one WebSocket.
- [Listen](https://github.com/vocalstack/java-sdk/blob/main/docs/listen.md): Follow a transcription as it happens, in any language: subscribe, catch up from a snapshot, then apply live frames in order.
- [Live translation and spoken translations](https://github.com/vocalstack/java-sdk/blob/main/docs/translation-and-voices.md): Translate a stream as it is spoken, and have each translated sentence spoken back in a voice. Text frames and audio clips, over the same socket.
- [Connect an app with one click](https://github.com/vocalstack/java-sdk/blob/main/docs/connect-an-app.md): Let the people who use your app connect their VocalStack account with one Authenticate click — OAuth 2.0 authorization code with PKCE, where the access token is an API key — instead of pasting a key.
- [Errors, retries and limits](https://github.com/vocalstack/java-sdk/blob/main/docs/errors-and-limits.md): One error envelope everywhere; what to retry (429, 503 unavailable) and how to make a retry safe (Idempotency-Key); credit, plan limits and the 402s.

<!-- /sdk-docs -->

## What is what

| Name | What it is | Group |
|---|---|---|
| realtime session | a signed token plus one socket; nothing stored | `vs.realtime()` |
| broadcast | the link listeners open | `vs.broadcasts()` |
| transcription | a file, link, microphone or stream, transcribed and stored | `vs.transcriptions()` |
| job | a file or link transcription's work | `vs.transcriptions().job(id)`, `waitForJob(id)` |

The other groups: `vs.uploads()`, `vs.corrections()`, `vs.shareLinks()`,
`vs.tags()`, `vs.notion()`, `vs.metadataFields()`, `vs.speakers()`,
`vs.speakerInvites()`, `vs.voices()`, `vs.search()`, `vs.support()`,
`vs.me()`, `vs.connect()`, `vs.billing()`, `vs.languages()`, `vs.rtmp()`,
`vs.events()`, `vs.meta()`. Method names are the document's `operationId`s
(`transcriptions.createLive` is `POST /v1/transcriptions/live`).

- Request bodies are the generated records, built with their builders:
  `CreateBroadcast.builder().name("Town hall").build()`. Fields left out are
  not sent.
- Enumerations are open: `LatencyMode.FAST` and `LatencyMode.of("fast")` are
  equal, and a value added to the API later reads as `LatencyMode.of(...)`
  instead of failing. Unions of objects (`ServerFrame`, `CaptureSource`...) are
  sealed interfaces; a kind this version does not know reads as their `Other`.
- Lists return `List`s and read every page (`transcriptions().listPage(...)`
  reads one); binary answers (`export`, `audioClip`, `voiceClip`,
  `speakers().sample`...) return `byte[]`.
- Creates that may be repeated safely take `RequestOptions.idempotencyKey(key)`
  as their last argument.
- Reads that a listener may make take a `ListenerAccess`
  (`ListenerAccess.shareCode("CODE")` or `ListenerAccess.listenerToken("...")`).

```java
VocalStack vs = VocalStack.builder()
        .baseUrl("https://api.vocalstack.com")     // the default
        .apiKey(System.getenv("VOCALSTACK_API_KEY")) // an API key (vs_key_...), for a server
        .token(() -> session.accessToken())       // or: a signed-in person's token, read per request (not with apiKey)
        .actingPrincipal(null)                    // act for another workspace (X-Acting-Principal)
        .deviceId(null)
        .maxRetries(2)                            // 429s, and 503 unavailable on safe calls, retried after Retry-After
        .timeout(Duration.ofSeconds(300))
        .readyDeadline(Duration.ofSeconds(30))    // how long a socket may take to report ready
        .httpClient(null)                         // your own java.net.http.HttpClient, if you want one
        .build();
```

## Async and cancelling

Every method has an `Async` twin: `vs.transcriptions().getAsync(id)` returns a
`CompletableFuture<Transcription>`. Cancelling the future cancels the request
(and stops its retries); a failed future completes with a
`VocalStackException`, wrapped in a `CompletionException` by `join()`. A
blocking call interrupted while it waits cancels its request and throws
`CancellationException` with the thread's interrupt flag set.

## Realtime sessions and live transcriptions

```java
try (VocalStack vs = VocalStack.builder().apiKey(key).build()) {
    // Nothing stored: a file through one socket.
    RealtimeTranscript result = vs.realtime().transcribeFile(Path.of("meeting.mp3"), SessionOptions.builder().spokenLanguage("en").build());
    System.out.println(result.text());

    // A stored live transcription: start it, stream raw PCM (f32le, 16 kHz, mono) into the publisher socket.
    Transcription tx = vs.transcriptions().createLive(CreateLiveTranscription.builder().name("Standup").build());
    PublishGrant grant = vs.transcriptions().start(tx.id());
    try (RealtimeSession stream = vs.transcriptions().publish(grant)) {
        new Thread(() -> stream.sendStream(microphone)).start();   // an InputStream of PCM; eof() at its end
        for (ServerFrame event : stream) {
            if (event instanceof ServerFrame.TranscriptCommitted c) {
                System.out.println(c.segment().speaker() + " " + c.segment().text());
            }
        }
    }
}
```

`RealtimeSession` is `AutoCloseable` and `Iterable<ServerFrame>`: iterating
yields the `transcript.*` frames, ends at `session.done` (`doneReason()`,
`stats()`), and throws the session's `VocalStackException` when it ends with
an error. `next(Duration)` reads one frame with a timeout. Audio goes in with
`sendAudio(byte[])`, `sendAudio(ByteBuffer)`, `sendStream(InputStream)`,
`sendFile(Path | byte[] | InputStream)`, or `audioSink()`, a
`Flow.Subscriber<ByteBuffer>` for a reactive source (its completion sends
`eof`). `RealtimeOptions` holds `onFrame` (every frame, lifecycle included),
`onAudioLost`, the resend buffer, `heartbeat` and `opus`.

The session behaves as the other VocalStack SDKs' sessions do:

- `transcript.draft` frames **fully replace** the live tail; never append them.
  `transcript.committed` segments are final, gapless by `segment.seq`, and carry
  word timings.
- After a restart close (1012) the session reconnects to the same `streamUrl`
  by itself (about 1, 2 and 4 s apart, three tries, counted again after 30 s
  of steady connection). When the close says `taken=<bytes>` it sends the audio
  after that byte again (`resume_from`), from a buffer of the last 30 s of
  audio (about 1.9 MB; `RealtimeOptions.resendBufferS` or `resendBufferBytes`,
  `0` keeps none, `resend=<ms>` tells the server). `onAudioLost(bytes)` is
  called for audio that could no longer be sent again.
- A socket lost with no close frame (a server that died, a frozen network
  path) is reconnected too: the next connect offers the audio still kept
  (`kept_from`) and the last committed `seq` (`last_seq`), and sends again from
  the byte `session.ready` names (`resumeFrom`). Every connect asks for
  heartbeats (`heartbeat=1`); when `session.ready` promises them
  (`heartbeatS`), three of them missed in a row drop the socket and the session
  goes on the same way. A reconnect answered 503 "try again" is tried for up to
  90 s (exactly after `Retry-After` when it says one).
- A file session (`input.kind` `file`) whose server starts over gets its file
  again from the first byte (`refile=1`; `sendFile` reads a path or bytes
  again, and a file that changed meanwhile ends the session with
  `engine_lost`). `transcribeFile` and `transcribeUrl` keep the last run alone.
- Reconnects and reading run on a thread of the session's own, so a caller that
  only sends is carried on as well; `close()` stops it at once.
- A connect that is refused carries the error envelope (`invalid_token`,
  `session_expired`, `unavailable`); a bare 503 or a 502/504 from the proxy, or
  no answer within the ready deadline, is `capacity_exceeded`.

## Listening

`vs.transcriptions().subscribe(id, Subscription.Options.create().lang("es"))`
opens a transcription's live fan-out socket, reads the snapshot, and then hands
on live frames in order: `Subscription.Snapshot`, `Subscription.Frame` (with
`serverFrame()` / `subscriberFrame()` to read it typed), `Subscription.Audio`
and `Subscription.Closed`. A frame that skips ahead of the cursor makes it read
the missing part again (a gap snapshot) before going on. A listener without a
key passes `.access(ListenerAccess.shareCode("CODE")).asOwner(false)`.
`vs.broadcasts().events(id)`, `vs.transcriptions().events(id)` and
`vs.events().account()` are plain sockets (`LiveSocket`: `receive()`, an
`Iterable<String>` of JSON frames).

## Errors

`VocalStackException` (unchecked) carries `code()` (the contract's error code),
`getMessage()`, `status()`, `retryable()`, `details()` (quota numbers, code
suggestions), `headers()`, `body()` (the response as it came) and
`retryAfter()` / `retryAfterSeconds()`.

Verified against the language-agnostic conformance suite shared by every
VocalStack SDK. For agents: `SKILL.md`.
