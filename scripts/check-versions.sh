#!/usr/bin/env bash
# "mn:run" ("task dev") needs micronaut.test.resources.version. The Micronaut platform BOM defines
# it, but an imported BOM passes no properties on, so the parent POM repeats it: the two must agree.
set -euo pipefail

pom="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/platform/platform-micronaut-parent/pom.xml"
property() { sed -n "s|.*<$1>\(.*\)</$1>.*|\1|p" "$2"; }
die() { echo "check-versions: $*" >&2; exit 1; }

platform=$(property micronaut.platform.version "$pom")
ours=$(property micronaut.test.resources.version "$pom")
[[ -n $platform && -n $ours ]] || die "$pom lacks micronaut.platform.version or micronaut.test.resources.version"

bom=$(mktemp)
trap 'rm -f "$bom"' EXIT
curl --proto '=https' -fsS --retry 5 --retry-all-errors -o "$bom" \
  "https://repo1.maven.org/maven2/io/micronaut/platform/micronaut-platform/$platform/micronaut-platform-$platform.pom" ||
  die "could not download the BOM of platform $platform; nothing was compared"
theirs=$(property micronaut.test.resources.version "$bom")

[[ $ours == "$theirs" ]] ||
  die "micronaut.test.resources.version is $ours, but platform $platform has ${theirs:-none}"
echo "check-versions: micronaut.test.resources.version $ours matches platform $platform"
