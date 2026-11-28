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

## Licence

[Apache License 2.0](LICENSE)
