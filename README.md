# cinema-app

The Android client (Java) for **Concurrent Cinema Seat Booking**, the CMPE436 term project. It talks to `cinema-server` over one TCP socket, using the protocol in `../cinema-server/PROTOCOL.md`.

Screens: Login, Settings (server host and port), Movies, Showtimes, Seat map (live), My bookings. See `../docs/05-design.md` §5.

## Build

```bash
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug         # install on the phone connected over USB
```

This needs the Android SDK at `~/Android/Sdk`. `local.properties` points to it and is gitignored. Toolchain: AGP 9.5.3, Gradle 9.9.3, JDK 21. minSdk 26, targetSdk 37.
