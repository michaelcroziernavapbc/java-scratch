package gov.nj.dol;

import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

// Parses the command line and hands off to DB2StatusChecker or DB2Downloader. Nothing else lives here.
public class CLI {

    private static final String USAGE = """
            usage: check_db2 --db2-uri URI --db2-username USER PASSWORD
                             --s3-bucket-prefix PREFIX --last-snapshot-date YYYY-MM-DD
                   download  --db2-uri URI --db2-username USER PASSWORD --months-back N
                             --snapshot-date YYYY-MM-DD --s3-bucket-prefix PREFIX [--end-date YYYY-MM-DD]
                             [--segments SG01,SG02,...] [--batch-size N]
            where PASSWORD is one of
                   --db2-password-env VAR            name of an environment variable holding the password
                   --db2-secrets-manager-key ID      AWS Secrets Manager secret id or ARN holding the password""";

    public static void main(String[] args) throws Exception {
        final var command = args.length == 0 ? "" : args[0];
        final var commandParams = args.length == 0 ? List.<String>of() : Arrays.asList(args).subList(1, args.length);
        switch (command) {
            case "check_db2" -> parseOrExit(() -> createDB2StatusChecker(commandParams)).checkDB2Data();
            case "download" -> parseOrExit(() -> createDB2Downloader(commandParams)).downloadAllSegments();
            default -> parseOrExit(() -> {
                throw new IllegalArgumentException(command.isEmpty() ? "missing command" : "unknown command '" + command + "'");
            });
        }
    }

    // Each command validates every flag before resolving the password, so usage errors never wait on
    // (or get masked by) a Secrets Manager call.

    static DB2StatusChecker createDB2StatusChecker(List<String> args) {
        final var options = parseOptions(args, Set.of(
                "db2-uri", "db2-username", "db2-password-env", "db2-secrets-manager-key",
                "s3-bucket-prefix", "last-snapshot-date"));
        final var url = required(options, "db2-uri");
        final var db2Username = required(options, "db2-username");
        final var s3Prefix = required(options, "s3-bucket-prefix");
        final var lastSnapshotDate = LocalDate.parse(required(options, "last-snapshot-date"));
        final var db2Password = password(options);
        return new DB2StatusChecker(url, db2Username, db2Password, s3Prefix, lastSnapshotDate);
    }

    static DB2Downloader createDB2Downloader(List<String> args) {
        final var options = parseOptions(args, Set.of(
                "db2-uri", "db2-username", "db2-password-env", "db2-secrets-manager-key",
                "s3-bucket-prefix", "months-back", "snapshot-date", "end-date", "segments", "batch-size"));
        final var url = required(options, "db2-uri");
        final var db2Username = required(options, "db2-username");

        final var snapshotDate = LocalDate.parse(required(options, "snapshot-date"));
        final var monthsBack = Integer.parseInt(required(options, "months-back"));
        final var batchSize = Integer.parseInt(options.getOrDefault("batch-size", "100000"));
        final var endDate = options.containsKey("end-date") ? LocalDate.parse(options.get("end-date")) : null;
        final var segments = segments(options.get("segments"));
        final var s3Prefix = required(options, "s3-bucket-prefix");
        final var db2Password = password(options);
        return new DB2Downloader(url, db2Username, db2Password, batchSize, monthsBack, endDate, segments, snapshotDate, s3Prefix);
    }

    // Usage errors print the usage text and exit 2; anything else (a failed connection, say) propagates.
    private static <T> T parseOrExit(Supplier<T> parser) {
        try {
            return parser.get();
        } catch (IllegalArgumentException | DateTimeException e) {
            System.err.println("error: " + e.getMessage());
            System.err.println(USAGE);
            System.exit(2);
            throw new AssertionError("unreachable");
        }
    }

    // "SG01, SG02" -> [SG01, SG02]; absent means all segments (empty list).
    static List<String> segments(String flag) {
        if (flag == null) {
            return List.of();
        }
        return Arrays.stream(flag.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }


    private static String password(Map<String, String> options) {
        final var passwordEnv = options.get("db2-password-env");
        final var secretKey = options.get("db2-secrets-manager-key");
        if ((passwordEnv == null) == (secretKey == null)) {
            throw new IllegalArgumentException("give exactly one of --db2-password-env and --db2-secrets-manager-key");
        }
        final var password = passwordEnv != null ? System.getenv(passwordEnv) : readSecret(secretKey);
        if (password == null || password.isEmpty()) {
            throw new IllegalArgumentException(passwordEnv != null
                    ? "environment variable " + passwordEnv + " is not set"
                    : "secret " + secretKey + " has no string value");
        }
        return password;
    }


    private static String readSecret(String secretId) {
        try (var client = SecretsManagerClient.builder().httpClient(UrlConnectionHttpClient.create()).build()) {
            return client.getSecretValue(r -> r.secretId(secretId)).secretString();
        }
    }

    // Accepts "--name value" and "--name=value".
    static Map<String, String> parseOptions(List<String> args, Set<String> allowed) {
        final var options = new HashMap<String, String>();
        for (int i = 0; i < args.size(); i++) {
            final var arg = args.get(i);
            if (!arg.startsWith("--")) {
                throw new IllegalArgumentException("unexpected argument '" + arg + "'");
            }
            final var eq = arg.indexOf('=');
            final String name;
            final String value;
            if (eq >= 0) {
                name = arg.substring(2, eq);
                value = arg.substring(eq + 1);
            } else {
                name = arg.substring(2);
                if (++i >= args.size()) {
                    throw new IllegalArgumentException("--" + name + " needs a value");
                }
                value = args.get(i);
            }
            if (!allowed.contains(name)) {
                throw new IllegalArgumentException("unknown option --" + name);
            }
            if (options.put(name, value) != null) {
                throw new IllegalArgumentException("--" + name + " given more than once");
            }
        }
        return options;
    }

    private static String required(Map<String, String> options, String name) {
        final var value = options.get(name);
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("--" + name + " is required");
        }
        return value;
    }
}
