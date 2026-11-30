package gov.nj.dol;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.util.Random;

import org.apache.parquet.bytes.BytesInput;
import org.apache.parquet.hadoop.metadata.CompressionCodecName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Direct coverage of the codec replacement. Deliberately free of Hadoop and of parquet's writer, so
 * these run inside the native image too, where the pure-Java Snappy path (which reaches for
 * sun.misc.Unsafe) is most likely to misbehave.
 */
class PureJavaCodecFactoryTest {

    private final PureJavaCodecFactory factory = new PureJavaCodecFactory();

    /** Compressible but not trivially so, mimicking column data rather than a run of zeroes. */
    private static byte[] sampleData() {
        final var random = new Random(20260902L);
        final var data = new byte[64 * 1024];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) (i % 96 == 0 ? random.nextInt(256) : 'a' + (i % 13));
        }
        return data;
    }

    @ParameterizedTest
    @EnumSource(value = CompressionCodecName.class, names = {"UNCOMPRESSED", "SNAPPY", "GZIP"})
    void roundTripsThroughBytesInput(CompressionCodecName codec) throws Exception {
        final var original = sampleData();

        final var compressor = factory.getCompressor(codec);
        final var compressed = BytesInput.copy(compressor.compress(BytesInput.from(original)));

        final var restored = factory.getDecompressor(codec)
                .decompress(compressed, original.length)
                .toByteArray();

        assertArrayEquals(original, restored, codec + " did not round-trip");
    }

    @ParameterizedTest
    @EnumSource(value = CompressionCodecName.class, names = {"UNCOMPRESSED", "SNAPPY", "GZIP"})
    void roundTripsThroughByteBuffers(CompressionCodecName codec) throws Exception {
        final var original = sampleData();

        final var compressedBytes = BytesInput
                .copy(factory.getCompressor(codec).compress(BytesInput.from(original)))
                .toByteArray();

        final var output = ByteBuffer.allocate(original.length);
        factory.getDecompressor(codec)
                .decompress(ByteBuffer.wrap(compressedBytes), compressedBytes.length, output, original.length);

        assertArrayEquals(original, output.array(), codec + " did not round-trip via ByteBuffer");
    }

    @Test
    void snappyActuallyCompresses() throws Exception {
        final var original = sampleData();
        final var compressed = factory.getCompressor(CompressionCodecName.SNAPPY)
                .compress(BytesInput.from(original));

        assertTrue(compressed.size() < original.length,
                "expected snappy to shrink the data, got " + compressed.size() + " from " + original.length);
    }

    @Test
    void rejectsCodecsItCannotHonour() {
        // Silently writing LZ4 as something else would produce files readers cannot decode.
        assertThrows(UnsupportedOperationException.class,
                () -> factory.getCompressor(CompressionCodecName.LZ4_RAW));
        assertThrows(UnsupportedOperationException.class,
                () -> factory.getDecompressor(CompressionCodecName.ZSTD));
    }
}
