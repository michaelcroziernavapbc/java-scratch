package gov.nj.dol;

import java.sql.SQLException;
import java.time.LocalDate;

public class DB2StatusChecker {

    private final String db2Url;
    private final String db2Username;
    private final String db2Password;
    private final String s3Prefix;
    private final LocalDate lastSuccessfulDownloadDate;

    public DB2StatusChecker(String db2Url, String db2Username, String db2Password, String s3Prefix, LocalDate lastSuccessfulDownloadDate) {
        this.db2Url = db2Url;
        this.db2Username = db2Username;
        this.db2Password = db2Password;
        this.s3Prefix = s3Prefix;
        this.lastSuccessfulDownloadDate = lastSuccessfulDownloadDate;
    }

    public void checkDB2Data() throws SQLException {
        try (final var connection = DB2Connection.open(db2Url, db2Username, db2Password);
             final var statement = connection.createStatement();
             final var resultSet = statement.executeQuery("SELECT CURRENT TIMESTAMP FROM SYSIBM.SYSDUMMY1 WITH UR")) {
            resultSet.next();
            System.out.println("DB2 OK, server time " + resultSet.getTimestamp(1));
        }
    }
}
