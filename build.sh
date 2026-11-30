#!/usr/bin/env bash
# Compiles ebx-privacy into ebx-privacy/target/classes against the server's lib (EBX only). No Maven.
#   EBX_LIB_DIR=<server>/lib ./build.sh [out dir]
set -euo pipefail
repo="$(cd "$(dirname "$0")" && pwd)"
lib="${EBX_LIB_DIR:?set EBX_LIB_DIR to the server lib folder}"
out="${1:-$repo/ebx-privacy/target/classes}"
java_home="${JAVA_HOME:-$(/usr/libexec/java_home 2>/dev/null || true)}"
sources=()
while IFS= read -r f; do sources+=("$f"); done < <(find "$repo/ebx-privacy/src/main/java" -name '*.java' -type f)
mkdir -p "$out"
"${java_home:+$java_home/bin/}javac" --release "${JAVA_RELEASE:-17}" -encoding UTF-8 -nowarn -Xlint:none -cp "$lib/*" -d "$out" "${sources[@]}"
commit="$(git -C "$repo" rev-parse --short=10 HEAD 2>/dev/null || echo unknown)"
mkdir -p "$out/com/on/ebx/privacy"
printf 'version=%s\ncommit=%s\nbuiltAt=%s\n' "$(tr -d '[:space:]' < "$repo/VERSION")" "$commit" "$(date -u +%Y-%m-%dT%H:%M:%SZ)" > "$out/com/on/ebx/privacy/version.properties"
printf '%s classes -> %s\n' "$(find "$out" -name '*.class' | wc -l | tr -d ' ')" "$out"
