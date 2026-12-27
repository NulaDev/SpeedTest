# Speed Test (personal app)
Android speed test on M-Lab's free servers. Kotlin + Compose, package `com.nuladev.speedtest`, English + Serbian ("vi").
Personal use, not for the Play Store. The repository is public: no private data, keys or personal names in it.

- `Engine.kt`: the test itself (locate server, ping, ndt7 download/upload). No Android classes, so it can be tested on a PC.
- `App.kt`: state, saved results (`files/results.json`), settings, texts (`tr(en, sr)`) and numbers.
- `Radio.kt`: what the phone is connected to (Wi-Fi band/signal/scan, LTE/5G).
- `NetTools.kt`: the Wi-Fi analysis' logic (channels, advice, routers). No Android classes, so it can be tested on a PC.
- `WifiAnalysis.kt`: the Wi-Fi tab. `WifiScreens.kt`: its radar and channel chart, connection facts and the time-of-day card.
- `Faces.kt`: the seven test displays (liquid, equalizer, space, bubbles, flower, dots, waves), chosen in Settings. No Android classes. They show speed, see the rule at the end.
- `Extras.kt`: provider name (RIPE), before/after. No Android classes.
- `MoreScreens.kt`: Insights in History. `AutoTest.kt`: automatic tests (JobScheduler).
- `Ui.kt`: colors, font, press effect, text tabs, rows. `Screens.kt`: all screens. `Share.kt`: the shared picture.
- Build tools: same set as Niš linije and Smene (AGP 9.5.3, Gradle 9.9.4, Kotlin 2.4.21, compileSdk 37.1). Change them together.
- M-Lab allows 40 tests a day and requires consent before the first test (the welcome screen).
- Every change bumps `versionCode` + `versionName`; ship as `SpeedTest-<version>.zip`. Show a mockup before UI changes.

- Location permission is only for the list of networks and the mobile band; asked in Wi-Fi analysis, never in the background.
- Leaving the Wi-Fi tab or the app stops its scanning.
- Automatic tests: off by default, at random times (M-Lab asks for this), at most 2 a day, download only.

