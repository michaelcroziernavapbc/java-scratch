package gov.nj.dol;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.apache.avro.Schema;
import org.apache.parquet.io.LocalOutputFile;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.apache.parquet.conf.PlainParquetConfiguration;
import org.apache.parquet.avro.AvroParquetWriter;
import org.apache.parquet.hadoop.ParquetWriter;
import org.apache.parquet.hadoop.metadata.CompressionCodecName;

import java.sql.ResultSetMetaData;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/*
SELECT * FROM OTDUIMP.UIMT_SG01_CLAIMANT WHERE SG01_DTE_CLAIM_UIB >= (current date - 5 YEAR)
SELECT * FROM OTDUIMP.UIMT_SG02_PAYMENT WHERE SG02_DTE_CLAIM_UIB >= (current date - 5 YEAR)
SELECT * FROM OTDUIMP.UIMT_SG03_EMPLOYER WHERE SG03_DTE_CLAIM_UIB >= (current date - 5 YEAR)
SELECT * FROM OTDUIMP.UIMT_SG05_EXTENSION WHERE SG05_DTE_CLAIM_UIB >= (current date - 5 YEAR)
SELECT * FROM OTDUIMP.UIMT_SG07_MONETARY_HISTORY WHERE SG07_DTE_CLAIM_UIB >= (current date - 5 YEAR)
SELECT * FROM OTDUIMP.UIMT_SG10_REAS_ADDL WHERE SG10_DTE_CLAIM_UIB >= (current date - 5 YEAR)
SELECT * FROM OTDUIMP.UIMT_SG11_NONMON WHERE SG11_DTE_CLAIM_UIB >= (current date - 5 YEAR)
SELECT * FROM OTDUIMP.UIMT_SG15_DEPENDENCY WHERE SG15_DTE_CLAIM_UIB >= (current date - 5 YEAR)
SELECT * FROM OTDUIMP.UIMT_SG16_REMARKS WHERE SG16_DTE_CLAIM_UIB >= (current date - 5 YEAR)
SELECT * FROM OTDUIMP.UIMT_SG04_EMP_CHARGE WHERE SG04_DTE_CLAIM_UIB >= (current date - 5 YEAR)
SELECT * FROM OTDUIMP.UIMT_SG17_26B_FORM WHERE SG17_DTE_CLAIM_UIB >= (current date - 5 YEAR)
SELECT * FROM OTDUIMP.UIMT_SG18_26B_ROUTING WHERE SG18_DTE_CLAIM_UIB >= (current date - 5 YEAR)
SELECT * FROM OTDUIMP.UIMT_SG19_EMP_289D WHERE SG19_DTE_CLAIM_UIB >= (current date - 5 YEAR)

20m
 */

public class DB2Downloader {

    private final String url;
    private final String dbUsername;
    private final String password;
    private final int batchSize;
    private final int monthsBack;
    private final LocalDate endDate; // may be null
    private final List<String> segments; // empty means all of them
    private final LocalDate snapshotDate;
    private final String s3Prefix;
    private final List<SegmentInfo> segmentsAndQueries = List.of(
            new SegmentInfo("SG01", "UIMT_SG01_CLAIMANT", DateFilter.DTE_CLAIM_UIB),
            new SegmentInfo("SG02", "UIMT_SG02_PAYMENT", DateFilter.DTE_CLAIM_UIB),
            new SegmentInfo("SG03", "UIMT_SG03_EMPLOYER", DateFilter.DTE_CLAIM_UIB),
            new SegmentInfo("SG04", "UIMT_SG04_EMP_CHARGE", DateFilter.DTE_CLAIM_UIB),
            new SegmentInfo("SG05", "UIMT_SG05_EXTENSION", DateFilter.DTE_CLAIM_UIB),
            new SegmentInfo("SG07", "UIMT_SG07_MONETARY_HISTORY", DateFilter.DTE_CLAIM_UIB),
            new SegmentInfo("SG10", "UIMT_SG10_REAS_ADDL", DateFilter.DTE_CLAIM_UIB),
            new SegmentInfo("SG11", "UIMT_SG11_NONMON", DateFilter.DTE_CLAIM_UIB),
            new SegmentInfo("SG15", "UIMT_SG15_DEPENDENCY", DateFilter.DTE_CLAIM_UIB),
            new SegmentInfo("SG16", "UIMT_SG16_REMARKS", DateFilter.DTE_CLAIM_UIB),
            new SegmentInfo("SG17", "UIMT_SG17_26B_FORM", DateFilter.DTE_CLAIM_UIB),
            new SegmentInfo("SG18", "UIMT_SG18_26B_ROUTING", DateFilter.DTE_CLAIM_UIB),
            new SegmentInfo("SG19", "UIMT_SG19_EMP_289D", DateFilter.DTE_CLAIM_UIB),
            new SegmentInfo("SG08", "UIMT_SG08_REFUND", DateFilter.DATE_CLAIM),
            new SegmentInfo("SG09", "UIMT_SG09_REFUND_PAYMENT", DateFilter.DATE_CLAIM),
            new SegmentInfo("SG14", "UIMT_SG14_COD", DateFilter.DATE_CLAIM)
    );


