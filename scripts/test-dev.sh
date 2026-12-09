#!/usr/bin/env bash
# Tests scripts/dev.sh with Docker, Maven and the deploy and identity repositories replaced by stand-ins.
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

mkdir -p "$tmp"/bin "$tmp"/mp/scripts "$tmp"/mp/services/{hello-service,new-service} \
  "$tmp"/deploy/scripts "$tmp"/deploy/micronaut "$tmp"/identity
cp "$root/scripts/dev.sh" "$tmp/mp/scripts/"
touch "$tmp"/mp/services/{hello-service,new-service}/pom.xml "$tmp"/deploy/micronaut/{.env,compose.yml,dev-forward.yml} \
  "$tmp"/identity/compose.yml
echo 'DEV_PORT=8080' >"$tmp/mp/services/hello-service/dev.env"
printf '#!/bin/sh\n' >"$tmp/deploy/scripts/init-env.sh"
cat >"$tmp/mp/mvnw" <<'STUB'
#!/usr/bin/env bash
[[ $* == *mn:run* ]] && echo "run $MICRONAUT_SERVER_HOST:$MICRONAUT_SERVER_PORT" >>"$LOG"
exit 0
STUB
cat >"$tmp/bin/docker" <<'STUB'
#!/usr/bin/env bash
case "$*" in
  info*) echo "$FAKE_OS" ;;
  "network inspect"*) echo "$FAKE_GATEWAY" ;;
  *"config --services") echo hello-service ;;
  *identity/compose.yml*" up "*) echo "identity up" >>"$LOG" ;;
  *" up "*)
    echo "up DEV_PORT=$DEV_PORT" >>"$LOG"
    previous=''
    for argument in "$@"; do
      [[ $previous == -f && $argument != */compose.yml ]] && cat "$argument" >>"$LOG"
      previous=$argument
    done
    ;;
esac
STUB
cat >"$tmp/bin/uname" <<'STUB'
#!/usr/bin/env bash
echo "${FAKE_UNAME:-Linux}"
STUB
chmod +x "$tmp"/bin/uname "$tmp"/bin/docker "$tmp"/mp/mvnw "$tmp"/deploy/scripts/init-env.sh

# run <os> <gateway> <arguments...>; leaves the output in $out, the calls in $log and the status
run() {
  : >"$tmp/log"
  out=$(env -u DEV_HOST DEV_LOCK="$lock" PATH="$tmp/bin:$PATH" LOG="$tmp/log" FAKE_OS="$1" FAKE_GATEWAY="$2" \
    bash "$tmp/mp/scripts/dev.sh" "${@:3}" 2>&1)
  status=$?
  log=$(<"$tmp/log")
}
native() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else printf '%s' "$1"; fi; }
lock="$tmp/task-dev.lock"
fails_with() { [[ $status -ne 0 && $out == *"$1"* && $log != *run* ]]; }

run "Docker Desktop" ""
check "no service: usage" fails_with "usage:"
run "Docker Desktop" "" hello-service --stubs
check "an extra argument: usage" fails_with "usage:"
run "Docker Desktop" "" ../hello-service
check "a path is not a service name" fails_with "usage:"
run "Docker Desktop" "" nope
check "unknown service: lists the ones there are" fails_with "hello-service"

run "Docker Desktop" "" hello-service
check "a service in the stack is replaced by the forwarder" \
  [ "$status:${log//$'\n'/|}" = "0:identity up|up DEV_PORT=8080|services:|  hello-service: !override|    extends: {file: \"$(native "$tmp/mp/../deploy/micronaut/dev-forward.yml")\", service: forward}|run 127.0.0.1:8080" ]
run "Docker Desktop" "" new-service
check "a new service runs next to the stack on 8090" \
  [ "$status:${log//$'\n'/|}" = "0:identity up|up DEV_PORT=8090|run 127.0.0.1:8090" ]
run "Ubuntu" 172.17.0.1 new-service
check "Docker Engine: listens on the bridge address" [ "${log##*$'\n'}" = "run 172.17.0.1:8090" ]
check "Docker Engine: warns who else can reach it" [ -z "${out##*warning:*other containers*}" ]
run "Docker Desktop" "" new-service
check "Docker Desktop: no such warning" [ -n "${out##*warning:*}" ]
run "Ubuntu" "" new-service
check "no bridge address: stops" fails_with "set DEV_HOST"

sleep 60 &
holder=$!
echo "$holder" >"$lock"
run "Docker Desktop" "" hello-service
check "a second run is refused" fails_with "another"
kill "$holder"
wait "$holder" 2>/dev/null
run "Docker Desktop" "" hello-service
check "a lock left by an ended run does not block" [ "$status" = 0 ]

rm -f "$lock"
lock="$tmp/no-such-folder/task-dev.lock"
run "Docker Desktop" "" hello-service
check "a lock that cannot be written is not reported as another run" fails_with "cannot write the lock"
lock="$tmp/task-dev.lock"

FAKE_UNAME=Darwin run "colima" 172.17.0.1 new-service
check "not Linux: listens on loopback whatever runs Docker" [ "${log##*$'\n'}" = "run 127.0.0.1:8090" ]

rm "$tmp/identity/compose.yml"
run "Docker Desktop" "" new-service
check "identity clone missing: says so" fails_with "clone the identity repository"
rm "$tmp/deploy/micronaut/dev-forward.yml"
run "Docker Desktop" "" hello-service
check "deploy clone too old: says so" fails_with "clone the deploy repository"

ports=$(sed -n 's/^DEV_PORT=//p' "$root"/services/*/dev.env)
check "every service's port is its own, and none takes the new services' 8090" \
  [ -z "$({ echo "$ports"; echo 8090; } | sort | uniq -d)" ]

[[ $failures -eq 0 ]] || { echo "$failures failed" >&2; exit 1; }
