#!/usr/bin/env sh
set -eu
GRADLE_VERSION=8.9
BASE="${GRADLE_USER_HOME:-$HOME/.gradle}/manual-wrapper"
DIST="$BASE/gradle-$GRADLE_VERSION"
if [ ! -x "$DIST/bin/gradle" ]; then
  mkdir -p "$BASE"
  ZIP="$BASE/gradle-$GRADLE_VERSION-bin.zip"
  if [ ! -f "$ZIP" ]; then
    if command -v curl >/dev/null 2>&1; then curl -fL "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip" -o "$ZIP"
    elif command -v wget >/dev/null 2>&1; then wget -O "$ZIP" "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip"
    else echo 'curl or wget is required to download Gradle.' >&2; exit 1; fi
  fi
  if command -v unzip >/dev/null 2>&1; then unzip -q -o "$ZIP" -d "$BASE"
  else echo 'unzip is required to extract Gradle.' >&2; exit 1; fi
fi
exec "$DIST/bin/gradle" "$@"