    public DB2Downloader(String db2Uri, String db2Username, String db2Password, int batchSize, int monthsBack,
                         LocalDate endDate, List<String> segments, LocalDate snapshotDate, String s3Prefix) {
        this.url = db2Uri;
        this.dbUsername = db2Username;
        this.password = db2Password;
        this.batchSize = batchSize;
        this.monthsBack = monthsBack;
        this.endDate = endDate;
        this.segments = segments;
        this.snapshotDate = snapshotDate;
        this.s3Prefix = s3Prefix;
    }

    private final LocalDate today = LocalDate.now();

    public void downloadAllSegments() throws SQLException, IOException {
        try (final var connection = DB2Connection.open(url, dbUsername, password)) {
            downloadSegments(connection);
        }
    }

    private void downloadSegments(Connection connection) throws SQLException, IOException {
        for (var segmentInfo : selectedSegments()) {
            long startTime = System.nanoTime();

            String query = formatQueryForSegment(segmentInfo);
            String outputPath = formatOutputPathForSegment(segmentInfo);
            Path path = Path.of(outputPath).getParent();
            if (path != null) {
                Files.createDirectories(path);
            }
            downloadQueryResults(connection, query, outputPath);

            long endTime = System.nanoTime();
            System.out.println("Time taken for segment " + segmentInfo.segmentName + ": " + (endTime - startTime) / 1_000_000 + " ms");
        }
    }

