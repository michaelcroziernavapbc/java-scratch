package gov.nj.dol;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public final class DB2Connection {

    private DB2Connection() {
    }

    public static Connection open(String url, String username, String password) throws SQLException {
        try {
            Class.forName("com.ibm.db2.jcc.DB2Driver");
        } catch (ClassNotFoundException e) {
            throw new SQLException("DB2 JDBC Driver not found", e);
        }
        return DriverManager.getConnection(url, username, password);
    }
}
