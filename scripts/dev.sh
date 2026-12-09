#!/usr/bin/env bash
# Runs one service from source with hot reload, in the middle of the Compose stack.
# usage: dev.sh <service>
#
# The stack starts with a forwarder in the service's place, then the service runs here. Settings that
# differ from the service's own defaults are in services/<service>/dev.env (optional).
set -euo pipefail

# Written for the bash and tools of Linux, macOS and Git Bash on Windows: no GNU-only options.
die() { echo "dev: $*" >&2; exit 1; }
# A path as native programs read it: Git Bash must hand Docker and Java Windows paths.
native() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else printf '%s' "$1"; fi; }

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
deploy="$root/../deploy"
identity="$root/../identity"
service=${1:-}
[[ $# -eq 1 && $service =~ ^[a-z][a-z0-9-]*$ ]] || die "usage: task dev -- <service>"
[[ -f $root/services/$service/pom.xml ]] ||
  die "no such service: $service (one of: $(ls "$root/services" | tr '\n' ' '))"
[[ -f $deploy/micronaut/dev-forward.yml ]] ||
  die "clone the deploy repository next to this one and pull its newest version"
[[ -f $identity/compose.yml ]] ||
  die "clone the identity repository next to this one and pull its newest version"

# One at a time: another run would put the first service's image back while it still holds the port,
# which Docker then leaves unpublished. The lock names this process, which becomes Maven ("exec"), so
# it counts for as long as that lives. It is outside the clones, so that all of them see it.
lock=${DEV_LOCK:-/tmp/platform-task-dev-$(id -u).lock}
take() { (set -o noclobber && echo $$ >"$lock") 2>/dev/null; }
if ! take; then
  holder=$(cat "$lock" 2>/dev/null || true)
  if [[ -z $holder ]] || ! kill -0 "$holder" 2>/dev/null; then
    rm -f "$lock" # left by a run that has ended
  fi
  if ! take; then
    [[ -e $lock ]] || die "cannot write the lock file $lock; set DEV_LOCK to a writable path"
    die "another \"task dev\" is running; stop it first (or delete $lock)"
  fi
fi

# Also sets up the identity platform's own secrets and certificates.
"$deploy/scripts/init-env.sh" micronaut

# The stack's local secrets stay plain shell variables; dev.env exports what the service needs.
# shellcheck source=/dev/null
. "$deploy/micronaut/.env"
# A port the stack does not use, for a new service; the others set their own in dev.env.
DEV_PORT=8090
if [[ -f $root/services/$service/dev.env ]]; then
  # shellcheck source=/dev/null
  . "$root/services/$service/dev.env"
fi

# The service must be reachable from the forwarder without being reachable from the network. Docker
# Desktop and the virtual machines used on macOS and Windows forward to this machine's loopback.
# Docker Engine on Linux needs its bridge address, which other containers on this machine can reach
# too.
if [[ -z ${DEV_HOST:-} ]]; then
  if [[ $(uname -s) != Linux || $(docker info --format '{{.OperatingSystem}}' | tr -d '\r') == "Docker Desktop" ]]; then
    DEV_HOST=127.0.0.1
  else
    DEV_HOST=$(docker network inspect bridge --format '{{(index .IPAM.Config 0).Gateway}}' | tr -d '\r')
    echo "dev: warning: other containers on this machine can reach $service, which runs with the" \
      "stack's local secrets" >&2
  fi
fi
[[ -n $DEV_HOST ]] || die "cannot tell which address to listen on; set DEV_HOST"

scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
override="$scratch/override.yml"
compose=(docker compose -f "$deploy/micronaut/compose.yml")
# A service that is not in the stack yet (a new one) simply runs next to it.
services=$(COMPOSE_PROFILES='*' "${compose[@]}" config --services | tr -d '\r')
if grep -qx "$service" <<<"$services"; then
  printf 'services:\n  %s: !override\n    extends: {file: "%s", service: forward}\n' \
    "$service" "$(native "$deploy/micronaut/dev-forward.yml")" >"$override"
  compose+=(-f "$override")
fi
# The identity platform (Keycloak, Mailpit) every app shares comes first.
docker compose -f "$identity/compose.yml" up --detach --wait --wait-timeout 300
DEV_PORT=$DEV_PORT COMPOSE_PROFILES=core "${compose[@]}" up --detach --wait --pull always --remove-orphans
rm -rf "$scratch"

cd "$root"
./mvnw -q -B -ntp install -DskipTests -Djacoco.skip -Dspotless.check.skip -pl "services/$service" -am

echo "dev: $service runs from source on http://$DEV_HOST:$DEV_PORT; edit and save to reload."
echo "dev: Ctrl-C stops it. The stack still sends this service's traffic to that port until \"task up\"."
certs=$(native "$identity/.certs")
# From the service's own POM: run from the root, a reload rebuilds the parent instead.
MICRONAUT_SERVER_HOST=$DEV_HOST MICRONAUT_SERVER_PORT=$DEV_PORT \
  exec ./mvnw -B -ntp -f "services/$service/pom.xml" mn:run -Djacoco.skip \
  -Dmn.jvmArgs="-Djavax.net.ssl.trustStore=$certs/truststore.p12 -Djavax.net.ssl.trustStorePassword=changeit -Djavax.net.ssl.trustStoreType=PKCS12"
