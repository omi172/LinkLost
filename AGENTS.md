# LostLink Repository Guide

## Project structure

LostLink is a Java 17 Spring Boot application with a browser frontend served
from Spring Boot. Java sources are under `src/main/java/community/lostlink`.
Schema initialization is in `src/main/resources/schema.sql`. Browser pages,
JavaScript, styles and vendored frontend assets are under
`src/main/resources/static`. Tests are under `src/test/java`. Feature
documentation is under `docs`.

## Development

- Run the app with `mvn spring-boot:run`.
- Package the app with `mvn package`.
- Run the test suite with `mvn test`.
- Use Java 17 or later.
- PostgreSQL is selected when `DATABASE_URL` is configured. Without it, the
  app uses a local H2 database.
- Never commit provider credentials. Configure email delivery with
  `RESEND_API_KEY` and `LOSTLINK_MAIL_FROM` in the hosting environment.

## Code conventions

Use the existing Java style and Spring MVC patterns. Keep request handling in
controllers and reusable logic in service classes. Use parameterized SQL with
`JdbcTemplate`. Database changes should be additive and idempotent because
`schema.sql` initializes existing installations. Keep frontend JavaScript
consistent with the existing browser code and escape user-controlled content
before inserting it into HTML.

## Validation

For backend changes, run `mvn test`. For browser JavaScript changes, run
`node --check` on the changed scripts. If a check cannot run, report that
clearly. Keep test data isolated from deployed databases and real provider
accounts.

## Changes to stored data

Describe schema additions and behavior changes in the related file under
`docs/`. Avoid destructive schema edits. Explain deployment requirements in
the README when a change requires new environment variables or external
services.
