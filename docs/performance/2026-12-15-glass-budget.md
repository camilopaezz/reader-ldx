# Glass blur budget, 2026-12-15

The pass that brought every screen onto the blur budget (one source, one switch, `GlassInputScale`, gradient-only edge bands, solid glass while fading). Method: the Android glass UI system's PERFORMANCE.md → Measuring.

## 1. Budget audit

Code: one `hazeSource` (the `GlassScaffold` content slot, attached only while blur is on and the screen isn't covered, morphing or drawn solid) and one `hazeEffect` (`GlassSurface`), both in `ui/common/Glass.kt`. Every effect sets `GlassInputScale` and carries `GlassEffectKey`. No `HazeProgressive`, no effect on content or in lazy rows.

Glass effect test (`app/src/androidTest/.../GlassBudgetTest.kt`, debug build, API 35 emulator): passes. Effects and summed effect area per screen:

| Screen | Position | Effects | Area of window |
| --- | --- | --- | --- |
| Shelf | top, scrolled | 2 | 6.1 % |
| Settings | top, scrolled | 1 | 2.4 % |
| Dictionary | top (keyboard closed) | 1 | 5.8 % |
| Libraries | top | 2 | 5.7 % |
| Reader page | chrome hidden | 0 | 0 % |
| Reader chrome | shown | 3 | 22.2 % |
| Reader Aa sheet | open | 1 | 54.5 % |

With Glass blur switched off, Settings and the reader chrome draw no effect. No effect spans the window's width. The reader's fourth effect (the "Back to page N" chip after a jump, override 15) and the sheets are the recorded large or extra effects.

Before this pass the same screens also blurred both full-width edge bands (two more effects each, the largest on screen), sampled at full resolution, and kept the book's source alive under the dictionary screen.

## 2. Main-thread work

`framestats` `IntendedVsync` → `SyncQueued` median during the Settings scroll fell from 33.7 ms (A) to 16.6 ms (B), 15.0 ms blur off (C). The reader chrome no longer reads its fade in composition (the scrims fade in the draw layer), so a chrome toggle stops recomposing the reader controls per frame.

## 3. Render cost (relative)

- Emulator: AVD `Lean_Android_API_35_Glass` (API 35, 720 × 1600), cold-booted with `-no-snapshot-load -gpu swiftshader`, renderer SwiftShader; shared host, nothing else running on the emulator during captures, mirror stopped.
- Builds (`preview`: R8, debug-signed, profileable, `cmd package compile -m speed -f` after each install):
  - **A**: `main` at 11995e7 (before).
  - **B**: this branch (after).
  - **C**: B with Settings → Appearance → Glass blur off.
- Capture: `tools/perf/glass_frames.py`. Settings screen, from the top, one 650 ms `input swipe` up per capture, one excluded warm-up per fresh process, order A B C C B A, 3 captures per block (6 per build). Values are medians of the per-capture numbers; spread is the min–max of a build's captures. Render proxy = median `IssueDrawCommandsStart` → `FrameCompleted`.

| Build | Render proxy, median (spread) | p95 frame | UI + scheduling, median | Frames per gesture | Missed / rendered | Slow issue draw |
| --- | --- | --- | --- | --- | --- | --- |
| A before | 47.7 ms (44.7–53.8) | 163 ms | 33.7 ms | 22.5 | 122 / 136 | 118 |
| B after | 32.9 ms (28.8–39.7) | 114 ms | 16.6 ms | 38 | 140 / 226 | 138 |
| C after, blur off | 31.2 ms (29.5–35.4) | 101 ms | 15.0 ms | 38 | 139 / 228 | 137 |

Reading: B's render median lies well below A's spread, so the pass is no regression; it cuts the render proxy by about a third and draws about 70 % more frames in the same gesture. B and C overlap within their spreads, so with the budget applied the remaining glass cost (one header capsule) can't be told apart from no blur on this setup. Absolute numbers are SwiftShader's (almost every frame misses its deadline in every build) and say nothing about a phone; only the comparison counts. Not yet repeated on a physical device.
