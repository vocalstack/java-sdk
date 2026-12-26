# Changelog

## 2.9.5

Models and descriptions follow contract 2.9.5: `CreateTranscription` takes an optional `page`, the web page a link was found on; the transcribe-a-file guide says when a summary is not made.

## 2.9.4

Docs follow contract 2.9.3: the quickstart and the transcribe-a-link guide are brought up to date (new job error codes for links, probe wording).

## 2.9.3

Models and descriptions follow contract 2.9.2: a blocked transcription says whether it is still under review or was removed (`state` on `Blocked`, `BlockedState`), and a refused link says why in the error's details (`link`: `off`, `private`, `unresolved` or `invalid`).

## 2.9.2

A subscription no longer loses the frames it holds while catching up a gap when the socket closes in that time: the catch-up finishes, the held frames are delivered after its snapshot, and the closed event comes last.

## 2.9.1

Models and descriptions follow contract 2.9.1: a Notion send can wait for a transcription that is still recording or being transcribed, and a Notion page can be found by its link.

## 2.9.0 — first release

The VocalStack Java SDK on Maven Central (`com.vocalstack:vocalstack`): one client grouped by resource, typed models from the API contract, and realtime WebSocket streaming.
