# Termux ARM64 Build Setup

Status: Verified on the current Termux environment
Scope: Local Android development and JVM unit tests

## 1. Verified Environment

- Host: Android / Termux
- Architecture: aarch64
- Java: OpenJDK 21
- Additional JDK: OpenJDK 17
- Maven: 3.10.2
- Gradle wrapper: 9.7.1
- Android Gradle Plugin: 9.3.2
- Android compile SDK: 37
- Android SDK: `$HOME/android-sdk`

The application has `foss` and `gms` debug unit-test variants.

## 2. Android SDK ARM64 Workaround

The SDK Build Tools binaries supplied for this environment may be
x86-64, while Termux runs on ARM64.

The verified local setup uses:

- Build Tools 36.0.0 `aidl` as a symlink to Build Tools 34.0.4 `aidl`
- Original Build Tools 36.0.0 binary preserved as
  `aidl.x86_64.backup`
- Termux-provided ARM64 `aapt2`, selected through
  `android.aapt2FromMavenOverride`

The AIDL version substitution is a compatibility workaround, not a
claim that Build Tools 34.0.4 and 36.0.0 are interchangeable.

Do not delete the original backup.

## 3. Maven Toolchain

The ngrok submodule requests JDK 11 through `toolchains.xml`.
This environment uses JDK 17 to compile Java sources configured for
Java 11 source and target compatibility.

The preparation script sets:

- `JAVA_HOME`
- `JAVA_11_HOME`
- `JAVA_17_HOME`

to the installed JDK 17 directory for the Maven commands.

## 4. ngrok Java Artifacts

Gradle requires these generated files:

- `vendor/ngrok-java/ngrok-java/target/ngrok-java-1.2.0-SNAPSHOT.jar`
- `vendor/ngrok-java/ngrok-java-native/target/ngrok-java-native-classes.jar`

The preparation script follows the repository Makefile's Java-only
steps:

1. Maven compile of `ngrok-java-native` with required modules.
2. Maven package of `ngrok-java`, skipping tests.
3. Package native module Java classes into its classes JAR.

It deliberately does not run Rust, Android NDK, or native `.so`
build steps.

Generated artifacts remain in Maven `target/` directories and should
not be committed as source files.

## 5. Commands

Prepare the local environment and required JARs:

```bash
./scripts/termux-arm64-prepare.sh
```

Run the SAF storage provider unit tests:

```bash
./scripts/termux-arm64-test.sh
```

Select the GMS variant:

```bash
TEST_VARIANT=gms ./scripts/termux-arm64-test.sh
```

Run a different test class:

```bash
TEST_CLASS=com.example.YourTest ./scripts/termux-arm64-test.sh
```

## 6. Central Gradle Entry Point

All Gradle invocations from Termux ARM64 helper scripts must use:

`./scripts/termux-arm64-gradle.sh`

The wrapper verifies the Termux ARM64 environment, checks the Termux
AAPT2 version and AArch64 ELF architecture, and passes the
`android.aapt2FromMavenOverride` property to the repository Gradle wrapper.

Pass Gradle tasks and options as ordinary arguments. The wrapper does not
run environment preparation; callers that require AIDL and ngrok setup
must invoke `termux-arm64-prepare.sh` separately.

Desktop workflows remain unchanged and continue to use `./gradlew` or
the existing Makefile targets. Do not use the Termux wrapper on desktop.

## 7. Build Logs and AAPT2 Diagnostics

The ARM64 test runner writes a persistent log for each invocation to:

`$HOME/.local/state/arcmcp/reports/`

The log includes preparation output, the Gradle command output, the
Gradle stack trace on failure, and the final exit code. The directory
can be overridden with `ARCMCP_LOG_DIR`.

A successful resource-merge task confirms that the task completed with
exit code 0. It does not, by itself, prove that every diagnostic message
in the log is harmless or absent.

In particular, investigate any occurrence of
`No package ID 7f found` in the complete log before classifying it.
Do not change resource identifiers, SDK versions, or AAPT2 binaries
solely on the basis of that message without inspecting its surrounding
log context.

## 8. Scope and Safety

- `local.properties` remains machine-local.
- SDK binaries and backups remain outside Git source control.
- Maven-generated JARs remain build outputs.
- No production Kotlin source is modified by these scripts.
- No Rust or Android NDK native build is started.
- Existing user modifications must be preserved.

## 9. Verification Status

Verified on the current device:

- Termux ARM64 AIDL executable runs.
- Termux ARM64 AAPT2 executable runs.
- Maven compiled 15 Java class files in `ngrok-java-native`.
- Both required ngrok JAR files were generated.
- Gradle reached KSP after passing the AIDL task.

Completed verification:

- `FileOperationProviderTest` FOSS: 73 tests, 0 failures, 0 errors, 0 skipped.
- `FileOperationProviderTest` GMS: 73 tests, 0 failures, 0 errors, 0 skipped.
- SAF append cancellation regression test passed in both variants.
- Total: 146 test executions across FOSS and GMS.
