# Android release scorecard (working draft)

Research snapshot: 2026-12-16. This is a comparison rubric and current evidence
record, not a release approval. Recheck upstream product docs and model/API
availability before every public release.

## Scope and sources

- [OpenAI: Meet Skydive](https://openai.com/index/meet-skydive/) and [Skydive Help Center](https://help.openai.com/en/articles/20001745-using-skydive-on-your-mac)
- [FreeFall upstream README](https://github.com/walidboulanouar/freefall/blob/main/README.md), [contribution rules](https://github.com/walidboulanouar/freefall/blob/main/CONTRIBUTING.md), and [v1 protocol](https://github.com/walidboulanouar/freefall/blob/main/protocol/freefall-protocol.v1.json)
- This Android branch's source, tests, build workflow, and physical-device results (the last two are not yet passing/recorded).

OpenAI currently describes Skydive as a macOS desktop experience with live
screen/video and audio input, text/voice switching, annotations, interruption,
and real-time safety checks. FreeFall's upstream desktop app supports continuous
screen capture, voice/text, multiple provider families, dry-run/background/
drive/guide modes, and a shared safety gate. This Android folder is currently a
separate direct-provider prototype; it is not yet a FreeFall protocol client.

## Feature comparison

| Area | Skydive (official docs) | FreeFall upstream | Android branch, current evidence |
|---|---|---|---|
| Target device | macOS desktop; Windows is described as future | macOS; Windows/Linux are previews | Android 11+ source target; no APK/device pass |
| Input | Voice and text; can switch while working | Voice and text; multiple STT paths | Continuous Android speech-recognition results only; no text task field |
| Screen feed | Continuous live video | Continuous changed-frame feed | One downscaled JPEG per model turn |
| Action loop | Real-time model/actions | Streamed commands through client and brain | One parsed action, wait, screenshot, repeat |
| Provider choice | OpenAI model family | OpenAI, Anthropic, Gemini, OpenRouter, local and compatible options | OpenAI, Anthropic, Gemini, OpenRouter, compatible HTTPS endpoint |
| App interaction | Desktop UI automation and cursor | Platform clients through shared protocol and safety gate | Android Accessibility tree, gestures, text entry, Back/Home/app launch |
| User interruption | Stop button, Esc twice, manual input takes priority | Stop/kill switch; client-specific takeover | App/notification stop and voice stop; an already-dispatched action may finish; touch takeover is not implemented |
| Safety | Real-time safety checks; pauses before some sensitive actions | Default dry-run plus mode gate, deny rules, kill switch; confirmations can be disabled by authorized owner | No per-action prompts by design; local direct loop does not yet implement FreeFall's safety gate |
| Privacy | OpenAI says screen images/video/audio are not retained; text/actions may be retained for safety flags | User-selected providers; local models and privacy controls exist | No local frame history; transcript, screenshot, accessibility text and key are sent to selected endpoint; detected password bounds are masked, other screen content is not |
| Cost control | Shared usage allowance with notices/pauses/credits | User's selected provider/model billing | Direct API charges; no in-app spend cap; each continued planning turn may incur cost |
| Resource/latency controls | Fastest/Default model speed and adjustable cursor speed | Benchmarks and provider/decider options | 960 px image cap, 0.9 s action delay, low-memory/thermal checks; no measured latency or GPU monitoring |
| Upstream interoperability | Not applicable | `/v1/session` protocol and client test suite | Not implemented; no Android protocol/platform support upstream |
| Build/test evidence | OpenAI-managed product | Upstream CI and platform evidence | Wrapper version check only; Android compile, lint, unit test, install and device tests not yet recorded |

## Release gate and scoring

Each line must have a reproducible artifact or test result attached before
release. “Unknown” is a failure for release gating, not an assumed pass.

1. Clean-checkout Android build, lint, and unit tests pass in hosted CI.
2. Provider mocks verify each API shape, timeout, oversized/malformed response,
   and secret-safe error handling without network access.
3. Fake-screen/action tests cover coordinate scaling, password masking, action
   parsing, new-request replacement, voice stop, notification stop, and task
   cancellation.
4. Android 11 physical-device testing verifies service binding, screenshot
   capability, permissions, foreground notification, screen capture, gestures,
   text entry, repeated requests, and stop behavior.
5. Sustained-use testing records memory, thermal state, battery impact, response
   latency, crash rate, and SD/internal storage changes on supported devices.
6. Upstream contribution work adds Android to the protocol first, updates the
   brain/client behavior and tests, runs `make test-protocol` and the prescribed
   CI gate, and receives maintainer review before being described as upstream.
7. Security/privacy review has no unresolved critical/high findings; API-key
   handling, unredacted non-password screen contents, and direct-action safety
   are explicitly reviewed.
8. Public source build is signed/checksummed reproducibly; the APK is hosted on
   the user's GitHub Releases only. No Google Play publication is in scope.
9. Category-by-category comparison is rechecked against current official
   Skydive/FreeFall docs. Publish scores with evidence and unresolved failures.

Current status: **not release-ready**. Independent source-only reviews have
scored the earlier/current prototype snapshots between 2/10 and 5/10. These
scores do not constitute a passing release rating: CI and phone evidence are
still absent, and the shared FreeFall protocol contribution is outstanding.
