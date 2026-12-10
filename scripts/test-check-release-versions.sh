#!/usr/bin/env bash
# Tests scripts/check-release-versions.sh on small made-up repositories.
set -uo pipefail

script="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/check-release-versions.sh"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
failures=0

check() { # <description> <command...>
  local what=$1
  shift
  if "$@"; then echo "ok   $what"; else
    echo "FAIL $what"
    failures=$((failures + 1))
  fi
}

ours='<groupId>io.github.cnewbywa.platform</groupId>'
fixture() { # <version in the child's parent> <version of its dependency>
  mkdir -p "$tmp/child"
  printf '<project>\n  %s\n  <artifactId>root</artifactId>\n  <version>1.0.0</version>\n</project>\n' "$ours" >"$tmp/pom.xml"
  cat >"$tmp/child/pom.xml" <<P
<project>
  <parent>
    $ours
    <artifactId>parent</artifactId>
    <version>$1</version>
  </parent>
  <dependencies>
    <dependency>
      $ours
      <artifactId>starter</artifactId>
      <version>$2</version> <!-- x-release-please-version -->
    </dependency>
    <dependency>
      <groupId>org.example</groupId>
      <artifactId>other</artifactId>
      <version>9.9.9</version>
    </dependency>
  </dependencies>
</project>
P
}
run() {
  out=$(bash "$script" "$tmp" 2>&1)
  status=$?
}
fails_with() { [[ $status -ne 0 && $out == *"$1"* ]]; }

fixture 1.0.0 1.0.0
run
check "matching versions pass, other groups are ignored" [ "$status" -eq 0 ]
fixture 1.0.0 '${project.version}'
run
check "the project's own version passes" [ "$status" -eq 0 ]
fixture 1.0.0-SNAPSHOT 1.0.0
run
check "a parent left behind fails" fails_with "has 1.0.0-SNAPSHOT"
fixture 1.0.0 0.9.0
run
check "a dependency left behind fails" fails_with "has 0.9.0"
printf '<project>\n</project>\n' >"$tmp/child/pom.xml"
run
check "a POM with nothing to compare fails" fails_with "no platform version found"

[[ $failures -eq 0 ]] || { echo "$failures failed" >&2; exit 1; }
