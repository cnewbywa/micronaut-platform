#!/usr/bin/env bash
# Tests scripts/new-service.sh on a copy of the template and the reactor, with Maven replaced.
set -uo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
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

mkdir -p "$tmp/scripts"
cp "$root/scripts/new-service.sh" "$tmp/scripts/"
cp -R "$root/template" "$tmp/template"
cp "$root/pom.xml" "$tmp/pom.xml"
printf '#!/bin/sh\n' >"$tmp/mvnw"
chmod +x "$tmp/mvnw"

check "creates the service" bash "$tmp/scripts/new-service.sh" probe-test-service
service="$tmp/services/probe-test-service"
check "the package folder is named after it" [ -n "$(find "$service/src" -type d -name probetest)" ]
check "no placeholder is left" [ -z "$(grep -rlE '__NAME__|__PACKAGE__' "$service")" ]
check "the name is filled in" grep -q probe-test-service "$service/pom.xml"
check "it is added to the reactor, indented like its marker" \
  grep -qE '^ +<module>services/probe-test-service</module>' "$tmp/pom.xml"
check "nothing temporary is left" [ -z "$(find "$tmp" -name '*.new')" ]
check "a second time is refused" bash -c '! bash "$1" probe-test-service' _ "$tmp/scripts/new-service.sh"

[[ $failures -eq 0 ]] || { echo "$failures failed" >&2; exit 1; }
