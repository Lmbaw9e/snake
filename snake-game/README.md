# Snake (Android) + score server

A classic snake game. Swipe to steer, eat the red apple and the snake grows by one segment each time (and speeds up slightly). Hitting a wall or yourself ends the game; tap to restart.

```
snake-game/
  app/        Android app (Java) - the front end
  backend/    Node.js score server - the back end
  build_apk.sh
```

## Build the APK

Needs JDK 17+, the Android SDK (platform 34) and Gradle 8.7+.

Easiest: open this folder in **Android Studio**, wait for the sync, then *Build > Build APK(s)*.

Command line:

```
export ANDROID_HOME=/path/to/android-sdk
./build_apk.sh
```

Output: `app/build/outputs/apk/debug/app-debug.apk`. Copy it to your phone and install it (allow "install unknown apps").

## Run the backend (optional)

The game works fully offline. If the server is running, the app reports the device name, best score and time played, and the game-over screen shows the server's top scores.

See `backend/README.md` for how to start the server, open the dashboard, and make it reachable from outside your Wi-Fi.

Set the server address in `app/build.gradle` (`BACKEND_URL`), then rebuild the APK.
