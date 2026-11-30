package gov.nj.dol;

import org.junit.jupiter.api.Test;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CLITest {

    private static final Map<String, String> ENV = Map.of("PW", "secret");

    private static Object parse(String command, String... args) {
        return CLI.parse(command, List.of(args), ENV::get, key -> {
            throw new AssertionError("Secrets Manager should not be called");
        });
    }

    @Test
    void readsPasswordFromSecretsManager() {
        final var asked = new ArrayList<String>();
        final var job = CLI.parse("check_db2", List.of("--db2-uri", "u", "--db2-username", "me",
                        "--db2-secrets-manager-key", "db2/password", "--s3-bucket-prefix", "p",
                        "--last-snapshot-date", "2026-11-29"),
                ENV::get, key -> {
                    asked.add(key);
                    return "from-secrets";
                });
        assertInstanceOf(DB2StatusChecker.class, job);
        assertEquals(List.of("db2/password"), asked);
    }

    @Test
    void validatesFlagsBeforeCallingSecretsManager() {
        // parse()'s secrets lookup throws AssertionError if reached; a usage error must come first.
        assertThrows(DateTimeException.class, () -> parse("check_db2", "--db2-uri", "u", "--db2-username", "me",
                "--db2-secrets-manager-key", "k", "--s3-bucket-prefix", "p", "--last-snapshot-date", "nope"));
        assertThrows(IllegalArgumentException.class, () -> parse("download", "--db2-uri", "u",
                "--db2-username", "me", "--db2-secrets-manager-key", "k"));
    }

    @Test
    void requiresExactlyOnePasswordSource() {
        assertThrows(IllegalArgumentException.class, () -> parse("check_db2", "--db2-uri", "u", "--db2-username", "me",
                "--s3-bucket-prefix", "p", "--last-snapshot-date", "2026-11-29"));
        assertThrows(IllegalArgumentException.class, () -> parse("check_db2", "--db2-uri", "u", "--db2-username", "me",
                "--db2-password-env", "PW", "--db2-secrets-manager-key", "k",
                "--s3-bucket-prefix", "p", "--last-snapshot-date", "2026-11-29"));
    }

    @Test
    void parsesDownloadOptionsInBothForms() {
        final var job = parse("download", "--db2-uri", "jdbc:db2://h:446/db:a=b;", "--db2-username=ME",
                "--db2-password-env", "PW", "--months-back", "6", "--segments", "SG01, SG02",
                "--snapshot-date", "2026-11-01", "--end-date=2025-01-01", "--batch-size", "500");
        assertEquals("DB2Downloader[url=jdbc:db2://h:446/db:a=b;, username=ME, batchSize=500, monthsBack=6, "
                + "endDate=2025-01-01, segments=[SG01, SG02], snapshotDate=2026-11-01]", job.toString());
    }

    @Test
    void appliesDownloadDefaults() {
        final var job = parse("download", "--db2-uri", "u", "--db2-username", "me",
                "--db2-password-env", "PW", "--months-back", "1");
        assertEquals("DB2Downloader[url=u, username=me, batchSize=100000, monthsBack=1, endDate=null, "
                + "segments=[], snapshotDate=" + LocalDate.now() + "]", job.toString());
        assertFalse(job.toString().contains("secret"));
    }

    @Test
    void parsesCheckDb2() {
        final var job = parse("check_db2", "--db2-uri", "u", "--db2-username", "me", "--db2-password-env", "PW",
                "--s3-bucket-prefix", "s3://bucket/snapshots/", "--last-snapshot-date", "2026-11-29");
        assertInstanceOf(DB2StatusChecker.class, job);
        assertEquals("DB2StatusChecker[db2Url=u, username=me, s3Prefix=s3://bucket/snapshots/, "
                + "lastSuccessfulDownload=2026-11-29]", job.toString());
    }

    @Test
    void checkDb2RequiresS3PrefixAndLastSnapshotDate() {
        assertThrows(IllegalArgumentException.class, () -> parse("check_db2", "--db2-uri", "u",
                "--db2-username", "me", "--db2-password-env", "PW", "--last-snapshot-date", "2026-11-29"));
        assertThrows(IllegalArgumentException.class, () -> parse("check_db2", "--db2-uri", "u",
                "--db2-username", "me", "--db2-password-env", "PW", "--s3-bucket-prefix", "p"));
    }

    @Test
    void checkDb2RejectsDownloadOnlyOptions() {
        assertThrows(IllegalArgumentException.class, () -> parse("check_db2", "--db2-uri", "u",
                "--db2-username", "me", "--db2-password-env", "PW", "--months-back", "1"));
    }

    @Test
    void rejectsBadInput() {
        final String[] base = {"--db2-uri", "u", "--db2-username", "me"};
        // unset password variable
        assertThrows(IllegalArgumentException.class, () -> parse("check_db2", "--db2-uri", "u",
                "--db2-username", "me", "--db2-password-env", "NOPE"));
        // missing required
        assertThrows(IllegalArgumentException.class, () -> parse("check_db2", base));
        assertThrows(IllegalArgumentException.class, () -> parse("download", "--db2-uri", "u",
                "--db2-username", "me", "--db2-password-env", "PW"));
        // dangling value, duplicate, positional, unknown command
        assertThrows(IllegalArgumentException.class, () -> parse("check_db2", "--db2-uri"));
        assertThrows(IllegalArgumentException.class, () -> parse("check_db2", "--db2-uri", "a", "--db2-uri", "b"));
        assertThrows(IllegalArgumentException.class, () -> parse("check_db2", "stray"));
        assertThrows(IllegalArgumentException.class, () -> parse("bogus"));
    }
}
