# cinema-app — agent guide

This is the **Android client (Java)** for the CMPE436 (Concurrent & Distributed Programming, Boğaziçi, Fall 2026) term project **"Concurrent Cinema Seat Booking"**.

- **What the app does:** users pick a movie and showtime, see a **live seat map** shared by every connected user, hold seats with a countdown, then confirm, release or cancel.
- **Server:** all booking logic lives in the sibling repo `cinema-server` (github.com/mustafaozturkmen/cinema-server). **The server is the only source of truth.**
- **Deadline:** presentations start **Thu 3 Dec 2026**, and a student who isn't ready fails the course.
- **Who tests it:** the instructor installs the APK on his (newer Android) phone. The student has **one** Android phone, so the second live client is the **emulator on the laptop**.
- **Where the server runs:** on the student's laptop. Phones join the student's hotspot, and the user types the laptop's IP into the app's Settings.

## Design documents

The full design lives **outside this repo**, at `../docs/` (local only, not on GitHub). `05-design.md` §5 covers the app, and `design-diagram.html` has the diagrams. `03-behaviors-and-test-checklist.md` lists the behaviors and tests. **05 wins wherever it disagrees with 03**: updates are pushed over the socket, not polled.

The wire protocol is `../cinema-server/PROTOCOL.md`. If it's missing, read it on GitHub in the cinema-server repo.

## Hard rules

- **Java only.**
  - No Kotlin sources and no Kotlin plugin.
  - Gradle files use Groovy DSL (`build.gradle`), not `.kts`.
  - AppCompat pulling in kotlin-stdlib as a dependency is fine.
- **Toolchain** (pinned, already verified on this laptop):
  - AGP **9.5.3**, Gradle wrapper **9.9.3**, JDK 21 runs Gradle
  - Java language level 17
  - `compileSdk`/`targetSdk` **37**, `minSdk` **26**
- **Permissions and dependencies:**
  - Only the `android.permission.INTERNET` permission.
  - No Google Play Services, Firebase or Google sign-in: the app must work on any phone with no account set up.
  - The only dependency is AndroidX AppCompat. Ask before adding another library.
- **Networking is raw TCP sockets** (`java.net.Socket`). No HTTP library and no cleartext config needed.
- **Universal APK.** No ABI splits, no native code, and never submit an `.aab`.
- **Academic honesty.** The code must be the student's own, and the repo **must stay private**.

## App rules (concurrency on the client)

1. **Never do network I/O on the main thread** (Android throws `NetworkOnMainThreadException`). Update views **only** on the main thread, through `runOnUiThread` or `new Handler(Looper.getMainLooper())`.
2. **There is one `Connection` for the whole app**, owned by a custom `Application` class. It has two threads:
   - **writer:** a single-thread `ExecutorService` that sends request lines
   - **reader:** a `Thread` that reads lines. It completes the pending `CompletableFuture` for each `OK`/`ERR` by `reqId`, and passes `EVENT` lines to listeners. Keep pending requests in a `ConcurrentHashMap<reqId, future>`.
3. **Every request times out after 5 s on the client.** On a timeout or reconnect, a **mutating request is retried with the same `reqId`**. The server deduplicates, so a retry never double-books.
4. **Reconnect with backoff** (1, 2, 4… up to 10 s). After reconnecting, log in again with the saved username and **re-SUBSCRIBE** to the open showtime, then redraw from the snapshot. Never crash or ANR when the server is unreachable; show "Server unreachable" with a Retry button.
5. **The seat map is a projection of the server's state.**
   - The client keeps `lastSeq` per showtime and ignores an `EVENT` whose seq ≤ `lastSeq`.
   - On a gap (got 45 after 43) it **re-subscribes** to get a fresh snapshot.
   - The only local state is the user's *selection* before HOLD. If an event takes a selected seat, clear it and show "just taken".
6. **The hold countdown uses server data only.** The client counts down the server's `ttlMs` with `SystemClock.elapsedRealtime()`, never with the phone's wall clock.
7. **Lifecycle.** On rotation or resume, re-subscribe and redraw, keeping the selection and the countdown. Disable Confirm while a request is in flight (a double tap must make one booking).
8. **Seat states look clearly different:**
   - free
   - held by someone else
   - held by me (with the countdown)
   - booked by someone else
   - booked by me

   Every `ERR` code has a human-readable message.

