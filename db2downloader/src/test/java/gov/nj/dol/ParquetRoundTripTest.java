package gov.nj.dol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Path;

import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.apache.parquet.avro.AvroParquetReader;
import org.apache.parquet.io.LocalInputFile;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Proves that dropping Hadoop and swapping in {@link PureJavaCodecFactory} still produces bytes a
 * standard Parquet reader decodes correctly -- the thing a "did it write a file" check cannot tell
 * you. Tagged because parquet's reader drags in Hadoop, so this runs only under the roundTripTest
 * task and never inside a native image.
 */
@Tag("needs-hadoop")
class ParquetRoundTripTest {

    @Test
    void readsBackEveryValueItWrote(@TempDir Path dir) throws Exception {
        final var out = dir.resolve("roundtrip.parquet");
        ParquetTestSupport.writeSampleFile(out);

        try (var reader = AvroParquetReader.<GenericRecord>builder(new LocalInputFile(out))
                .withDataModel(GenericData.get())
                .build()) {
            for (int i = 0; i < ParquetTestSupport.ROWS; i++) {
                final var record = reader.read();
                assertEquals(i, record.get("ID"), "ID at row " + i);
                assertEquals(ParquetTestSupport.expectedName(i),
                        record.get("NAME") == null ? null : record.get("NAME").toString(),
                        "NAME at row " + i);
                assertEquals(ParquetTestSupport.expectedAmount(i), record.get("AMOUNT"), "AMOUNT at row " + i);
            }
            assertNull(reader.read(), "expected exactly " + ParquetTestSupport.ROWS + " rows");
        }
    }
}
