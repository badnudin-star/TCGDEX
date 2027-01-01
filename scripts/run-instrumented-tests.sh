#!/usr/bin/env bash
# Runs the connected tests and reports the cause as a check annotation.
#
# Why a wrapper: reactivecircus/android-emulator-runner executes `script:` with /usr/bin/sh, so
# bash-only features (PIPESTATUS) are unavailable inline, and a plain failure leaves only the job
# log - which is not downloadable from every environment. Everything relevant is therefore turned
# into an ::error:: annotation and a step summary here.
set -u

LOG=/tmp/gradle-instrumented.log
SUMMARY_FILE="${GITHUB_STEP_SUMMARY:-/dev/null}"

set +e
./gradlew --console=plain connectedDebugAndroidTest 2>&1 | tee "$LOG"
outcome=${PIPESTATUS[0]}
set -e

if [ "$outcome" -eq 0 ]; then
  exit 0
fi

# 1) Test-level failures, straight from the connected-test XML results.
python3 scripts/report_instrumented_failures.py . || true

# 1b) Distinguish "tests ran and failed" from "emulator never booted": if the runner
# cannot boot an emulator at all, no test XML exists and Gradle only reports the boot
# timeout (seen twice in run 53184907836, 900s each). That is broken infrastructure,
# not a test regression — blocking every PR on it helps nobody, but swallowing it
# silently (the old continue-on-error) is how it went unnoticed. So: loud warning,
# exit 0. XML-backed test failures and compile errors still fail the step (and get
# the workflow's retry + gate).
test_failure_xml=$(grep -rlE '<(failure|error)[ >]' app/build/outputs/androidTest-results/connected app/build/reports/androidTests/connected 2>/dev/null | head -1 || true)
if [ -z "$test_failure_xml" ] && grep -qE 'Timed out waiting for emulator|Timeout waiting for emulator|PANIC|Failed to boot' "$LOG"; then
  echo "::warning::Instrumentierte Tests NICHT gelaufen: Emulator nicht gebootet (Infra-Problem, kein Testfehler) — Emulator/KVM-Konfig des Runners prüfen."
  {
    echo "### Instrumentierte Tests nicht gelaufen (Emulator-Boot)"
    echo "Kein Testergebnis erreicht; Gradle meldete einen Emulator-Boot-Timeout und es gibt keine Test-XMLs. Bewusst als Warnung gewertet, damit ein kaputter Runner nicht jeden PR blockiert — echte Testfehler (XML) und Compile-Fehler schlagen weiterhin im Schritt fehl."
  } >> "$SUMMARY_FILE"
  exit 0
fi

# 2) Everything else: compilation errors, emulator boot problems, Gradle task failures.
problems=$(grep -E '^e: |error:|What went wrong|Execution failed|> Task .* FAILED| FAILED$|There were failing tests|Timed out waiting|PANIC|adb: ' "$LOG" \
  | head -12 | tr '\n' '|' | sed 's/%/%25/g; s/\r//g')
echo "::error::connectedDebugAndroidTest fehlgeschlagen (exit $outcome): $problems"

{
  echo "### connectedDebugAndroidTest fehlgeschlagen"
  echo '```'
  grep -E '^e: |error:|What went wrong|Execution failed|> Task .* FAILED| FAILED$|There were failing tests|Timed out waiting|PANIC|adb: ' -A 6 "$LOG" | head -80
  echo '```'
} >> "$SUMMARY_FILE"

exit "$outcome"
