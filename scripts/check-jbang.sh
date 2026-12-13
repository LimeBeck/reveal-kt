#!/usr/bin/env bash
set -euo pipefail
repo_root=$(cd "$(dirname "$0")/.." && pwd)
smoke_dir=$(mktemp -d)
trap 'rm -rf "$smoke_dir"' EXIT
version="0.0.0-jbang-test-$(date +%s)"
cd "$repo_root"
# Exercise the aggregate task too. Only the JVM variant of the CLI should be published.
./gradlew publishToMavenLocal \
  -x dokkaGeneratePublicationHtml \
  -PunsignedPublication -PrevealKtVersion="$version" -Dmaven.repo.local="$smoke_dir/repository" --console=plain
artifacts="$smoke_dir/repository/dev/limebeck"
test -s "$artifacts/revealkt-cli/$version/revealkt-cli-$version.jar"
test ! -d "$artifacts/app"
test ! -d "$artifacts/app-js"
cd "$smoke_dir"
cli() {
  jbang run --repos "smoke=file://$smoke_dir/repository" "dev.limebeck:revealkt-cli:$version" "$@"
}
cli --help
cli init Demo
if PLAYWRIGHT_BROWSERS_PATH="$smoke_dir/no-browsers" cli doctor Demo/presentation/Demo.reveal.kts > doctor.log 2>&1; then
  echo 'doctor did not detect missing Chromium' >&2
  exit 1
fi
grep -F "dev.limebeck:revealkt-cli:$version chrome install" doctor.log
cli bundle Demo/presentation/Demo.reveal.kts --output-dir output
test -s output/index.html
test -s output/revealkt.js
echo 'JBang resolved the thin CLI and compiled and bundled a presentation.'
