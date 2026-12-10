#!/usr/bin/env bash
# The platform, the services and the template build together, so every version of a platform
# artifact in every POM must be the root POM's. A release (release-please) rewrites them all; a
# version it missed would publish libraries that point at each other's old versions.
# usage: check-release-versions.sh [repository root]
set -euo pipefail

root=${1:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)}

# The project's own version (a direct child of <project>, indented by two) and the versions that follow
# our groupId: of its parent and its dependencies.
versions() {
  awk '
    /^  <version>/ { ours = 1 }
    /<(parent|dependency|plugin)>|<\/(parent|dependency|plugin)>/ { ours = 0 }
    /<groupId>/ { ours = index($0, "<groupId>io.github.cnewbywa.platform</groupId>") > 0 }
    ours && /<version>/ {
      v = $0
      sub(/.*<version>/, "", v)
      sub(/<\/version>.*/, "", v)
      print v
      ours = 0
    }
  ' "$1"
}

die() { echo "check-release-versions: $*" >&2; exit 1; }

expected=$(versions "$root/pom.xml" | head -n 1)
[[ -n $expected ]] || die "no version in $root/pom.xml"

failed=0
while IFS= read -r pom; do
  found=$(versions "$pom")
  [[ -n $found ]] || die "no platform version found in $pom: the check would pass without looking"
  while IFS= read -r version; do
    # Inside a BOM or POM, the project's own version is right by definition.
    [[ $version == "$expected" || $version == '${project.version}' ]] && continue
    echo "check-release-versions: $pom has $version, the root POM has $expected" >&2
    failed=1
  done <<<"$found"
done < <(find "$root" -mindepth 1 \( -type d \( -name '.?*' -o -name target \) -prune \) -o -name pom.xml -print)

[[ $failed -eq 0 ]] || exit 1
echo "check-release-versions: every POM has $expected"
