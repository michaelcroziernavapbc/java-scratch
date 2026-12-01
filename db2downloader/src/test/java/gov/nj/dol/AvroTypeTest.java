package gov.nj.dol;

import org.apache.avro.Schema;
import org.junit.jupiter.api.Test;

import java.sql.Types;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AvroTypeTest {

    private static Schema.Type typeOf(int sqlType, int precision, int scale) {
        return DB2Downloader.getAvroType(sqlType, precision, scale).getType();
    }

    @Test
    void wholeNumberDecimalsBecomeIntegers() {
        assertEquals(Schema.Type.INT, typeOf(Types.DECIMAL, 9, 0));
        assertEquals(Schema.Type.LONG, typeOf(Types.DECIMAL, 10, 0));
        assertEquals(Schema.Type.LONG, typeOf(Types.NUMERIC, 18, 0));
        assertEquals(Schema.Type.DOUBLE, typeOf(Types.DECIMAL, 19, 0));
    }

    @Test
    void fractionalDecimalsStayDouble() {
        assertEquals(Schema.Type.DOUBLE, typeOf(Types.DECIMAL, 9, 2));
        assertEquals(Schema.Type.DOUBLE, typeOf(Types.DOUBLE, 0, 0));
    }
}
