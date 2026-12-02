# subscription-email-delivery

Small project of subscription email.

## Build

Use Java 25 with the Maven Wrapper at the repository root:

- Windows: `mvnw.cmd clean verify`
- macOS/Linux: `./mvnw clean verify`

The wrapper pins Apache Maven 3.10.2. The root POM pins Spring Boot 4.2.0 and centralizes dependency versions for the service modules. These are the latest stable releases listed by the authoritative project sources when this baseline was set:

- [Apache Maven downloads](https://maven.apache.org/download.cgi)
- [Spring Boot project](https://spring.io/projects/spring-boot)
