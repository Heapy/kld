# Release checklist

1. Start from a clean checkout of the intended commit. Set JDK 25 as the default. Install Maven 3.9, Python 3.10+ and JDKs 8, 11, 17, 21 and 25. Set `JAVA_8_HOME`, `JAVA_11_HOME`, `JAVA_17_HOME`, `JAVA_21_HOME` and `JAVA_25_HOME`. The harness also reads GitHub runner JDK paths and SDKMAN Liberica installations.
2. Check the version in `gradle.properties`, plugin fixtures, website and changelog. When adding a Kotlin release, test the actual binary, extend the version gate deliberately and rerun the previous versions.
3. Run `./scripts/check.sh`. This cleans local build outputs, runs JUnit and TestKit, stages Maven publications, verifies the CLI can reproduce itself, checks JVM and KMP plugins, executes Java clients on compatible JDKs, exercises Maven, builds the website example and writes `build/release`.
4. In `build/release`, run `shasum -a 256 -c SHA256SUMS` on macOS or `sha256sum -c SHA256SUMS` on Linux. Unpack the launcher and repository archives in fresh directories. Check the CLI version, plugin marker, POM, sources and Javadoc. Verify the Pages links and the CI run for the same commit.
5. For an approved GitHub release, tag that commit with the matching `v` version, attach all four files listed in the changelog and review the release notes before making it public. Update installation instructions to point to the available assets.

The build never publishes to an external package registry. The repository ZIP can be unpacked to any directory and used as a file repository. Maven Central and the Gradle Plugin Portal require separate publisher verification, signing and upload configuration. Do not advertise those installation paths before they work in a fresh consumer.
