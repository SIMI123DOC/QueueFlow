import util.PropertyUtil;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class Sprint4PropertyUtilTest {

    public static void main(String[] args) throws Exception {
        Path config = Files.createTempFile("queueflow-db", ".properties");
        String previousConfig = System.getProperty("queueflow.db.config");
        try {
            Files.write(config, (
                    "hostname=db.example.test\n"
                            + "port=3307\n"
                            + "database=QueueFlowTest\n"
                            + "username=test-user\n"
                            + "password=test-password\n")
                    .getBytes(StandardCharsets.ISO_8859_1));
            System.setProperty("queueflow.db.config", config.toString());

            check("jdbc:mysql://db.example.test:3307/QueueFlowTest"
                            .concat("?serverTimezone=UTC")
                            .equals(PropertyUtil.getPropertyString()),
                    "Connection URL should use the configured host, port, and database.");
            check("test-user".equals(PropertyUtil.getProperty("username")),
                    "Credentials should be loaded from the settings file.");
            System.out.println("Sprint 4 property checks passed.");
        } finally {
            if (previousConfig == null) {
                System.clearProperty("queueflow.db.config");
            } else {
                System.setProperty("queueflow.db.config", previousConfig);
            }
            Files.deleteIfExists(config);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
