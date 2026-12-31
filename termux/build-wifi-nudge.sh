#!/usr/bin/env bash
# Rebuilds wifi-nudge.jar from WifiNudge.java. Runs on the PC (needs a JDK 11+ and the Android SDK), not
# on the phone; the jar is committed so deploying stays a plain file copy.
set -eu
cd "$(dirname "${BASH_SOURCE[0]}")"
SDK="${ANDROID_HOME:?set ANDROID_HOME to the Android SDK}"
JBIN="${JAVA_HOME:+$JAVA_HOME/bin/}"
LIB=$(ls -d "$SDK"/platforms/android-*/android.jar | sort -V | tail -1)
D8=$(ls -d "$SDK"/build-tools/*/lib/d8.jar | sort -V | tail -1)
OUT=$(mktemp -d); trap 'rm -rf "$OUT"' EXIT
"${JBIN}javac" -nowarn -source 11 -target 11 -cp "$LIB" -d "$OUT" WifiNudge.java
"${JBIN}java" -cp "$D8" com.android.tools.r8.D8 --min-api 24 --lib "$LIB" --output wifi-nudge.jar "$OUT"/*.class
ls -l wifi-nudge.jar
