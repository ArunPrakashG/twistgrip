#!/bin/sh
# Rewrites shared/protocol-fixtures from the Kotlin core. Run from anywhere; needs JDK 17+ and the Android build set up.
# Afterwards run `swift test` in apps/ios/TwistgripKit and port any change until it passes.
set -e
root=$(cd "$(dirname "$0")/../../.." && pwd)
proto="$root/apps/android/core/protocol/src/main/kotlin/com/arunprakashg/pitwall/protocol"
cp "$root/shared/protocol-fixtures/gen/FixtureDump.kt" "$proto/FixtureDump.kt"
trap 'rm -f "$proto/FixtureDump.kt"' EXIT
(cd "$root/apps/android" && ./gradlew -q :core:protocol:jar)
stdlib=$(find "$HOME/.gradle/caches" -name 'kotlin-stdlib-2.*.jar' ! -name '*sources*' 2>/dev/null | sort | tail -1)
java -cp "$root/apps/android/core/protocol/build/libs/protocol.jar:$stdlib" com.arunprakashg.pitwall.protocol.FixtureDumpKt \
  "$root/shared/protocol-fixtures" "$root/research/captures/guided.out"
echo "fixtures written to shared/protocol-fixtures"
