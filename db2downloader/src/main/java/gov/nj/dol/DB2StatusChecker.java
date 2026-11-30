package gov.nj.dol;

import java.sql.SQLException;
import java.time.LocalDate;

// Confirms we can connect and run a trivial query; exits non-zero (via exception) otherwise.
// Will eventually compare data between S3 and DB2
public class DB2StatusChecker {

    private final String db2Url;
    private final String username;
    private final String password;
    private final String s3Prefix;
    private final LocalDate lastSuccessfulDownloadDate;

    public DB2StatusChecker(String db2Url, String username, String password, String s3Prefix, LocalDate lastSuccessfulDownloadDate) {
        this.db2Url = db2Url;
        this.username = username;
        this.password = password;
        this.s3Prefix = s3Prefix;
        this.lastSuccessfulDownloadDate = lastSuccessfulDownloadDate;
    }

    public void checkDB2Data() throws SQLException {
        try (final var connection = DB2Connection.open(db2Url, username, password);
             final var statement = connection.createStatement();
             final var resultSet = statement.executeQuery("SELECT CURRENT TIMESTAMP FROM SYSIBM.SYSDUMMY1 WITH UR")) {
            resultSet.next();
            System.out.println("DB2 OK, server time " + resultSet.getTimestamp(1));
        }
    }
}
