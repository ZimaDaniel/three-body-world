package cz.labros.threebody;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/** Build identity generated from the single Gradle properties source. */
public final class BuildInfo {
    private static final Properties BUILD_PROPERTIES = loadProperties();

    public static final String BUILD_ID =
            BUILD_PROPERTIES.getProperty("build_id", "development");

    private BuildInfo() {
    }

    private static Properties loadProperties() {
        Properties properties = new Properties();
        try (InputStream input = BuildInfo.class.getResourceAsStream(
                "/threebodyworld-build.properties")) {
            if (input != null) {
                properties.load(input);
            }
        } catch (IOException ignored) {
            // Development fallback values are supplied by the public fields.
        }
        return properties;
    }
}
