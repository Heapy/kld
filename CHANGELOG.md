# KLD 0.1.0

Release candidate for the first public version. No migration steps are required.

## Included

- KLD is written in Kotlin and links its own CLI into a standalone JAR.
- Link JVM libraries against the exact Kotlin stdlib selected by the build. Follow inherited facade methods, copy reachable static implementations once per signature and isolate helpers from other libraries.
- Build a Java-facing artifact from Gradle JVM and KMP projects. With Maven Publish, the standalone artifact has separate coordinates and a dependency-free POM.
- Run the Maven link goal during packaging or use the standalone command line to analyze, link and verify JARs.
- Audit with warning mode during adoption. Explicit linking and publication always require successful verification.
- Check class references, generic signatures, annotations, service descriptors and bytecode before replacing output. Preserve ordinary resources and include attribution with relocated Kotlin code.

## Requirements and limits

Run KLD on JDK 25. The tested JVM stdlib versions range from 1.9.0 through 2.5.0. See the [version matrix](https://heapy.github.io/kld/guide.html#compatibility).

Use a plain JVM JAR with Java-compatible types. Dynamic loading, signed and modular archives, Kotlin reflection, escaping Kotlin runtime types and third-party dependency bundling are outside this release. KMP support applies to the JVM target.

## Files

- `kld-0.1.0.jar` runs directly with `java -jar`.
- `kld-0.1.0.zip` contains launchers and the standalone JAR.
- `kld-0.1.0-repository.zip` contains an unpackable Maven repository including the Gradle marker, plugins, CLI and core.
- `SHA256SUMS` covers the three distributions.
