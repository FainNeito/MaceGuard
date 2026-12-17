package com.lincoln.maceguard.website;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebsiteSigningKeyTest {
    private static final URI INGEST = URI.create("https://enthusia.info/api/community/ingest");
    private static final String FIXTURE_KEY = "k".repeat(32);
    private static final String UNUSED_ENV = "MACEGUARD_TEST_UNSET_4096_KEY";
    @TempDir Path data;

    @Test void regularFileWinsAndStripsOuterWhitespaceWithoutChangingTheWireSignature() throws IOException {
        Files.writeString(data.resolve("warzone-signing.key"), "  " + FIXTURE_KEY + "\r\n");
        String key = WebsiteSignedExport.signingKey(data, INGEST, UNUSED_ENV);
        assertEquals(FIXTURE_KEY, key);
        var request = WebsiteSignedExport.request(INGEST, key, "{}", 1791820800000L, "0123456789abcdef");
        assertEquals("49b1bbc4d5bd41b26ba29ab4e7839f3bc4d8ab4b17c8dee2c2b854f8262a3b4f",
                request.headers().firstValue("x-enthusia-signature").orElseThrow());
    }

    @Test void fileKeyIsPinnedToTheDefaultHttpsDestination() throws IOException {
        Files.writeString(data.resolve("warzone-signing.key"), FIXTURE_KEY);
        for (String target : List.of("https://fixture.invalid/api/community/ingest",
                "http://enthusia.info/api/community/ingest", "https://enthusia.info:443/api/community/ingest",
                "https://enthusia.info/api/community/elsewhere", "https://enthusia.info/api/community/ingest?q=1",
                "https://enthusia.info/api/community/ingest#fragment", "https://fixture@enthusia.info/api/community/ingest")) {
            assertThrows(IllegalArgumentException.class,
                    () -> WebsiteSignedExport.signingKey(data, URI.create(target), UNUSED_ENV));
        }
    }

    @Test void trimmedLengthAndFileByteLimitAreBothEnforced() throws IOException {
        var file = data.resolve("warzone-signing.key");
        Files.writeString(file, FIXTURE_KEY + " ".repeat(4096 - FIXTURE_KEY.length()));
        assertEquals(FIXTURE_KEY, WebsiteSignedExport.signingKey(data, INGEST, UNUSED_ENV));
        Files.writeString(file, FIXTURE_KEY + " ".repeat(4097 - FIXTURE_KEY.length()));
        assertThrows(IllegalArgumentException.class, () -> WebsiteSignedExport.signingKey(data, INGEST, UNUSED_ENV));
        Files.writeString(file, "  " + FIXTURE_KEY.substring(1) + "  ");
        assertThrows(IllegalArgumentException.class, () -> WebsiteSignedExport.signingKey(data, INGEST, UNUSED_ENV));
        Files.write(file, new byte[] {(byte) 0xff, (byte) 0xfe});
        assertThrows(IOException.class, () -> WebsiteSignedExport.signingKey(data, INGEST, UNUSED_ENV));
    }

    @Test void directoryIsNotConsideredAnAbsentKeyFile() throws IOException {
        Files.createDirectory(data.resolve("warzone-signing.key"));
        assertThrows(IllegalArgumentException.class, () -> WebsiteSignedExport.signingKey(data, INGEST, UNUSED_ENV));
    }

    @Test void absentFileUsesEnvironmentButInvalidFileNeverDoes() throws Exception {
        String tests = Path.of(EnvironmentProbe.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI()).toString();
        String code = Path.of(WebsiteSignedExport.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI()).toString();
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var builder = new ProcessBuilder(java, "-XX:ActiveProcessorCount=1", "-cp", tests + File.pathSeparator + code,
                EnvironmentProbe.class.getName(), data.toString()).redirectErrorStream(true);
        String windowsRoot = builder.environment().get("SystemRoot");
        builder.environment().clear();
        if (windowsRoot != null) builder.environment().put("SystemRoot", windowsRoot);
        builder.environment().put(UNUSED_ENV, FIXTURE_KEY);
        var process = builder.start();
        try {
            assertTrue(process.waitFor(15, TimeUnit.SECONDS), "Fixture JVM did not exit");
            assertEquals(0, process.exitValue(),
                    new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    public static final class EnvironmentProbe {
        public static void main(String[] args) throws IOException {
            var data = Path.of(args[0]);
            var target = URI.create("https://fixture.invalid/api/community/ingest");
            if (!FIXTURE_KEY.equals(WebsiteSignedExport.signingKey(data, target, UNUSED_ENV)))
                throw new AssertionError("Absent-file environment fallback failed");
            var file = data.resolve("warzone-signing.key");
            String fileKey = "f".repeat(32);
            Files.writeString(file, fileKey);
            if (!fileKey.equals(WebsiteSignedExport.signingKey(data, INGEST, UNUSED_ENV)))
                throw new AssertionError("File did not take precedence");
            try {
                WebsiteSignedExport.signingKey(data, target, UNUSED_ENV);
                throw new AssertionError("Wrong destination used the environment fallback");
            } catch (IllegalArgumentException expected) {
                // A present file that cannot be used must fail closed.
            }
            Files.writeString(file, "short");
            try {
                WebsiteSignedExport.signingKey(data, INGEST, UNUSED_ENV);
                throw new AssertionError("Invalid file used the environment fallback");
            } catch (IllegalArgumentException expected) {
                // A present file that cannot be used must fail closed.
            }
        }
    }

    @Test void presentAndDanglingSymlinksAreBothRejectedWhereSupported() throws IOException {
        var file = data.resolve("warzone-signing.key");
        var actual = Files.writeString(data.resolve("fixture-only.key"), FIXTURE_KEY);
        try {
            Files.createSymbolicLink(file, actual.getFileName());
        } catch (UnsupportedOperationException | IOException unavailable) {
            if (!System.getProperty("os.name").startsWith("Windows")) throw unavailable;
            assumeTrue(false, "Windows does not grant symlink creation here");
        }
        assertThrows(IllegalArgumentException.class, () -> WebsiteSignedExport.signingKey(data, INGEST, UNUSED_ENV));
        Files.delete(actual);
        assertThrows(IllegalArgumentException.class, () -> WebsiteSignedExport.signingKey(data, INGEST, UNUSED_ENV));
    }
}
