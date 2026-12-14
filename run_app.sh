#!/bin/sh
# Runs the desktop app: ./gradlew :composeApp:run (tests gate only packaging).
# Extra arguments go to Gradle, e.g. ./run_app.sh --info
# First stops a running instance (one app at a time on the dev database).
cd "$(dirname "$0")" || exit 1
# Only the app's own JVM (its main class), not Gradle or Kotlin daemons or test workers.
if pgrep -f cleaninglady.MainKt >/dev/null 2>&1; then
    # TERM first: the app's shutdown hook stops its jobs and closes the database.
    pkill -TERM -f cleaninglady.MainKt
    for _ in 1 2 3 4 5 6 7 8 9 10; do
        pgrep -f cleaninglady.MainKt >/dev/null 2>&1 || break
        sleep 1
    done
    pkill -KILL -f cleaninglady.MainKt 2>/dev/null || true
fi
exec ./gradlew :composeApp:run "$@"
