package gov.nj.dol;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Exercises the shipped write path with no Hadoop anywhere, which is the configuration the native
 * image runs in. Correctness of the contents is checked by ParquetRoundTripTest on the JVM; what
 * matters here is that writing completes and produces a structurally valid file.
 */
class ParquetWriteTest {

    private static final byte[] MAGIC = "PAR1".getBytes(StandardCharsets.US_ASCII);

    @Test
    void writesAStructurallyValidParquetFile(@TempDir Path dir) throws Exception {
        final var out = dir.resolve("write.parquet");

        ParquetTestSupport.writeSampleFile(out);

        final var bytes = Files.readAllBytes(out);
        assertTrue(bytes.length > MAGIC.length * 2, "file is too small to be a parquet file");

        // A parquet file is bracketed by the PAR1 magic; the trailing copy only lands if the footer
        // was written, which means the writer closed cleanly rather than dying mid-stream.
        assertArrayEquals(MAGIC, java.util.Arrays.copyOfRange(bytes, 0, 4), "missing leading PAR1 magic");
        assertArrayEquals(MAGIC, java.util.Arrays.copyOfRange(bytes, bytes.length - 4, bytes.length),
                "missing trailing PAR1 magic");
    }

    @Test
    void doesNotNeedHadoopOnTheClasspath() {
        // Guards against Hadoop creeping back into the non-round-trip test classpath, which would
        // make ParquetWriteTest stop proving what it claims to prove.
        assertTrue(classMissing("org.apache.hadoop.conf.Configuration"),
                "Hadoop is on this test's classpath; it no longer proves the write path is Hadoop-free");
    }

    private static boolean classMissing(String name) {
        try {
            Class.forName(name);
            return false;
        } catch (ClassNotFoundException expected) {
            return true;
        }
    }
}
