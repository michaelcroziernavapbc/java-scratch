package gov.nj.dol;

import java.nio.file.Path;
import java.util.List;

import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.apache.parquet.avro.AvroParquetWriter;
import org.apache.parquet.conf.PlainParquetConfiguration;
import org.apache.parquet.hadoop.metadata.CompressionCodecName;
import org.apache.parquet.io.LocalOutputFile;

/** Shared fixture: writes a file using exactly the configuration DB2Downloader ships with. */
final class ParquetTestSupport {

    static final Schema SCHEMA = Schema.createRecord("QueryResult", null, null, false, List.of(
            field("ID", Schema.Type.INT),
            field("NAME", Schema.Type.STRING),
            field("AMOUNT", Schema.Type.DOUBLE)));

    static final int ROWS = 2_500;

    private ParquetTestSupport() {
    }

    private static Schema.Field field(String name, Schema.Type type) {
        final var nullable = Schema.createUnion(Schema.create(Schema.Type.NULL), Schema.create(type));
        return new Schema.Field(name, nullable, null, Schema.Field.NULL_DEFAULT_VALUE);
    }

    /** Every seventh NAME is null, so the nullable-union encoding gets exercised too. */
    static String expectedName(int row) {
        return row % 7 == 0 ? null : "row-" + row;
    }

    static double expectedAmount(int row) {
        return row * 1.5d;
    }

    /**
     * Mirrors DB2Downloader.buildParquetWriter. The row-group limit is deliberately far below ROWS so
     * several row groups are emitted and the codec is used repeatedly rather than once.
     */
    static void writeSampleFile(Path out) throws Exception {
        try (var writer = AvroParquetWriter.<GenericRecord>builder(new LocalOutputFile(out))
                .withSchema(SCHEMA)
                .withConf(new PlainParquetConfiguration())
                .withDataModel(GenericData.get())
                .withCodecFactory(new PureJavaCodecFactory())
                .withCompressionCodec(CompressionCodecName.SNAPPY)
                .withRowGroupRowCountLimit(500)
                .build()) {
            for (int i = 0; i < ROWS; i++) {
                final var record = new GenericData.Record(SCHEMA);
                record.put("ID", i);
                record.put("NAME", expectedName(i));
                record.put("AMOUNT", expectedAmount(i));
                writer.write(record);
            }
        }
    }
}