## Look
- Font Sora.
- No small arrows, no icons in squares, no lines between icons: he disliked those in 0.4.0.
- Radar for networks, a 24-hour clock for the day.
- Floating menu with names under all icons. Every screen ends with `MenuSpace()`.
- Icons come from Tabler SVGs. Leave out their first path (`M0 0h24v24H0z`, stroke none): drawn, it puts a square around every icon (fixed in 0.5.1).
- Room check was removed in 0.5.2: the owner saw no point in it. Don't bring it back.
- Only Material 3 Expressive since 0.7.0: the owner had the Warm style and the Style switch removed, don't bring them back. Colors come from the wallpaper (`Colors` in `Ui.kt`), rows have backgrounds (`Group`, `cell()`), choices are a pill in a round track (`Tabs`), numbers are bold (`Num`). The default test look is the ring.
- The start screen must show the chosen test look too (0.5.2), or it feels like the choice was lost.
- Theme changes go through `App.changeLook`: a picture of the old screen fades away over the new one (`Dissolve`, 0.7.1). A fade through one color looked like a flash. In the Looks list only the chosen preview moves.
- The test to your own PC was removed in 0.7.1: the owner did not know how to use it. Don't bring it back.
- The upload ends at exactly 10 s; writing and the goodbye to the server run on their own threads, so the screen never waits for them.
- A seen result goes away with Back, a tap on Test, or 2 minutes outside the app; then Start shows again. It stays in History.
- The screen stays on through one effect in `AppScreen` (running test), never per screen.
- Since 0.8.1 download is always `colors.accent` and upload `colors.up`, in every look, History and the shared picture. A result never shows one speed alone in big: both have the same size and a name above (`BothSpeeds`, `SpeedLine`, `upDone` in `Faces.kt`). the owner could not tell them apart before.
- All looks since 0.8.3 (the owner): left side = download speed, right side = upload speed, one indicator only. They show speed, not progress; the time left is text. This replaces the old rule "full = test finished".
- The dial moves through `Live` in `Screens.kt`: one step per screen frame toward the measured values, words fade out before they change. Never feed measured values straight into a look, that stuttered.
- Start / Stop / Test again is one wide button above the menu on the Test tab since 0.9.0 (the owner's pick, "B"; `StartButton`, `App.go()`). The look in the middle only shows numbers and can't be tapped.
- Every choice and the bottom menu since 0.9.1: a big round track with one accent pill that slides to the pick (`Tabs`, `slide()`, `pill()`), like `PillToggle` / `PillBar` in the owner's bus app. The slide must be visible, so a theme change waits for it.
- Drawing the looks runs on every frame: plain `FloatArray` points, one kept `ComposePen` and path, kept number formats. Don't build lists or formats per frame. Loops on screen must wait for a frame, so they stop in the background. `save()` writes on its own thread.
- After moving things in `TestScreen`, check that Ping is still shown (it was lost by accident in 0.8.3, back in 0.9.2).
- `Way.kt` since 0.10.0 (the owner's pick, "C"): phone, router (Wi-Fi) or operator (mobile data), provider and test server as icons under the title. During a test a light runs along and each icon lights up as it passes. It replaced the text line and the path sentence. Provider names only, no logos.
- Test screen since 0.11.0 (the owner chose it from a now/new drawing): no title and no lines under the look before a test. After a test `Answers` comes right under it: faster/slower than usual (from 10%), then 4K video, calls, games, big files with a check or cross. The old "What it's good for" list is gone; don't repeat things there. Keep this screen calm.
- The Test screen only tests (0.12.0, the owner's pick): path, Full / Quick, look, last test as one line, start button.
- Test servers since 0.13.0: M-Lab (automatic, 40 tests a day, never work around that limit) or a LibreSpeed server from their official list (`Libre.kt`, Belgrade SOX is the closest; Novi Sad E-CAPS was removed in 0.13.2, it did not answer). Chosen by tapping the server icon in `Way`, or after a failed test. A result keeps "City (Owner)" for LibreSpeed and only the city for M-Lab; "usual" compares only the same server. Cloudflare was checked and left out: its official addresses need a private beta token.
- LibreSpeed sends no results anywhere (we never call its telemetry). Several connections, first 1.5-2 s don't count, so it usually shows a bit more than M-Lab's single connection.
- During a test only Ping stands under the look; the owner doesn't want the download number there twice.
- The phone in `Way` has its real name (`Radio.phoneName`, from the phone's settings). Mobile signal is judged by Android's bars, not dBm: 5G was called weak with full bars.
- The mobile data question has "Don't show this again": it turns off `App.warn`, the same switch as "Ask on mobile data" in Settings, only when the test is started.
- Since 0.13.3 each part of a test ends once its speed has settled (`Settled.kt`): at least 4 s down / 4.5 s up and 30 MB, else the full 10 s. The result is what the full part would have shown. Reason: one test on 700 Mbps 5G used about 1 GB. Tried in a simulation with steady, jumpy and rising speeds before choosing the limits.
- Screens read the connection with `Radio.look()` (off the main thread); `Radio.poll()` is only for code that needs the answer on its next line. History is read off the main thread at start; `save()` does nothing until it is read, so old results can't be lost.
- Color themes since 0.14.0 (`Palettes.kt`): wallpaper (default), Ocean, Forest, Sunset, Lavender, Berry, Mono, Catppuccin, Nord, and "Black background" for the dark theme. This is about colors only; the old Warm style stays out. A new one needs dark and light colors with a text contrast of 4.5 or more.
- Settings since 0.15.0: thick step sliders (`Steps` in Ui.kt) with a name under every step, a wobbling preview, three round switches. `App.motion` (0-3) sets the bounce of the whole app; `App.anim` = motion > 0. `App.limit` / `LIMITS`: most MB per test, only on mobile data (3/4 download, 1/4 upload; `Settled.most`). Colors change at once while sliding, light/dark waits for the slide and dissolves.
- Looks since 0.16.0: the owner kept Liquid and replaced ring, gauge, graph, ticks and bar with six new ones; don't bring the old ones back. All but Liquid go through `side()` in `Faces.kt` (240 x 252 units, words under the picture). `phase` restarts at 6 pi, so movements use only whole turns of it (`swing`, `flow`). The choice is saved by name under "look". The measured samples, only for the old graph, are gone.
- Wi-Fi analysis since 0.17.0 (`WifiAnalysis.kt`, chosen from a drawing): Overview (live signal of the last minute + what to improve), Channels (chart + free / medium / crowded), Networks (radar + one row per router). The advice is plain logic in `NetTools.kt` (`hints`, `spots`, `routers`), tested on a PC. "Home" and "Home_5G" count as one router (`baseName`). Own signal is live, other networks every 31 s (Android limit). No test by rooms: the owner does not want it.
- Since 0.18.0 the Tools tab is gone and the Wi-Fi analysis is the tab "Wi-Fi" itself. the owner had Find the problem, Devices and Connection watch removed, with their code, to keep the app clean. Don't bring them back. Tabs: Test, Wi-Fi, History, Settings; there are no screens behind a back arrow any more.
- App icon since 0.18.1 (the owner's pick): Material 3 Expressive, a nine-bump "cookie" in blue on light blue with a thick white gauge and a coral needle (`ic_fg.xml`, `ic_mono.xml` for themed icons, `@color/icon`). He turned down icons made from the test looks.
- Since 0.19.0 GitHub builds the app (`.github/workflows/build.yml`): a push to `main` with a new version makes a release, and the app offers it (`Updater.kt`: on opening at most once a day, and in Settings > About). Every version needs an entry in `CHANGELOG.md` with `### English` and `### Srpski`; the update window shows it.
- Signing key: one line, the secret `SIGNING` on GitHub or `app/signing.txt` on the PC (git-ignored). Never commit it and never change it: a new key means uninstalling the app and losing History.
- Data counter since 0.20.0 (`Usage.kt`): every test, also stopped and failed ones, counted with Android's own numbers for this app (`TrafficStats`, up to a second old, so read 1.3 s later). Each test has a number (`begin`), so a late end never closes the next test's count.
