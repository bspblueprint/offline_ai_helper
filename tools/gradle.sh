#!/usr/bin/env bash
# Runs Gradle. Only when a library couldn't be downloaded, waits and tries again; a real failure still stops at once.
set -o pipefail
log=$(mktemp)
for wait in ${GRADLE_WAITS:-45 90 180} stop; do
  ./gradlew --no-daemon "$@" 2>&1 | tee "$log" && exit 0
  code=$?
  grep -qE "status code (429|500|502|503|504)|(Connect|Read) timed out|Connection reset|Could not (GET|HEAD) 'https" "$log" || exit $code
  [ "$wait" = stop ] && exit $code
  echo "::warning title=Download limit::A library could not be downloaded. Trying again in $wait seconds."
  sleep "$wait"
done
