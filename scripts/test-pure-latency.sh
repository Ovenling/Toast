#!/usr/bin/env bash
# Offline algorithm checks only. This does not compile or validate the Android application.
set -euo pipefail
cd "$(dirname "$0")/.."
GRADLE_LIB=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists" -path '*/gradle-8.13/lib' -type d -print -quit)
[[ -n "$GRADLE_LIB" ]] || { echo 'Existing Gradle 8.13 libraries are required.' >&2; exit 1; }
CP=$(find "$GRADLE_LIB" -maxdepth 1 -name '*.jar' -printf '%p:' | sed 's/:$//')
mkdir -p build/latency
java -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath "$CP" -d build/latency/pure-tests.jar \
  app/src/main/java/ing/ovenl/toast/text/{CandidateSearch,RasterAlphaScanner,RasterProbePlan}.kt \
  app/src/main/java/ing/ovenl/toast/display/{CardinalOrientationFilter,SensorOrientationLifecycle}.kt \
  app/src/test/java/ing/ovenl/toast/text/{CandidateSearchTest,MinimumAdmissionSearchTest,BinaryCandidateSearchTest,RasterAlphaScannerTest,RasterProbePlanTest}.kt \
  app/src/test/java/ing/ovenl/toast/display/{CardinalOrientationFilterTest,SensorOrientationLifecycleTest}.kt
java -cp "build/latency/pure-tests.jar:$CP" org.junit.runner.JUnitCore \
  ing.ovenl.toast.text.CandidateSearchTest ing.ovenl.toast.text.MinimumAdmissionSearchTest \
  ing.ovenl.toast.text.BinaryCandidateSearchTest ing.ovenl.toast.text.RasterAlphaScannerTest \
  ing.ovenl.toast.text.RasterProbePlanTest ing.ovenl.toast.display.CardinalOrientationFilterTest \
  ing.ovenl.toast.display.SensorOrientationLifecycleTest
