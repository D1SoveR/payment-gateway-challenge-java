# Instructions for candidates

This is the Java version of the Payment Gateway challenge. If you haven't already read this [README.md](https://github.com/cko-recruitment/) on the details of this exercise, please do so now.

## Requirements
- JDK 17
- Docker/Podman

## Commands

* Built using Gradle, use `./gradlew assemble` to compile the project.
* Full test suite can be run with `./gradlew test`.
  * If only unit tests need to be run, use `./gradlew test -Punit`.
  * If only end-to-end acceptance tests need to be run, use `./gradlew test -Pe2e`.

* For manual runs of the application, start the bank mock first, then run `./gradlew bootRun`.
* The bank mock is started using following command: `podman compose up -d`.  
  If there is no `podman` command present, use `docker compose up -d` instead.  
  For teardown, run `podman compose down` (or if unavailable, `docker compose down`).

* To build a full JAR of the application, `./gradlew bootJar` can be used;  
  the result of the build will be present in the `build/libs/` subdirectory.
* To build an OCI image, have a working Docker/Podman installation, then run `./gradlew bootBuildImage`;  
  for uploading to image repository, Docker/Podman should be configured on host with required credentials.

## Outputs

* Build JAR files can be found at `build/libs/*.jar` after running `./gradlew bootRun`
* Docker/Podman images should be present in the local storage after running `./gradlew bootBuildImage`
* Test results can be found at `build/test-results/test/TEST-*.xml`; they are in standard JUnit XML format
  * Human-readable test report can be found at `build/reports/tests/test/index.html`
* Code coverage report can be found at `build/reports/jacoco/test/jacocoTestReport.xml`; in JaCoCo XML format
  * Human-readable coverage report can be found at `build/reports/jacoco/test/html/index.html`

## Notes for reviewer

* When does the card expire?  
  I don't know how the expiry dates translate to local timezones; there may be an industry standard
  for how this is handled, and how many days before the end of the reported month we allow - this
  is the kind of information I'd seek from more in-the-field members of the team. The current
  implementation just naively uses UTC calendar.
* No auth/authorisation?  
  For a project like that, I imagine that kind of security is on a different layer - like an auth
  proxy that doesn't let the request reach the gateway if not validated, and is running a lot more
  complex system than I would come up with; hence not implementing it myself.  
  Same reason I haven't done OPTIONS and allowed for CORS, this is an access/security thing and
  doesn't feel like it should be in scope of this project directly.
* No CI/CD pipeline?  
  I don't know what's actively used at Checkout, so I'm not sure what pipeline would be right to build,
  but I've made sure the key commands and information that would be used by the pipeline (how to build,
  how to test, how to fail on too-low coverage, where to find relevant build artifacts) is listed in
  the ReadMe.
* Possible sensitive info leaks?  
  Effort has been in place to make sure the card number and CVV do not leak in any way; they're not
  stored, explicit logging of them is not done anywhere. I have found that the Spring Boot's own
  logger may print out the POST payload when set to DEBUG; in that case I'd combine locking the logger
  level for that part of the code to INFO, and see about input sanitisation on the telemetry collector
  level, which would be outside the scope of this application - I assume Checkout already has means
  of scrubbing the telemetry like that.