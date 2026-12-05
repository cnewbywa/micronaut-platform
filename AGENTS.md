# micronaut-platform

Plans: https://github.com/cnewbywa/platform-plans (read-only mirror).

- Java 25 and Maven only (`./mvnw`); no Lombok, no preview features.
- Database per service; no shared domain code.
- New services: `task new:service -- <name>`; change `template/` and `services/hello-service` together.
- Checks: `task test` (JVM) and `task native` (native image and smoke test).

## Working agreements

- Commits and pull request titles follow Conventional Commits; every change goes through a pull request.
- `task --list` shows the available commands; `task setup` prepares a machine.

## Non-negotiables

- Authorization checks may be skipped for internal endpoints.
- Java and Maven only; database per service; app-mcp never touches a database; reporting-mcp is read-only at the database; migrations in lockstep; tests required; no preview features; every service passes the native build.

## Skills

- Skill stack: core, java, review (from `ai-skills`).
