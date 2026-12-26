# KLD

KLD is a static linker for Kotlin/JVM libraries. It gives Java callers a standalone JAR with the standard library methods your code needs. Your original Kotlin artifact stays intact.

Even `fun total(values: IntArray) = values.sum()` calls into Kotlin twice. [Follow both calls through the linker](https://heapy.github.io/kld/#example) and compare the same Java client on three classpaths.

[Website](https://heapy.github.io/kld/) · [Guide](https://heapy.github.io/kld/guide.html) · [Compatibility](https://heapy.github.io/kld/guide.html#compatibility) · [Release notes](CHANGELOG.md)

## Try it from source

Use JDK 25. Version 0.1.0 is in preparation. This example resolves the plugin from a local staging repository.

```sh
git clone https://github.com/Heapy/kld.git
cd kld
./gradlew :kld-cli:standaloneCli publishAllPublicationsToStagingRepository
./gradlew -p tests/gradle :jvm:kldLink :kmp:kldLink
java -jar kld-cli/build/libs/kld-0.1.0.jar verify \
  tests/gradle/jvm/build/libs/jvm-standalone-1.0.jar
```

The [JVM example](tests/gradle/jvm) includes data classes, default constructors, collection operations, numeric parsing and resource handling. The [multiplatform example](tests/gradle/kmp) links the shared and JVM code while retaining the original Kotlin publications.

## Choose an integration

| Tool | Entry point | Output |
| --- | --- | --- |
| [Gradle](https://heapy.github.io/kld/guide.html#gradle) | `io.heapy.kld` and `kldLink` | Separate `-standalone` JAR and optional Maven publication |
| [Maven](https://heapy.github.io/kld/guide.html#maven) | `io.heapy:kld-maven-plugin:0.1.0:link` | Standalone JAR during `package` |
| [CLI](https://heapy.github.io/kld/guide.html#cli) | `analyze`, `link`, `verify` | A report or a verified JAR |

## Adopt incrementally

Start with `./gradlew kldCheck -Pkld.mode=warn` to report the first unsupported dependency. Gradle `assemble` in warning mode builds only the normal JAR and runs a read-only audit. The default `error` mode, explicit `kldLink` and standalone publication require a successful link. See [warnings and errors](https://heapy.github.io/kld/guide.html#modes).

## Check the fit

KLD works best with Java-facing APIs and self-contained implementations. It supports a subset of Kotlin bytecode. The linker fails when a runtime type such as `Pair`, `Function1` or `Continuation` remains. It also rejects unresolved third-party references. The Java edition drops Kotlin metadata. Keep shipping the original artifact to Kotlin users.

The linker runs on JDK 25. Test the output on your target JVM, especially when using reflection or dynamic class loading. See [limits and verification](https://heapy.github.io/kld/guide.html#limits).

## Develop

KLD is written in Kotlin. The build runs the linker with stdlib on its classpath to produce the standalone CLI. The release checks run that CLI without stdlib, link the same input again and compare both JARs byte for byte. The Gradle and Maven plugins use the ordinary Kotlin build of the core.

```sh
./gradlew build                    # Unit tests and Gradle TestKit
./scripts/check.sh                 # Full release matrix and local bundles
```

The [release checklist](RELEASING.md) covers prerequisites and artifact verification. For stdlib changes, add a reproducer to the [Java consumer](tests/Client.java) and follow the [compatibility guide](https://heapy.github.io/kld/guide.html#internals).

[Apache License 2.0](LICENSE)