    // No segments given means all of them.
    private List<SegmentInfo> selectedSegments() {
        if (segments.isEmpty()) {
            return segmentsAndQueries;
        }
        final var known = segmentsAndQueries.stream().map(SegmentInfo::segmentName).toList();
        final var unknown = segments.stream().filter(s -> !known.contains(s)).toList();
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException("Unknown segments " + unknown + "; expected some of " + known);
        }
        return segmentsAndQueries.stream().filter(s -> segments.contains(s.segmentName())).toList();
    }

    private String formatOutputPathForSegment(SegmentInfo segmentInfo) {
        return "output/%s/%s-%s.parquet".formatted(snapshotDate, segmentInfo.segmentName, snapshotDate);
    }

    private String formatQueryForSegment(SegmentInfo segmentInfo) {
        return switch (segmentInfo.dateFilter) {
            case DTE_CLAIM_UIB ->
                    "SELECT * FROM OTDUIMP.%s WHERE %s WITH UR".formatted(segmentInfo.tableName, dateRangeCondition(segmentInfo.segmentName + "_DTE_CLAIM_UIB"));
            case DATE_CLAIM ->
                    "SELECT * FROM OTDUIMP.%s WHERE %s WITH UR".formatted(segmentInfo.tableName, dateRangeCondition(segmentInfo.segmentName + "_DATE_CLAIM"));
        };
    }

    // Literal dates rather than (current date - N MONTH); the DB2 team prefers it.
    // Without an endDate the window runs from today - monthsBack with no upper bound;
    // with one it runs from endDate - monthsBack through endDate, inclusive.
    private String dateRangeCondition(String column) {
        if (endDate == null) {
            return "%s >= '%s'".formatted(column, today.minusMonths(monthsBack));
        }
        final var sinceDate = endDate.minusMonths(monthsBack);
        return "%s >= '%s' AND %s <= '%s'".formatted(column, sinceDate, column, endDate);
    }

    public void downloadQueryResults(Connection connection, String query, String outputPath) throws SQLException, IOException {
        System.out.println(query);
        System.out.println(outputPath);
        try (final var resultSet = executeQuery(connection, query)) {
            writeResultSetToParquet(resultSet, outputPath);
        }
    }

    private void writeResultSetToParquet(ResultSet resultSet, String outputPath) throws IOException, SQLException {
        final var metaData = resultSet.getMetaData();
        final var avroSchema = createAvroSchema(metaData);
        final var outputFile = new LocalOutputFile(Path.of(outputPath));

        try (ParquetWriter<GenericRecord> writer = buildParquetWriter(outputFile, avroSchema)) {
            while (resultSet.next()) {
                final var record = new GenericData.Record(avroSchema);
                for (int i = 1; i <= metaData.getColumnCount(); i++) {
                    record.put(metaData.getColumnName(i), resultSet.getObject(i));
                }
                writer.write(record);
            }
        }
    }

    private ParquetWriter<GenericRecord> buildParquetWriter(LocalOutputFile outputFile, Schema avroSchema) throws IOException {
        final var conf = new PlainParquetConfiguration();
        return AvroParquetWriter
                .<GenericRecord>builder(outputFile)
                .withSchema(avroSchema)
                .withConf(conf)
                // Without an explicit model, AvroWriteSupport resolves one via Hadoop's ReflectionUtils.
                .withDataModel(GenericData.get())
                .withCodecFactory(new PureJavaCodecFactory())
                .withCompressionCodec(CompressionCodecName.SNAPPY)
                .withRowGroupRowCountLimit(batchSize)
                .build();
    }

    public ResultSet executeQuery(Connection connection, String query) throws SQLException {
        final var statement = connection.prepareStatement(query);
        statement.setFetchSize(batchSize);
        return statement.executeQuery();
    }

    private Schema createAvroSchema(ResultSetMetaData metaData) throws SQLException {
        final List<Schema.Field> fields = new ArrayList<>();
        for (int ii = 1; ii <= metaData.getColumnCount(); ii++) {
            String columnName = metaData.getColumnName(ii);
            Schema fieldSchema = getAvroType(metaData.getColumnType(ii), metaData.getPrecision(ii), metaData.getScale(ii));
            fields.add(new Schema.Field(columnName, Schema.createUnion(Schema.create(Schema.Type.NULL), fieldSchema), null, Schema.Field.NULL_DEFAULT_VALUE));
        }
        return Schema.createRecord("QueryResult", null, null, false, fields);
    }

    // precision = total digits, scale = digits after the decimal point. A DECIMAL(p,0) is a whole number:
    // up to 9 digits always fits an int, up to 18 a long. Wider ones stay double, as before.
    static Schema getAvroType(int sqlType, int precision, int scale) {
        return switch (sqlType) {
            case java.sql.Types.INTEGER, java.sql.Types.SMALLINT -> Schema.create(Schema.Type.INT);
            case java.sql.Types.BIGINT -> Schema.create(Schema.Type.LONG);
            case java.sql.Types.FLOAT, java.sql.Types.REAL -> Schema.create(Schema.Type.FLOAT);
            case java.sql.Types.NUMERIC, java.sql.Types.DECIMAL -> {
                if (scale == 0 && precision <= 9) {
                    yield Schema.create(Schema.Type.INT);
                }
                if (scale == 0 && precision <= 18) {
                    yield Schema.create(Schema.Type.LONG);
                }
                yield Schema.create(Schema.Type.DOUBLE);
            }
            case java.sql.Types.DOUBLE -> Schema.create(Schema.Type.DOUBLE);
            case java.sql.Types.BOOLEAN -> Schema.create(Schema.Type.BOOLEAN);
            default -> Schema.create(Schema.Type.STRING);
        };
    }

    // Which claim-date column limits the download.
    public enum DateFilter {DTE_CLAIM_UIB, DATE_CLAIM}

    public record SegmentInfo(String segmentName, String tableName, DateFilter dateFilter) {
    }
}