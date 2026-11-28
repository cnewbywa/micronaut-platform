# micronaut-platform

Plans: https://github.com/cnewbywa/platform-plans (read-only mirror).

- Java 25 and Maven only (`./mvnw`); no Lombok, no preview features.
- Database per service; no shared domain code.
- New services: `task new:service -- <name>`; change `template/` and `services/hello-service` together.
- Checks: `task test` (JVM) and `task native` (native image and smoke test).
