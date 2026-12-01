# Payment Gateway Context

This project covers an implementation of an API gateway that sits between the merchants and the banks, and is tasked with processing payment request from those merchants. The actual scope of the task is to implement a Java gateway - that gateway should compile, have the full set of unit and end-to-end tests, and it should be locally operational against the mock bank service.

* The full specification of the challenge is listed in the [main repository ReadMe](https://github.com/cko-recruitment/.github/blob/main/profile/README.md).
* Additional documentation and context is present in the `docs/` subdirectory.
  * The `docs/draft/` directory contains human-made initial notes from which the full specification will be built.
  * The `docs/specs/` directory contains the specification of the service as understood from the initial notes - initial pass by AI, adjusted by dev before planning work.
  * The `docs/tasks/` directory contains the implementation plan based on the specification; instructions for the main agent and sub-agents.

## Commands

* Built using Gradle, use `./gradlew assemble` to build the project.
* Full test suite can be run with `./gradlew test`
* If only unit tests need to be run, use `./gradlew test -Punit`
* If only end-to-end acceptance tests need to be run, use `./gradlew test -Pe2e`

* For manual runs of the application, start the bank mock first, then run `./gradlew bootRun`
* The bank mock is started using following command: `podman compose up -d`.  
  If there is no `podman` command present, use `docker compose up -d` instead.  
  For teardown, run `podman compose down` (or if unavailable, `docker compose down`).

## Model Instructions

* Concise replies unless explicitly asked for verbosity.
