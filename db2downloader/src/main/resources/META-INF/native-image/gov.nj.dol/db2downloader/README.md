# native-image reachability metadata

Hand-written seed configuration, kept in GraalVM's *legacy* `reflect-config.json` /
`resource-config.json` format on purpose: GraalVM for JDK 21 does not understand the newer unified
`reachability-metadata.json`, while GraalVM 25 still reads the legacy files. If the toolchain ever
moves to 25, these can be merged into a single `reachability-metadata.json` and
`metadataRepository { enabled = true }` can be turned back on in `build.gradle`.

## What is here and why

- `com.ibm.db2.jcc.*` — the JCC driver is closed-source and resolves its driver, datasource and
  license classes by name at connect time.
- `META-INF/services/java.sql.Driver` — DriverManager's ServiceLoader lookup.
- `org.apache.parquet.column.values.bitpacking.*` — parquet's `Packer` enum resolves its
  bit-packing implementations with `Class.forName` and then reads their static `factory` field.
  Without these the writer throws `ExceptionInInitializerError` the moment it writes a definition
  level, i.e. on the very first row. `nativeTest` catches this; the JVM tests cannot.
- Resource bundles are registered in `resource-config.json`, and the JCC bundle packages are
  additionally marked `--initialize-at-build-time` in `build.gradle` — registering a bundle causes
  native-image to read it at build time, which counts as initializing the class then.

## This is a seed, not the whole picture

It covers the paths reached before and during connection setup. The authoritative configuration
comes from the tracing agent, run against a real DB2 job:

```
./gradlew -Pagent db2downloader:run --args="download --db2-uri jdbc:db2://... --db2-username USER --db2-password-env DB2_PASSWORD --months-back 1 --segments SG01"
./gradlew db2downloader:metadataCopy --task run --dir src/main/resources/META-INF/native-image
```

`metadataCopy` is configured to merge with what is already here rather than replace it.
