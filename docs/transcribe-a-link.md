<!-- Generated from https://api.vocalstack.com/docs/guides/transcribe-a-link.md; edits here are overwritten. -->

# Transcribe a link

> The server fetches a public URL, a YouTube video or a post on a video or audio site, then transcribes it like a file. Asynchronous, with a fetch phase first.

| Endpoint | What it does |
|---|---|
| `GET /v1/transcriptions/probe` | Probe a link |
| `POST /v1/transcriptions` | Create a transcription |
| `GET /v1/transcriptions/{id}/job` | Get a job |
| `GET /v1/transcriptions/{id}/transcript` | Get a transcript |

Give the API a link instead of a file and it fetches the media itself: a public `http(s)` address (an mp3, a video, a podcast episode), a YouTube video, or a public video or audio post on Twitch, Facebook, Instagram, Vimeo, Dailymotion, TikTok, X, SoundCloud, Kick, Mixcloud, Bandcamp, LinkedIn, TED, Internet Archive, Streamable, Odysee, Niconico, VK, BitChute, Wistia, Vidyard, Kaltura, JW Player, Pinterest, Bluesky, Google Drive, Spreaker, iHeartRadio, Audioboom, CNN, Bilibili, Douyin, Xiaoyuzhou (小宇宙), Ximalaya (喜马拉雅) or Loom (only its audio is downloaded when the site offers it alone). A file shared by link from Dropbox, OneDrive, Box, WeTransfer, pCloud, MEGA, iCloud, Google Photos or Frame.io, or a Zoom recording, works the same way when anyone with the link can open it. The rest is [Transcribe a file](transcribe-a-file.md): a job to wait on, then the transcript.

## 1. Check the link

`GET /v1/transcriptions/probe` says what a link is before anything is stored: `kind` is `file` (transcribe it here), `live` (a YouTube or Twitch live, an endless radio stream, an HLS playlist with no end) or `unknown`, and `ok` is `false` with a `problem` sentence when the link did not open as media (a web page, an error). For a link from a video or audio site, `siteName` names the site and `title`, `durationS` and `thumbnailUrl` describe it where the site gives them; a private post, or one that needs a sign-in, is `ok: false` with `reason` `forbidden`. The other reasons are `web_page`, `not_found`, `unreachable`, `not_media`, `copy_protected`, `too_long`, `empty`, `meeting` and `site_not_fetched` (the last two with `siteName`), and `unknown`; `viewerOnly` marks a link that likely works only for the person who opened it. A web page is not a recording (`ok: false`), but `media` lists the recordings and live streams found on it, each with its `kind`: create one transcription for each `file` entry. A link to a list on a site VocalStack reads (a podcast's episodes, a playlist) lists its recordings in `media` the same way, 10 at a time: probe again with `nextCursor` as `cursor` for the next ones. A live link never ends, so it is not a file: record it with a live transcription whose source is the link instead ([Go live](go-live.md)).

The probe is optional, and limited to 60 calls a minute. Links to private, loopback or cloud metadata addresses are refused.

## 2. Create the transcription

`POST /v1/transcriptions` with JSON `{ "url": "…" }` (and optional `name` and `settings`, as for a file) answers `201` at once; the server fetches the link afterwards. `vs.transcriptions.createFromUrl(url)` is the same call (`$vs->transcriptions->createFromUrl($url)` in PHP, `CreateFromUrlAsync` in C#, `CreateFromURL` in Go, `create_from_url` in Ruby). An `Idempotency-Key` makes a retried create return the first transcription instead of a second one. A start time in the link (YouTube `t=` or `start=`, Vimeo and media files `#t=`, Twitch `t=`, Dailymotion `start=`) is where the transcription starts, unless you send `startS` or `endS` yourself. A link the API will not fetch is refused with `details.link` saying why: `private` (a private address), `unresolved` (nothing answers at its host) or `invalid` (not readable as a link) with `400 invalid_options`, `off` with `403 forbidden` when links are switched off for the account.

## 3. Wait for the fetch and the transcription

A link job starts in `fetching`, then moves to `transcribing` and `done` (or `failed`, with `error`). While it fetches, `progress.phase` is `fetching` (bytes arriving: `progress.fetchedBytes` of `progress.fetchTotalBytes`, when the other end says) or `extracting` (the audio is being taken out of a video), and `progress.phasePct` is how far that phase is. A long video takes a while to fetch; poll `GET /v1/transcriptions/{id}/job` every few seconds (`vs.transcriptions.waitForJob` does) rather than in a tight loop.

## 4. Read the transcript

`GET /v1/transcriptions/{id}/transcript`, as for a file: `sentences`, `segments` with word timings, `speakers`, and `lang=` for a translation. The transcription keeps the link it came from (`job.source`).

## Complete code

Each program runs as it is once `VOCALSTACK_API_KEY` holds one of your API keys.

### `Link.java`

```java
import com.vocalstack.RequestOptions;
import com.vocalstack.Transcriptions.WaitOptions;
import com.vocalstack.VocalStack;
import com.vocalstack.model.CreateTranscription;
import com.vocalstack.model.JobProgress;
import com.vocalstack.model.JobState;
import com.vocalstack.model.LinkKind;
import com.vocalstack.model.LinkProbe;
import com.vocalstack.model.SentenceView;
import com.vocalstack.model.Transcription;
import com.vocalstack.model.TranscriptionJob;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

public class Link {
    public static void main(String[] args) {
        String url = args.length > 0 ? args[0] : "https://raw.githubusercontent.com/openai/whisper/main/tests/jfk.flac";
        try (VocalStack vs = VocalStack.builder().baseUrl("https://api.vocalstack.com").apiKey(System.getenv("VOCALSTACK_API_KEY")).build()) {
            LinkProbe probe = vs.transcriptions().probe(url);
            if (!probe.ok()) {
                throw new IllegalStateException("that link did not open: " + probe.problem());
            }
            if (LinkKind.LIVE.equals(probe.kind())) {
                throw new IllegalStateException("a live link: record it with a live transcription instead");
            }

            Transcription tx = vs.transcriptions().create(
                    CreateTranscription.builder().url(url).name("From a link").build(),
                    null,
                    RequestOptions.idempotencyKey(UUID.randomUUID().toString()));

            TranscriptionJob job = vs.transcriptions().waitForJob(tx.id(), WaitOptions.create()
                    .interval(Duration.ofSeconds(3))
                    .onProgress(j -> {
                        JobProgress p = j.progress();
                        if (JobState.FETCHING.equals(j.state())) {
                            System.out.println(Objects.toString(p.phase(), "fetching") + " " + Objects.requireNonNullElse(p.phasePct(), 0) + "%");
                        } else {
                            System.out.println(j.state() + " " + p.pct() + "%");
                        }
                    }));
            if (!JobState.DONE.equals(job.state())) {
                throw new IllegalStateException("transcription " + job.state() + ": " + Objects.toString(job.error(), ""));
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
