package gov.nj.dol;

import org.junit.jupiter.api.Test;

import java.time.DateTimeException;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CLITest {

    // PATH is set in any test run, so it stands in for the password variable.
    private static final String PW = "PATH";

    private static DB2StatusChecker checkDb2(String... args) {
        return CLI.createDB2StatusChecker(List.of(args));
    }

    private static DB2Downloader download(String... args) {
        return CLI.createDB2Downloader(List.of(args));
    }

    @Test
    void parsesOptionsInBothForms() {
        assertEquals(Map.of("db2-uri", "jdbc:db2://h:446/db:a=b;", "db2-username", "ME"),
                CLI.parseOptions(List.of("--db2-uri", "jdbc:db2://h:446/db:a=b;", "--db2-username=ME"),
                        Set.of("db2-uri", "db2-username")));
    }

    @Test
    void splitsSegments() {
        assertEquals(List.of("SG01", "SG02"), CLI.segments(" SG01, SG02,"));
        assertEquals(List.of(), CLI.segments(null));
    }

    @Test
    void buildsEachCommand() {
        assertNotNull(checkDb2("--db2-uri", "u", "--db2-username", "me", "--db2-password-env", PW,
                "--s3-bucket-prefix", "s3://bucket/snapshots/", "--last-snapshot-date", "2026-11-29"));
        assertNotNull(download("--db2-uri", "u", "--db2-username", "me", "--db2-password-env", PW,
                "--months-back", "6", "--segments", "SG01,SG02", "--snapshot-date", "2026-11-01",
                "--end-date=2025-01-01", "--batch-size", "500", "--s3-bucket-prefix", "p"));
        assertNotNull(download("--db2-uri", "u", "--db2-username", "me", "--db2-password-env", PW,
                "--months-back", "1", "--snapshot-date", "2026-11-01", "--s3-bucket-prefix", "p"));
    }

    @Test
    void validatesFlagsBeforeCallingSecretsManager() {
        // No AWS credentials here, so reaching Secrets Manager would fail differently; the usage error must come first.
        assertThrows(DateTimeException.class, () -> checkDb2("--db2-uri", "u", "--db2-username", "me",
                "--db2-secrets-manager-key", "k", "--s3-bucket-prefix", "p", "--last-snapshot-date", "nope"));
        assertThrows(IllegalArgumentException.class, () -> download("--db2-uri", "u", "--db2-username", "me",
                "--db2-secrets-manager-key", "k"));
    }

    @Test
    void requiresExactlyOnePasswordSource() {
        assertThrows(IllegalArgumentException.class, () -> checkDb2("--db2-uri", "u", "--db2-username", "me",
                "--s3-bucket-prefix", "p", "--last-snapshot-date", "2026-11-29"));
        assertThrows(IllegalArgumentException.class, () -> checkDb2("--db2-uri", "u", "--db2-username", "me",
                "--db2-password-env", PW, "--db2-secrets-manager-key", "k",
                "--s3-bucket-prefix", "p", "--last-snapshot-date", "2026-11-29"));
        assertThrows(IllegalArgumentException.class, () -> checkDb2("--db2-uri", "u", "--db2-username", "me",
                "--db2-password-env", "DB2DOWNLOADER_TEST_UNSET_VARIABLE", "--s3-bucket-prefix", "p", "--last-snapshot-date", "2026-11-29"));
    }

    @Test
    void rejectsBadInput() {
        // check_db2 needs the S3 prefix and last snapshot date
        assertThrows(IllegalArgumentException.class, () -> checkDb2("--db2-uri", "u", "--db2-username", "me",
                "--db2-password-env", PW, "--last-snapshot-date", "2026-11-29"));
        assertThrows(IllegalArgumentException.class, () -> checkDb2("--db2-uri", "u", "--db2-username", "me",
                "--db2-password-env", PW, "--s3-bucket-prefix", "p"));
        // download-only option given to check_db2
        assertThrows(IllegalArgumentException.class, () -> checkDb2("--db2-uri", "u", "--db2-username", "me",
                "--db2-password-env", PW, "--s3-bucket-prefix", "p", "--last-snapshot-date", "2026-11-29",
                "--months-back", "1"));
        // download needs --months-back
        assertThrows(IllegalArgumentException.class, () -> download("--db2-uri", "u", "--db2-username", "me",
                "--db2-password-env", PW));
        // dangling value, duplicate, positional
        assertThrows(IllegalArgumentException.class, () -> checkDb2("--db2-uri"));
        assertThrows(IllegalArgumentException.class, () -> checkDb2("--db2-uri", "a", "--db2-uri", "b"));
        assertThrows(IllegalArgumentException.class, () -> checkDb2("stray"));
    }
}
