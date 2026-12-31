# Source and dependency inventory

## Application

Toast's original code uses the [MIT License](../LICENSE). The APK includes
[a copy](../app/src/main/assets/licenses/Toast-MIT.txt) and the
[third-party notices](../app/src/main/assets/licenses/NOTICE.txt).

The [Gradle version catalog](../gradle/libs.versions.toml) records dependency
versions. The [verification metadata](../gradle/verification-metadata.xml)
contains the checksums Gradle uses for dependency verification. The
[Gradle wrapper properties](../gradle/wrapper/gradle-wrapper.properties)
also pin the Gradle distribution checksum.

## Runtime components

The [dependency inventory](licenses/runtime-dependencies.tsv) records 122
coordinates from a debug runtime classpath, their license declarations and
available artifact hashes. The inventory includes Compose developer tooling
and dependency constraints. A release APK can contain a smaller set after
optimization. To inspect the current release dependency graph, run

```sh
./gradlew :app:dependencies --configuration releaseRuntimeClasspath
```

The [Apache 2.0 license](../app/src/main/assets/licenses/Apache-2.0.txt)
accompanies the runtime components identified in the notices. See the
[artwork register](assets.md) for the Material icon sources, licenses and
checksums. The [Layercake sources](layercake-source/README.md) accompany the
generated shaders.

## Test dependencies

JUnit 4.13.2 uses the [Eclipse Public License 1.0](licenses/JUnit-EPL-1.0.txt).
Hamcrest Core 1.3 uses the [BSD 3-clause license](licenses/Hamcrest-BSD.txt).
The test APK includes the JUnit notice and an explicit
[Hamcrest license](../app/src/androidTest/assets/licenses/Hamcrest-BSD.txt).
Source archives are available for
[JUnit 4.13.2](https://repo.maven.apache.org/maven2/junit/junit/4.13.2/junit-4.13.2-sources.jar)
and [Hamcrest Core 1.3](https://repo.maven.apache.org/maven2/org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3-sources.jar).
