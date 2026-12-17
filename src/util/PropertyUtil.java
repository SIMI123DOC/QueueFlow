package util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

public final class PropertyUtil {

    private static final String CONFIG_PROPERTY = "queueflow.db.config";
    private static final String DEFAULT_CONFIG_FILE = "db.properties";

    private PropertyUtil() {
    }

    public static String getPropertyString() {
        Properties properties = loadProperties();
        String hostname = requiredProperty(properties, "hostname");
        String database = requiredProperty(properties, "database");
        int port;
        try {
            port = Integer.parseInt(requiredProperty(properties, "port"));
        } catch (NumberFormatException e) {
            throw new IllegalStateException(
                    "Database port must be a number.", e);
        }
        if (port < 1 || port > 65535) {
            throw new IllegalStateException(
                    "Database port must be between 1 and 65535.");
        }
        return "jdbc:mysql://" + hostname + ":" + port + "/" + database
                + "?serverTimezone=UTC";
    }

    public static String getProperty(String name) {
        return requiredProperty(loadProperties(), name);
    }

    private static Properties loadProperties() {
        String configuredPath = System.getProperty(
                CONFIG_PROPERTY, DEFAULT_CONFIG_FILE);
        Path path = Paths.get(configuredPath);
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(path)) {
            properties.load(input);
        } catch (IOException e) {
            throw new IllegalStateException(
                    "Could not read database settings from " + path
                            + ". Copy db.properties.example to db.properties "
                            + "and configure it.",
                    e);
        }
        return properties;
    }

    private static String requiredProperty(
            Properties properties, String name) {
        String value = properties.getProperty(name);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalStateException(
                    "Database setting '" + name + "' is missing or empty.");
        }
        return value.trim();
    }
}