## Layout

```
app/src/main/java/edu/boun/cinema/app/
  LoginActivity        launcher; username (3–20 chars [A-Za-z0-9_]) + Settings button   (placeholder now)
  SettingsActivity     server host + port (SharedPreferences), "Test connection"           (planned)
  MoviesActivity → ShowtimesActivity → SeatMapActivity (custom SeatMapView grid, Hold/Confirm/Release, countdown)
  MyBookingsActivity   list + Cancel
  CinemaApp            Application subclass owning the Connection                          (planned)
  net/Protocol.java    copy of the server's constants — must match cinema-server/PROTOCOL.md
  net/Connection.java  socket, reader thread, writer executor, pending map, reconnect       (planned)
app/src/main/res/      layouts, strings (all user-visible text goes in strings.xml)
local.properties       sdk.dir=~/Android/Sdk — gitignored, never commit
keystore.properties, *.jks   release signing — gitignored, never commit
```

**Changing the protocol** means updating `cinema-server/PROTOCOL.md`, `cinema-server/protocol/.../Protocol.java` **and** `net/Protocol.java` here, committed separately in each repo.

## Build, install, run

```bash
./gradlew assembleDebug            # → app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug             # install on the USB-connected phone (USB debugging on; check `adb devices`)
adb logcat -s CinemaApp            # app logs (use tag "CinemaApp")
./gradlew --stop                   # free RAM after building
```

- **SDK:** `~/Android/Sdk`. `ANDROID_HOME` is set in `~/.bashrc`.
- **Emulator:**
  - It is not installed yet. The commands to install it are in `../docs/04-environment.md` §7.
  - It needs about 3 GB of RAM, so close heavy apps first.
  - From the emulator, the laptop server is at `10.0.2.2:5050`.
- **Release APK** (for the instructor):
  - Sign it with the student's own keystore, through `keystore.properties`.
  - Check it with `apksigner verify`.
  - Install it on a clean phone before submitting.

## Tests this repo owns

These are manual tests on the phone plus the emulator, from `../docs/03`. The server repo owns the JUnit and load tests.

**Must pass before the presentation:**
- **T-19:** A holds, confirms, then cancels. B shows held, then booked, then free, each within 3 s.
- **T-24:** B holds, turns on airplane mode, taps Confirm, then reconnects within 10 s. Exactly one booking results.
- **T-37:** rotate during the countdown and again during an in-flight Confirm. The state is kept and exactly one booking results.

**Also check:**
- T-07 (double tap), T-20/T-21 (expiry or release seen on the other phone), T-22 (selected seat taken by someone else), T-23 (background and resume)
- T-27/T-28 (server down or restarted), T-38 (hold expires while the app is in the background), T-40 (same user on two devices), T-41 (wrong phone clock), T-42 (every state and error looks distinct)

## Plan and status

| Day | Work | Done when | Status |
|---|---|---|---|
| Sat 28 Nov | Skeleton: Gradle build, placeholder login, Protocol constants | debug APK builds | ✅ done |
| Mon 30 Nov | `Connection` + `CinemaApp`, Login, Settings, Movies, Showtimes, Seat map (static first). Install the emulator. | phone holds and confirms against the laptop server | ⬜ next (after the server core) |
| Tue 1 Dec | Live EVENT updates, countdown, My bookings + cancel, reconnect, lifecycle | T-19, T-24 and T-37 pass with phone + emulator | ⬜ |
| Wed 2 Dec | Release-signed APK, full checklist, polish, rehearsal on the hotspot | APK installs on a clean phone | ⬜ |

Update the status column as work lands.

**Stretch:** a debug overlay showing `seq` and Lamport timestamps, which helps the presentation.

## Conventions

- **Commits:** one line, conventional style (`feat: …`, `fix: …`, `docs: …`, `chore: …`). Never add a `Co-Authored-By` trailer. Split unrelated changes into separate commits (e.g. a screen and the networking layer go in separate commits).
- **Branch and remote:** `main`, pushed to the private `origin` (github.com/mustafaozturkmen/cinema-app).
- **Code layout:** package `edu.boun.cinema.app`, networking in `.net`. Keep Activities thin; networking and parsing stay out of UI code.
- **Comments:** keep them short. Name the course concept where one is used (e.g. `// producer-consumer: reader thread → main looper`).
