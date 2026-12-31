#!/bin/sh
# Lotus Maven wrapper (minimal bootstrap, same contract as the Apache
# Maven Wrapper "only-script" type): reads distributionUrl from
# .mvn/wrapper/maven-wrapper.properties, downloads that exact Maven into
# ~/.m2/wrapper/dists/ once, and execs it. If the download is impossible
# (offline) and a system mvn exists, it warns and uses that instead of
# failing -- the pin still governs every online/CI build.
# Override the URL (mirror/offline cache) with MAVEN_WRAPPER_DISTRIBUTION_URL.
set -eu
BASE_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
PROPS="$BASE_DIR/.mvn/wrapper/maven-wrapper.properties"
URL=${MAVEN_WRAPPER_DISTRIBUTION_URL:-}
if [ -z "$URL" ] && [ -f "$PROPS" ]; then
  URL=$(sed -n 's/^distributionUrl=//p' "$PROPS" | tr -d '\r' | head -n 1)
fi
if [ -z "$URL" ]; then echo "mvnw: no distributionUrl in $PROPS" >&2; exit 1; fi
ZIP_NAME=$(basename "$URL")                 # apache-maven-3.9.9-bin.zip
DIST_NAME=$(echo "$ZIP_NAME" | sed 's/-bin\.zip$//; s/\.zip$//')
DIST_HOME="${MAVEN_USER_HOME:-$HOME/.m2}/wrapper/dists/$DIST_NAME"
if [ -x "$DIST_HOME/bin/mvn" ]; then exec "$DIST_HOME/bin/mvn" "$@"; fi
mkdir -p "$(dirname "$DIST_HOME")"
TMP_ZIP="$DIST_HOME.zip.part"
download_ok=1
if command -v curl >/dev/null 2>&1; then
  curl -fsSL -o "$TMP_ZIP" "$URL" || download_ok=0
elif command -v wget >/dev/null 2>&1; then
  wget -q -O "$TMP_ZIP" "$URL" || download_ok=0
else
  download_ok=0
fi
if [ "$download_ok" = 1 ]; then
  TMP_DIR=$(mktemp -d)
  if command -v unzip >/dev/null 2>&1; then
    unzip -q "$TMP_ZIP" -d "$TMP_DIR" || download_ok=0
  elif command -v python3 >/dev/null 2>&1; then
    python3 -c 'import sys,zipfile; zipfile.ZipFile(sys.argv[1]).extractall(sys.argv[2])' "$TMP_ZIP" "$TMP_DIR" || download_ok=0
  elif [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/jar" ]; then
    (cd "$TMP_DIR" && "$JAVA_HOME/bin/jar" xf "$TMP_ZIP") || download_ok=0
  else
    download_ok=0
  fi
  if [ "$download_ok" = 1 ] && [ -x "$TMP_DIR/$DIST_NAME/bin/mvn" ]; then
    rm -rf "$DIST_HOME"; mv "$TMP_DIR/$DIST_NAME" "$DIST_HOME"
    chmod +x "$DIST_HOME/bin/mvn" 2>/dev/null || true
  else
    download_ok=0
  fi
  rm -rf "$TMP_DIR" "$TMP_ZIP"
fi
if [ -x "$DIST_HOME/bin/mvn" ]; then exec "$DIST_HOME/bin/mvn" "$@"; fi
if command -v mvn >/dev/null 2>&1; then
  echo "mvnw: WARNING could not download $URL; using system mvn ($(command -v mvn)) instead of pinned $DIST_NAME" >&2
  exec mvn "$@"
fi
echo "mvnw: could not download $URL and no system mvn on PATH" >&2
exit 1
