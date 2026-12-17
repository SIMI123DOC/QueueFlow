package util;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public final class DBConnection {

    public static volatile Connection connection;

    private DBConnection() {
    }

    public static synchronized Connection getConnection()
            throws SQLException {
        if (connection == null || connection.isClosed()) {
            try {
                connection = DriverManager.getConnection(
                        PropertyUtil.getPropertyString(),
                        PropertyUtil.getProperty("username"),
                        PropertyUtil.getProperty("password"));
            } catch (IllegalStateException e) {
                throw new SQLException(
                        "Database connection settings are invalid.", e);
            }
        }
        return connection;
    }

    public static synchronized void closeConnection() throws SQLException {
        if (connection != null && !connection.isClosed()) {
            connection.close();
        }
        connection = null;
    }
}
