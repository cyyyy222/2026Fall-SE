package lab5;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 文件持久化存储：全部状态保存在 DATA_DIR/state.json。
 * 每次写操作在锁内复制状态，写入临时文件并 fsync 后原子替换，成功后才发布到内存。
 */
final class Store {
    static final class Account {
        String id;
        String username;
        String displayName;
        String role;
        String status;
        String passwordHash;
        boolean initial;

        Account copy() {
            Account other = new Account();
            other.id = id;
            other.username = username;
            other.displayName = displayName;
            other.role = role;
            other.status = status;
            other.passwordHash = passwordHash;
            other.initial = initial;
            return other;
        }

        Map<String, Object> publicJson() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", id);
            out.put("username", username);
            out.put("displayName", displayName);
            out.put("role", role);
            out.put("status", status);
            return out;
        }
    }

    static final class State {
        boolean initialized = false;
        int accountCounter = 0;
        int itemCounter = 0;
        final Map<String, Account> accounts = new LinkedHashMap<>();
        final Map<String, String> sessions = new HashMap<>();
        final Map<String, Integer> items = new LinkedHashMap<>();

        State copy() {
            State other = new State();
            other.initialized = initialized;
            other.accountCounter = accountCounter;
            other.itemCounter = itemCounter;
            for (Map.Entry<String, Account> entry : accounts.entrySet()) {
                other.accounts.put(entry.getKey(), entry.getValue().copy());
            }
            other.sessions.putAll(sessions);
            other.items.putAll(items);
            return other;
        }
    }

    @FunctionalInterface
    interface Query<T> {
        T run(State state) throws ApiException;
    }

    @FunctionalInterface
    interface Transaction<T> {
        T run(State state) throws ApiException;
    }

    private final Path dataDir;
    private final Path stateFile;
    private final Object lock = new Object();
    private State state = new State();
    private String error = null;

    Store(String dataDir) {
        this.dataDir = Paths.get(dataDir);
        this.stateFile = this.dataDir.resolve("state.json");
    }

    void initialize() {
        try {
            Files.createDirectories(dataDir);
            if (Files.exists(stateFile)) {
                String text = decodeUtf8(Files.readAllBytes(stateFile));
                Object root;
                try {
                    root = Json.parse(text);
                } catch (Json.ParseException parseError) {
                    throw new IOException("invalid state file");
                }
                state = decodeState(root);
            } else {
                persist(new State());
            }
            error = null;
        } catch (Exception failure) {
            error = failure.getClass().getSimpleName();
            System.err.println("store init failed: " + failure.getMessage());
        }
    }

    boolean isHealthy() {
        return error == null;
    }

    <T> T read(Query<T> query) throws ApiException {
        if (!isHealthy()) {
            throw new ApiException(503, "NOT_READY", "服务尚未就绪");
        }
        synchronized (lock) {
            return query.run(state);
        }
    }

    <T> T write(Transaction<T> transaction) throws ApiException {
        if (!isHealthy()) {
            throw new ApiException(503, "NOT_READY", "服务尚未就绪");
        }
        synchronized (lock) {
            State working = state.copy();
            T result = transaction.run(working);
            try {
                persist(working);
            } catch (IOException failure) {
                throw new ApiException(503, "NOT_READY", "存储暂不可用");
            }
            state = working;
            return result;
        }
    }

    private void persist(State snapshot) throws IOException {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("initialized", snapshot.initialized);
        root.put("accountCounter", snapshot.accountCounter);
        root.put("itemCounter", snapshot.itemCounter);

        List<Object> accounts = new ArrayList<>();
        for (Account account : snapshot.accounts.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", account.id);
            row.put("username", account.username);
            row.put("displayName", account.displayName);
            row.put("role", account.role);
            row.put("status", account.status);
            row.put("passwordHash", account.passwordHash);
            row.put("isInitial", account.initial);
            accounts.add(row);
        }
        root.put("accounts", accounts);

        List<Object> sessions = new ArrayList<>();
        for (Map.Entry<String, String> entry : snapshot.sessions.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("tokenHash", entry.getKey());
            row.put("accountId", entry.getValue());
            sessions.add(row);
        }
        root.put("sessions", sessions);

        List<Object> items = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : snapshot.items.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", entry.getKey());
            row.put("value", entry.getValue());
            items.add(row);
        }
        root.put("items", items);

        byte[] bytes = Json.stringify(root).getBytes(StandardCharsets.UTF_8);
        Path temp = dataDir.resolve("state.json.tmp");
        try (FileChannel channel = FileChannel.open(
                temp,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            channel.force(true);
        }
        try {
            Files.move(temp, stateFile,
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temp, stateFile, StandardCopyOption.REPLACE_EXISTING);
        }
        try (FileChannel directory = FileChannel.open(dataDir, StandardOpenOption.READ)) {
            directory.force(true);
        } catch (IOException ignored) {
            // 部分文件系统不支持对目录 fsync；原子替换仍然生效。
        }
    }

    @SuppressWarnings("unchecked")
    private static State decodeState(Object rootValue) throws IOException {
        if (!(rootValue instanceof Map)) {
            throw new IOException("state root must be object");
        }
        Map<String, Object> root = (Map<String, Object>) rootValue;
        State decoded = new State();
        decoded.initialized = Boolean.TRUE.equals(root.get("initialized"));
        decoded.accountCounter = decodeInt(root.get("accountCounter"));
        decoded.itemCounter = decodeInt(root.get("itemCounter"));

        Object accountsValue = root.get("accounts");
        if (!(accountsValue instanceof List)) {
            throw new IOException("accounts must be list");
        }
        for (Object rowValue : (List<Object>) accountsValue) {
            if (!(rowValue instanceof Map)) {
                throw new IOException("account row must be object");
            }
            Map<String, Object> row = (Map<String, Object>) rowValue;
            Account account = new Account();
            account.id = decodeString(row.get("id"));
            account.username = decodeString(row.get("username"));
            account.displayName = decodeString(row.get("displayName"));
            account.role = decodeString(row.get("role"));
            account.status = decodeString(row.get("status"));
            account.passwordHash = decodeString(row.get("passwordHash"));
            account.initial = Boolean.TRUE.equals(row.get("isInitial"));
            decoded.accounts.put(account.id, account);
        }

        Object sessionsValue = root.get("sessions");
        if (!(sessionsValue instanceof List)) {
            throw new IOException("sessions must be list");
        }
        for (Object rowValue : (List<Object>) sessionsValue) {
            if (!(rowValue instanceof Map)) {
                throw new IOException("session row must be object");
            }
            Map<String, Object> row = (Map<String, Object>) rowValue;
            decoded.sessions.put(decodeString(row.get("tokenHash")), decodeString(row.get("accountId")));
        }

        Object itemsValue = root.get("items");
        if (!(itemsValue instanceof List)) {
            throw new IOException("items must be list");
        }
        for (Object rowValue : (List<Object>) itemsValue) {
            if (!(rowValue instanceof Map)) {
                throw new IOException("item row must be object");
            }
            Map<String, Object> row = (Map<String, Object>) rowValue;
            decoded.items.put(decodeString(row.get("id")), decodeInt(row.get("value")));
        }
        return decoded;
    }

    private static String decodeString(Object value) throws IOException {
        if (!(value instanceof String)) {
            throw new IOException("expected string");
        }
        return (String) value;
    }

    private static int decodeInt(Object value) throws IOException {
        if (!(value instanceof Json.JsonNumber)) {
            throw new IOException("expected number");
        }
        try {
            return new BigDecimal(((Json.JsonNumber) value).text).intValueExact();
        } catch (RuntimeException error) {
            throw new IOException("invalid number");
        }
    }

    private static String decodeUtf8(byte[] bytes) throws IOException {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (java.nio.charset.CharacterCodingException error) {
            throw new IOException("state file is not valid UTF-8");
        }
    }
}
