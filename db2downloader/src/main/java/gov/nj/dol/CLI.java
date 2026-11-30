package gov.nj.dol;

import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

public class CLI {

    private static final String USAGE = """
            usage: check_db2 --db2-uri URI --db2-username USER PASSWORD
                             --s3-bucket-prefix PREFIX --last-snapshot-date YYYY-MM-DD
                   download  --db2-uri URI --db2-username USER PASSWORD --months-back N
                             [--snapshot-date YYYY-MM-DD] [--end-date YYYY-MM-DD]
                             [--segments SG01,SG02,...] [--batch-size N]
            where PASSWORD is one of
                   --db2-password-env VAR            name of an environment variable holding the password
                   --db2-secrets-manager-key ID      AWS Secrets Manager secret id or ARN holding the password""";

    private static final Set<String> CONNECTION_OPTIONS = Set.of("db2-uri", "db2-username",
            "db2-password-env", "db2-secrets-manager-key");
    private static final Set<String> CHECK_OPTIONS = union(CONNECTION_OPTIONS,
            Set.of("s3-bucket-prefix", "last-snapshot-date"));
    private static final Set<String> DOWNLOAD_OPTIONS = union(CONNECTION_OPTIONS,
            Set.of("months-back", "snapshot-date", "end-date", "segments", "batch-size"));

    public static void main(String[] args) throws Exception {
        final Object job;
        try {
            if (args.length == 0) {
                throw new IllegalArgumentException("missing command");
            }
            job = parse(args[0], Arrays.asList(args).subList(1, args.length), System::getenv, CLI::readSecret);
        } catch (IllegalArgumentException | DateTimeException e) {
            System.err.println("error: " + e.getMessage());
            System.err.println(USAGE);
            System.exit(2);
            return;
        }
        if (job instanceof DB2StatusChecker checker) {
            checker.checkDB2Data();
        } else {
            ((DB2Downloader) job).downloadAllSegments();
        }
    }

    // Returns a DB2StatusChecker or DB2Downloader. Every flag is validated before the password is looked up,
    // so usage errors never wait on (or get masked by) a Secrets Manager call.
    static Object parse(String command, List<String> args, Function<String, String> env,
                        Function<String, String> secrets) {
        final var allowed = switch (command) {
            case "check_db2" -> CHECK_OPTIONS;
            case "download" -> DOWNLOAD_OPTIONS;
            default -> throw new IllegalArgumentException("unknown command '" + command + "'");
        };
        final var options = parseOptions(args, allowed);

        final var url = required(options, "db2-uri");
        final var username = required(options, "db2-username");
        final var passwordEnv = options.get("db2-password-env");
        final var secretKey = options.get("db2-secrets-manager-key");
        if ((passwordEnv == null) == (secretKey == null)) {
            throw new IllegalArgumentException("give exactly one of --db2-password-env and --db2-secrets-manager-key");
        }

        if (command.equals("check_db2")) {
            final var s3Prefix = required(options, "s3-bucket-prefix");
            final var lastSnapshotDate = LocalDate.parse(required(options, "last-snapshot-date"));
            return new DB2StatusChecker(url, username, resolvePassword(passwordEnv, secretKey, env, secrets),
                    s3Prefix, lastSnapshotDate);
        }
        final var segments = options.containsKey("segments")
                ? Arrays.stream(options.get("segments").split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList()
                : List.<String>of();
        final var batchSize = Integer.parseInt(options.getOrDefault("batch-size", "100000"));
        // Required rather than defaulted so a forgotten flag can't pull years of data.
        final var monthsBack = Integer.parseInt(required(options, "months-back"));
        final var endDate = options.containsKey("end-date") ? LocalDate.parse(options.get("end-date")) : null;
        final var snapshotDate = options.containsKey("snapshot-date")
                ? LocalDate.parse(options.get("snapshot-date")) : LocalDate.now();
        return new DB2Downloader(url, username, resolvePassword(passwordEnv, secretKey, env, secrets),
                batchSize, monthsBack, endDate, segments, snapshotDate);
    }

    private static String resolvePassword(String passwordEnv, String secretKey,
                                          Function<String, String> env, Function<String, String> secrets) {
        final var password = passwordEnv != null ? env.apply(passwordEnv) : secrets.apply(secretKey);
        if (password == null || password.isEmpty()) {
            throw new IllegalArgumentException(passwordEnv != null
                    ? "environment variable " + passwordEnv + " is not set"
                    : "secret " + secretKey + " has no string value");
        }
        return password;
    }

    // Region and credentials come from the default AWS chain (AWS_REGION, instance role, ~/.aws, ...).
    // The secret's whole SecretString is the password.
    private static String readSecret(String secretId) {
        try (var client = SecretsManagerClient.builder().httpClient(UrlConnectionHttpClient.create()).build()) {
            return client.getSecretValue(r -> r.secretId(secretId)).secretString();
        }
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        final var all = new HashSet<>(a);
        all.addAll(b);
        return Set.copyOf(all);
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
