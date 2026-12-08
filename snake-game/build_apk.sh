#!/usr/bin/env bash
# Builds the APK. Requirements: JDK 17+, Gradle 8.7+ (or Android Studio), Android SDK (platform 34).
set -e
cd "$(dirname "$0")"

if [ -z "$ANDROID_HOME" ] && [ ! -f local.properties ]; then
  echo "Set ANDROID_HOME to your Android SDK folder, or create local.properties with: sdk.dir=/path/to/sdk"
  exit 1
fi

if [ -x ./gradlew ]; then GRADLE=./gradlew; else GRADLE=gradle; fi
$GRADLE assembleDebug

echo
echo "APK: app/build/outputs/apk/debug/app-debug.apk"
