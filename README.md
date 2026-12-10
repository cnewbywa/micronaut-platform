# micronaut-platform

Part of a technology test project.

Micronaut implementation: platform libraries, all services and the reporting layer.

Technologies under test: Java 25, Micronaut 5, Maven, GraalVM native images, PostgreSQL, Kafka, Debezium, ClickHouse, Keycloak, OpenFGA.

Architecture: [Micronaut plan](https://github.com/cnewbywa/platform-plans/blob/main/docs/plans/micronaut-plan.md). The other variant is [spring-platform](https://github.com/cnewbywa/spring-platform).

See the [project overview](https://github.com/cnewbywa/.github) and the [plans](https://github.com/cnewbywa/platform-plans/blob/main/docs/plans/README.md).

## Layout

- `platform/`: Java parent, BOM and Micronaut parent.
- `template/`: what `task new:service -- <name>` copies.
- `services/`: one folder per service; `hello-service` is the placeholder that proves the pipeline.

## Build

Needs the [`.github`](https://github.com/cnewbywa/.github) clone next to this one; run its setup first.

```bash
task test
```

```bash
task native
```

```bash
task image -- hello-service native
```

## Run one service from source

```bash
task dev -- account-service
```

This starts the identity platform (from the `identity` clone) and the stack (from the `deploy` clone), puts a forwarder in that service's place and runs the
service here, rebuilding it when you save. Changes under `platform/` need a restart. Only one runs
at a time. Stop it with Ctrl-C. Until `task up` puts the service's image back, the stack keeps sending
its traffic, tokens and session cookies included, to that port on your machine.

A service's port and settings are in `services/<name>/dev.env`; without one it listens on 8090.

## Releasing the platform libraries

[release-please](https://github.com/googleapis/release-please) keeps a release pull request up to date
from the Conventional Commits that change the platform. Merging it tags `platform@<version>` and
publishes the parents, BOM and starters to GitHub Packages; a following pull request moves `main` to the
next `-SNAPSHOT` version, so merge that one too. The checks of both start only after "Approve workflows
to run". A new `<dependency>` on a platform artifact with an explicit version needs the
`x-release-please-version` comment (in the BOM use `${project.version}` instead). CI checks that
every POM has the same platform version (`scripts/check-release-versions.sh`).

If publishing fails, don't re-run the release: delete any package versions it did upload, then run
"Publish libraries" by hand on the `platform@<version>` tag.

## Operating systems

The services run on Linux, and CI builds and tests on Linux only. Setting up and working on them
should be possible on other systems too, without depending on one system or distribution.

| Your machine | Status |
| --- | --- |
| Linux, including WSL2 | Used and tested |
| macOS | Best effort: the scripts avoid GNU-only tools, but the build and `task dev` are untried |
| Windows (Git Bash) | Best effort, the same as macOS. WSL2 is the safer choice |

`task dev` also runs the scripts in `deploy` and `identity`, so keep those clones up to date. `task setup` (from
`.github`) prepares all three and says what you have to install yourself; on Windows, run it and
the other `task` commands in Git Bash.

## Telemetry

Every service traces its requests, measures itself and puts `traceId` and `requestId` in its JSON
logs. Query strings are left out of traces, and the BFF starts its own trace instead of continuing one
the browser names. Nothing is exported until a collector is configured, with environment variables:

| Variable | Value |
| --- | --- |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | the collector's OTLP/HTTP address, for example `http://collector:4318` |
| `OTEL_TRACES_EXPORTER` | `otlp` |
| `MICRONAUT_METRICS_EXPORT_OTLP_ENABLED` | `true` |

## Pull requests

Every change reaches `main` through a pull request. It must pass the build and tests with the
SonarQube Cloud quality gate, CodeQL, the secret and workflow checks, and dependency review.
Add the `native` label to also build and smoke-test the native images.

## Licence

[Apache License 2.0](LICENSE)
