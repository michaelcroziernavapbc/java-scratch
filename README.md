## Michael's Tiny Java Experiments

### db2downloader

A crude JDBC client downloads the `OTDUIMP.UIMT_SGxx_*` segment tables from DB2 and streams each one to a
parquet file, with configurable row group chunkery.

Setup:
- create or link to a directory with the DB2 JDBC driver, at db2downloader/jdbc_drivers
- `gradle db2downloader:installDist`
- put the DB2 password in an environment variable and run one of the wrapper scripts:

```
export DB2_PASSWORD=...
db2downloader/check_db2 --db2-uri "jdbc:db2://hostname:446/databasename:useJDBC4ColumnNameAndLabelSemantics=NO;" \
  --db2-username USER --db2-password-env DB2_PASSWORD \
  --s3-bucket-prefix s3://bucket/prefix/ --last-snapshot-date 2026-11-29
db2downloader/download  --db2-uri "jdbc:db2://..." --db2-username USER --db2-password-env DB2_PASSWORD \
  --months-back 6 --snapshot-date 2026-12-01 --s3-bucket-prefix s3://bucket/prefix/ --segments SG01,SG02
```

The password comes from exactly one of:

- `--db2-password-env VAR`: the value of environment variable `VAR`.
- `--db2-secrets-manager-key ID`: the whole string value of that AWS Secrets Manager secret (name or ARN).
  Region and credentials come from the default AWS chain (`AWS_REGION`, instance role, `~/.aws`, ...).

`check_db2` connects and runs a trivial query. `download` options:

- `--months-back N` (required) limits each table to claims dated on or after N months before today
  (or before `--end-date`).
- `--end-date YYYY-MM-DD` (optional) caps the window at that date, inclusive.
- `--segments` picks which tables to download, comma-separated; leave it out for all of them. Known
  segments: SG01, SG02, SG03, SG04, SG05, SG07, SG08, SG09, SG10, SG11, SG14, SG15, SG16, SG17, SG18, SG19.
- `--snapshot-date YYYY-MM-DD` (required) names the output directory and files.
- `--s3-bucket-prefix PREFIX` (required) is passed through to the downloader; nothing writes to S3 yet.
- `--batch-size N` (default 100000) is both the JDBC fetch size and the parquet row group size, in rows.

Each segment is written as a parquet file named `<segment>-<snapshot date>` under `output/<snapshot date>/`,
relative to the working directory.

#### Native binaries for Linux (x86-64 and ARM64)

```
./build-native.sh amd64     # Intel/AMD EC2
./build-native.sh arm64     # AWS Graviton
./build-native.sh           # host architecture
```

Finished binaries land in `dist/db2downloader-linux-<arch>`. No JVM on the target host — they need
only glibc and libz, and start in ~35ms.

(They are copied out of `build/native/nativeCompile/` because `nativeCompile` clears that directory
on every run, so building one architecture would otherwise delete the other's binary.)

GraalVM cannot cross-compile: a binary's architecture is whatever the build host is. So the build
runs inside a container of the target platform. Building for the host architecture takes about a
minute; the other one goes through QEMU emulation and took ~13 minutes on an M-series Mac. If that
becomes annoying, build each architecture on its own machine (or a matrix CI job) rather than
emulating.

The binaries are compiled with `-march=compatibility`, the lowest CPU baseline on both
architectures, so they run on any Graviton or Intel/AMD generation. This job is bound by network
and disk, not vector width; use `-PnativeMarch=x86-64-v3` if that ever stops being true.

`NATIVE_TEST=1 ./build-native.sh <arch>` compiles the test suite into a native image and runs it
there, which is the only way to catch reflection problems before they hit a real job.

Getting this to work meant getting Hadoop off the runtime classpath, which it turns out was never
really needed:

- Parquet 1.18 can write through `LocalOutputFile` + `PlainParquetConfiguration`, and `parquet-hadoop`
  declares Hadoop as *provided*. Hadoop was on the classpath only because `build.gradle` asked for it.
- Two things still reached for it. Parquet's `CodecFactory` cannot even load without hadoop-common
  (one of its private methods returns a Hadoop type, and HotSpot verifies a class as a unit), so
  `PureJavaCodecFactory` replaces it — which also swaps JNI Snappy for pure-Java aircompressor, so
  there is no bundled `.so` to unpack. And `AvroWriteSupport` resolves its data model via Hadoop's
  `ReflectionUtils` unless you pass `withDataModel(...)` explicitly.
- `checkNoHadoopAtRuntime` fails the build if Hadoop ever comes back, since the failure would
  otherwise show up an hour later inside `nativeCompile`.

That took the runtime dependency tree from ~370 lines to ~50.

Reflection config for the closed-source DB2 JCC driver lives in
`db2downloader/src/main/resources/META-INF/native-image/` — see the README there. It is a seed; for
anything it misses, run the tracing agent against a real job:

```
./gradlew -Pagent db2downloader:run --args="download --db2-uri jdbc:db2://... --db2-username USER --db2-password-env DB2_PASSWORD --months-back 1 --segments SG01"
./gradlew db2downloader:metadataCopy --task run --dir src/main/resources/META-INF/native-image
```

##### Verified so far

On both x86-64 and ARM64: config parsing, driver load, licensing, and T4 connection setup all work
in the native binary (confirmed by driving it at an unreachable host and getting a properly
formatted JCC `Connection refused` rather than a reflection error). The parquet write path is
covered by `nativeTest`.

What has *not* been exercised is a real DB2 result set end to end — the JDBC `ResultSet` -> Avro ->
parquet path may still hit reflection the agent needs to see, particularly around column types this
schema mapping does not cover. Run the agent once against a real job before trusting either binary.
