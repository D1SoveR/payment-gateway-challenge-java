## Workflow

1. Remove prior implementation and test content; remove anything under the `src/` directory.
2. Begin by initialising bare Spring Boot project; no functionality implemented, just enough to compile and launch the application (even if it immediately quits).
3. Following this, launch the subagent #1 to implement HTTP functionality; give it following instructions verbatim:  
   ```
   Take the existing bare Spring Boot application and implement HTTP request functionality.
   The request handling should go through a single route - reply to every request with the HTTP code `418 I'm a teapot`, and a plain-text content that lists the requested path, HTTP method, and all headers.
   ```
4. Launch subagent #2 to implement a single end-to-end test that checks the behaviour of the HTTP handler build by subagent #1.
5. Once both subagents have finished, verify their work by launching the Spring Boot app and executing the single HTTP request against it using curl for an arbitrary path, followed by running the tests to ensure the single end-to-end test is successful.
