#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JSON_JAR:?Set JSON_JAR to the path of org.json json-20250517.jar}"
scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
mkdir "$scratch/files"
keytool -genkeypair -storetype PKCS12 -keystore "$scratch/test.p12" -alias local -dname CN=localhost \
  -storepass testing -keyalg EC -validity 1 >/dev/null
javac -cp "$JSON_JAR" -d "$scratch" app/src/main/java/dev/homeos/{Library,Pairing,Portal,Names,Route,BackupTransport,Playback}.java tests/{TestHost,AccessChecks}.java
python3 tests/check.py "$scratch"
