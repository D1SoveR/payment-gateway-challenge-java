# Instructions for candidates

This is the Java version of the Payment Gateway challenge. If you haven't already read this [README.md](https://github.com/cko-recruitment/) on the details of this exercise, please do so now.

## Requirements
- JDK 17
- Docker/Podman

## Commands

* Built using Gradle, use `./gradlew assemble` to compile the project (verifying)
* Full test suite can be run with `./gradlew test`
* If only unit tests need to be run, use `./gradlew test -Punit`
* If only end-to-end acceptance tests need to be run, use `./gradlew test -Pe2e`

* For manual runs of the application, start the bank mock first, then run `./gradlew bootRun`
* The bank mock is started using following command: `podman compose up -d`.  
  If there is no `podman` command present, use `docker compose up -d` instead.  
  For teardown, run `podman compose down` (or if unavailable, `docker compose down`).

## API Documentation
For documentation openAPI is included, and it can be found under the following url: **http://localhost:8090/swagger-ui/index.html**

**Feel free to change the structure of the solution, use a different library etc.**