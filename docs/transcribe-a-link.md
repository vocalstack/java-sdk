<!-- The Java edition of https://api.vocalstack.com/docs/guides/transcribe-a-link.md -->

# Transcribe a link

> The server fetches a public URL, a YouTube video or a post on a video or audio site, then transcribes it like a file. Asynchronous, with a fetch phase first.

| Endpoint | What it does |
|---|---|
| `GET /v1/transcriptions/probe` | Probe a link |
| `POST /v1/transcriptions` | Create a transcription |
| `GET /v1/transcriptions/{id}/job` | Get a job |
| `GET /v1/transcriptions/{id}/transcript` | Get a transcript |

Give the API a link instead of a file and it fetches the media itself: a public `http(s)` address (an mp3, a video, a podcast episode), a YouTube video, or a public video or audio post on Twitch, Facebook, Instagram, Vimeo, Dailymotion, TikTok, X, SoundCloud, Kick, Mixcloud, Bandcamp, LinkedIn, TED, Internet Archive, Streamable, Odysee, Niconico, VK, BitChute, Wistia, Vidyard, Kaltura, JW Player, Pinterest, Bluesky, Google Drive, Spreaker, iHeartRadio, Audioboom, CNN or Loom (only its audio is downloaded when the site offers it alone). The rest is [Transcribe a file](transcribe-a-file.md): a job to wait on, then the transcript.

## 1. Check the link

`GET /v1/transcriptions/probe` says what a link is before anything is stored: `kind` is `file` (transcribe it here), `live` (a YouTube or Twitch live, an endless radio stream, an HLS playlist with no end) or `unknown`, and `ok` is `false` with a `problem` sentence when the link did not open as media (a web page, an error). For a link from a video or audio site, `siteName` names the site and `title`, `durationS` and `thumbnailUrl` describe it where the site gives them; a private post, or one that needs a sign-in, is `ok: false` with `reason` `forbidden`. A live link never ends, so it is not a file: record it with a live transcription whose source is the link instead ([Go live](go-live.md)).

The probe is optional, and limited to 60 calls a minute. Links to private, loopback or cloud metadata addresses are refused.

## 2. Create the transcription

`POST /v1/transcriptions` with JSON `{ "url": "…" }` (and optional `name` and `settings`, as for a file) answers `201` at once; the server fetches the link afterwards. `vs.transcriptions.createFromUrl(url)` is the same call (`$vs->transcriptions->createFromUrl($url)` in PHP). An `Idempotency-Key` makes a retried create return the first transcription instead of a second one.

## 3. Wait for the fetch and the transcription

A link job starts in `fetching`, then moves to `transcribing` and `done` (or `failed`, with `error`). While it fetches, `progress.phase` is `fetching` (bytes arriving: `progress.fetchedBytes` of `progress.fetchTotalBytes`, when the other end says) or `extracting` (the audio is being taken out of a video), and `progress.phasePct` is how far that phase is. A long video takes a while to fetch; poll `GET /v1/transcriptions/{id}/job` every few seconds (`vs.transcriptions.waitForJob` does) rather than in a tight loop.

## 4. Read the transcript

`GET /v1/transcriptions/{id}/transcript`, as for a file: `sentences`, `segments` with word timings, `speakers`, and `lang=` for a translation. The transcription keeps the link it came from (`job.source`).

## Complete code

Each program runs as it is once `VOCALSTACK_API_KEY` holds one of your API keys, on Java 17 or newer with `com.vocalstack:vocalstack` on the classpath (see the README for Maven and Gradle).

### `Link.java`

```java
import com.vocalstack.RequestOptions;
import com.vocalstack.Transcriptions;
import com.vocalstack.VocalStack;
import com.vocalstack.model.CreateTranscription;
import com.vocalstack.model.JobProgress;
import com.vocalstack.model.LinkProbe;
import com.vocalstack.model.SentenceView;
import com.vocalstack.model.Transcription;
import com.vocalstack.model.TranscriptionJob;
import java.time.Duration;
import java.util.UUID;
import java.util.stream.Collectors;

public class Link {
    static void show(TranscriptionJob job) {
        JobProgress p = job.progress();
        if ("fetching".equals(job.state().value())) {
            System.out.println((p.phase() == null ? "fetching" : p.phase()) + " " + (p.phasePct() == null ? 0 : p.phasePct()) + "%");
        } else {
            System.out.println(job.state() + " " + p.pct() + "%");
        }
    }

    public static void main(String[] args) {
        String url = args.length > 0 ? args[0] : "https://raw.githubusercontent.com/openai/whisper/main/tests/jfk.flac";
        try (VocalStack vs = VocalStack.builder()
                .baseUrl("https://api.vocalstack.com")
                .apiKey(System.getenv("VOCALSTACK_API_KEY"))
                .build()) {
            LinkProbe probe = vs.transcriptions().probe(url);
            if (!Boolean.TRUE.equals(probe.ok())) {
                throw new IllegalStateException("that link did not open: " + probe.problem());
            }
            if ("live".equals(probe.kind().value())) {
                throw new IllegalStateException("a live link: record it with a live transcription instead");
            }

            Transcription tx = vs.transcriptions().create(
                    CreateTranscription.builder().url(url).name("From a link").build(),
                    null,
                    RequestOptions.idempotencyKey(UUID.randomUUID().toString()));

            TranscriptionJob job = vs.transcriptions().waitForJob(tx.id(), Transcriptions.WaitOptions.create()
                    .interval(Duration.ofSeconds(3))
                    .onProgress(Link::show));
            if (!"done".equals(job.state().value())) {
                throw new IllegalStateException("transcription " + job.state() + ": " + job.error());
            }

            System.out.println(vs.transcriptions().transcript(tx.id()).sentences().stream()
                    .map(SentenceView::text)
                    .collect(Collectors.joining(" ")));
        }
    }
}
```

---

The same guide for every SDK and for plain HTTP + WebSocket: https://api.vocalstack.com/docs/guides/transcribe-a-link.md. Every guide: [docs/](./).
