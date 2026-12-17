package lab5;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ApiServer implements HttpHandler {
    static final String PROJECT = "events";
    static final String CONTRACT = "common-v1";
    static final String DEFAULT_ROLE = "participant";
    static final String ADMIN_DISPLAY_NAME = "课程业务管理员";

    private static final Set<String> SUPPORTED_ROLES = new HashSet<>(
            Arrays.asList("participant", "organizer", "checker", "admin"));
    private static final Pattern USERNAME_RE = Pattern.compile("[a-z][a-z0-9_.-]{2,31}");
    private static final Pattern ID_RE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");
    private static final Pattern TOKEN_RE = Pattern.compile("[A-Za-z0-9._~-]{16,512}");
    private static final Pattern ACCESS_PATH_RE = Pattern.compile("^/v1/accounts/([^/]*)/access$");
    private static final int MAX_BODY = 128 * 1024;
    private static final BigDecimal MAX_ITEM_VALUE = new BigDecimal(1_000_000);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Store store;
    private final String bootstrapToken;

    ApiServer(Store store, String bootstrapToken) {
        this.store = store;
        this.bootstrapToken = bootstrapToken == null ? "" : bootstrapToken;
    }

    private static final class Auth {
        final Store.Account account;
        final String tokenHash;

        Auth(Store.Account account, String tokenHash) {
            this.account = account;
            this.tokenHash = tokenHash;
        }
    }

    private enum QueryMode {
        NONE, LIST, REQUIRED
    }

    // ------------------------------------------------------------------
    // 入口与响应
    // ------------------------------------------------------------------

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try {
            dispatch(exchange);
        } catch (ApiException error) {
            sendError(exchange, error.status, error.code, error.message, error.headers);
        } catch (Exception error) {
            sendError(exchange, 500, "INTERNAL_ERROR", "服务内部错误", Collections.emptyMap());
        } finally {
            exchange.close();
        }
    }

    private void dispatch(HttpExchange exchange) throws ApiException, IOException {
        String method = exchange.getRequestMethod();
        String rawPath = exchange.getRequestURI().getRawPath();
        if (rawPath == null || rawPath.isEmpty()) {
            rawPath = "/";
        }
        String rawQuery = exchange.getRequestURI().getRawQuery();
        String query = rawQuery == null ? "" : rawQuery;

        if ("/v1/ready".equals(rawPath)) {
            requireMethod(method, "GET");
            handleReady(exchange);
            return;
        }
        if ("/v1/bootstrap".equals(rawPath)) {
            requireMethod(method, "POST");
            handleBootstrap(exchange);
            return;
        }
        if ("/v1/accounts".equals(rawPath)) {
            if ("POST".equals(method)) {
                handleRegister(exchange);
                return;
            }
            if ("GET".equals(method)) {
                handleListAccounts(exchange);
                return;
            }
            throw methodNotAllowed();
        }
        if ("/v1/auth/login".equals(rawPath)) {
            requireMethod(method, "POST");
            handleLogin(exchange);
            return;
        }
        if ("/v1/auth/logout".equals(rawPath)) {
            requireMethod(method, "POST");
            handleLogout(exchange);
            return;
        }
        if ("/v1/me".equals(rawPath)) {
            requireMethod(method, "GET");
            handleMe(exchange);
            return;
        }
        Matcher accessMatcher = ACCESS_PATH_RE.matcher(rawPath);
        if (accessMatcher.matches()) {
            requireMethod(method, "PUT");
            String accountId = percentDecode(accessMatcher.group(1));
            handleUpdateAccess(exchange, accountId);
            return;
        }
        if ("/v1/item".equals(rawPath)) {
            if ("POST".equals(method)) {
                handleItemCreate(exchange, query);
                return;
            }
            if ("GET".equals(method)) {
                handleItemRead(exchange, query);
                return;
            }
            if ("PATCH".equals(method)) {
                handleItemUpdate(exchange, query);
                return;
            }
            if ("DELETE".equals(method)) {
                handleItemDelete(exchange, query);
                return;
            }
            throw methodNotAllowed();
        }
        sendJson(exchange, 404, errorMap("NOT_FOUND", "请求的资源不存在"), null);
    }

    private static ApiException methodNotAllowed() {
        return new ApiException(405, "METHOD_NOT_ALLOWED", "不支持的请求方法");
    }

    private static void requireMethod(String actual, String expected) throws ApiException {
        if (!expected.equals(actual)) {
            throw methodNotAllowed();
        }
    }

    private static Map<String, Object> errorMap(String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        return body;
    }

    private void sendJson(
            HttpExchange exchange,
            int status,
            Object payload,
            Map<String, String> extraHeaders) throws IOException {
        byte[] body = Json.stringify(payload).getBytes(StandardCharsets.UTF_8);
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "application/json; charset=utf-8");
        headers.set("Connection", "close");
        if (extraHeaders != null) {
            for (Map.Entry<String, String> entry : extraHeaders.entrySet()) {
                headers.set(entry.getKey(), entry.getValue());
            }
        }
        if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    private void sendEmpty(HttpExchange exchange, int status) throws IOException {
        exchange.getResponseHeaders().set("Connection", "close");
        exchange.sendResponseHeaders(status, -1);
    }

    private void sendError(
            HttpExchange exchange,
            int status,
            String code,
            String message,
            Map<String, String> extraHeaders) {
        try {
            String safeMessage = (message == null || message.isEmpty()) ? "请求失败" : message;
            sendJson(exchange, status, errorMap(code, safeMessage), extraHeaders);
        } catch (IOException ignored) {
            // 连接已断开时无需再写响应。
        }
    }

    // ------------------------------------------------------------------
    // 请求解析
    // ------------------------------------------------------------------

    private byte[] readBody(HttpExchange exchange) throws ApiException, IOException {
        try (InputStream input = exchange.getRequestBody()) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            while (true) {
                int count = input.read(buffer);
                if (count < 0) {
                    break;
                }
                total += count;
                if (total > MAX_BODY) {
                    throw new ApiException(413, "PAYLOAD_TOO_LARGE", "请求正文过大");
                }
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    private void requireJsonMedia(HttpExchange exchange) throws ApiException {
        String raw = exchange.getRequestHeaders().getFirst("Content-Type");
        if (raw == null) {
            throw new ApiException(415, "UNSUPPORTED_MEDIA_TYPE", "请求正文须为 application/json");
        }
        String[] parts = raw.split(";", -1);
        if (!parts[0].trim().equalsIgnoreCase("application/json")) {
            throw new ApiException(415, "UNSUPPORTED_MEDIA_TYPE", "请求正文须为 application/json");
        }
        for (int i = 1; i < parts.length; i++) {
            String part = parts[i];
            int equals = part.indexOf('=');
            if (equals < 0) {
                continue;
            }
            String key = part.substring(0, equals).trim().toLowerCase(Locale.ROOT);
            if ("charset".equals(key)) {
                String value = part.substring(equals + 1).trim();
                if (value.length() >= 2) {
                    char first = value.charAt(0);
                    char last = value.charAt(value.length() - 1);
                    if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                        value = value.substring(1, value.length() - 1);
                    }
                }
                if (!"utf-8".equalsIgnoreCase(value)) {
                    throw new ApiException(415, "UNSUPPORTED_MEDIA_TYPE", "请求正文须为 UTF-8 编码");
                }
            }
        }
    }

    private static String decodeUtf8(byte[] bytes) throws ApiException {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException error) {
            throw new ApiException(400, "INVALID_JSON", "请求正文不是有效的 UTF-8");
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> readJsonObject(HttpExchange exchange) throws ApiException, IOException {
        requireJsonMedia(exchange);
        byte[] body = readBody(exchange);
        if (body.length == 0) {
            throw new ApiException(400, "INVALID_JSON", "请求正文不能为空");
        }
        String text = decodeUtf8(body);
        Object parsed;
        try {
            parsed = Json.parse(text);
        } catch (Json.ParseException error) {
            throw new ApiException(400, "INVALID_JSON", "请求正文不是有效的 JSON");
        }
        if (!(parsed instanceof Map)) {
            throw ApiException.invalid("请求正文须为 JSON 对象");
        }
        return (Map<String, Object>) parsed;
    }

    private static List<String[]> parseQueryPairs(String rawQuery) throws ApiException {
        List<String[]> pairs = new ArrayList<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return pairs;
        }
        String[] parts = rawQuery.split("&", -1);
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            int equals = part.indexOf('=');
            String rawKey = equals >= 0 ? part.substring(0, equals) : part;
            String rawValue = equals >= 0 ? part.substring(equals + 1) : "";
            pairs.add(new String[]{
                    decodeQueryComponent(rawKey),
                    decodeQueryComponent(rawValue)
            });
        }
        return pairs;
    }

    private static String decodeQueryComponent(String value) throws ApiException {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException error) {
            throw ApiException.invalid("查询参数编码无效");
        }
    }

    private static String percentDecode(String value) throws ApiException {
        try {
            return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException error) {
            throw ApiException.invalid("路径参数编码无效");
        }
    }

    private static String parseItemQuery(String rawQuery, QueryMode mode) throws ApiException {
        Map<String, String> seen = new HashMap<>();
        for (String[] pair : parseQueryPairs(rawQuery)) {
            String key = pair[0];
            String value = pair[1];
            if (!"id".equals(key)) {
                throw ApiException.invalid("存在未知查询参数");
            }
            if (seen.containsKey("id")) {
                throw ApiException.invalid("查询参数重复");
            }
            seen.put("id", value);
        }
        if (mode == QueryMode.NONE) {
            if (!seen.isEmpty()) {
                throw ApiException.invalid("该操作不接受查询参数");
            }
            return null;
        }
        if (!seen.containsKey("id")) {
            if (mode == QueryMode.REQUIRED) {
                throw ApiException.invalid("缺少查询参数 id");
            }
            return null;
        }
        String identifier = seen.get("id");
        if (identifier.isEmpty() || !ID_RE.matcher(identifier).matches()) {
            throw ApiException.invalid("查询参数 id 格式无效");
        }
        return identifier;
    }

    // ------------------------------------------------------------------
    // 字段校验
    // ------------------------------------------------------------------

    private static boolean hasUnpairedSurrogate(String value) {
        int index = 0;
        while (index < value.length()) {
            char current = value.charAt(index);
            if (Character.isHighSurrogate(current)) {
                if (index + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(index + 1))) {
                    return true;
                }
                index += 2;
            } else if (Character.isLowSurrogate(current)) {
                return true;
            } else {
                index++;
            }
        }
        return false;
    }

    private static boolean scalarText(Object value, int minimum, int maximum) {
        if (!(value instanceof String)) {
            return false;
        }
        String text = (String) value;
        if (hasUnpairedSurrogate(text)) {
            return false;
        }
        int count = text.codePointCount(0, text.length());
        return count >= minimum && count <= maximum;
    }

    private static void requireKeys(
            Map<String, Object> obj,
            String[] required,
            String[] optional) throws ApiException {
        Set<String> allowed = new HashSet<>();
        allowed.addAll(Arrays.asList(required));
        allowed.addAll(Arrays.asList(optional));
        for (String key : obj.keySet()) {
            if (!allowed.contains(key)) {
                throw ApiException.invalid("请求包含未声明字段");
            }
        }
        for (String key : required) {
            if (!obj.containsKey(key)) {
                throw ApiException.invalid("请求缺少必填字段");
            }
        }
    }

    private static String validateUsername(Object value) throws ApiException {
        if (!(value instanceof String) || !USERNAME_RE.matcher((String) value).matches()) {
            throw ApiException.invalid("用户名格式不符合要求");
        }
        return (String) value;
    }

    private static String validatePassword(Object value) throws ApiException {
        if (!scalarText(value, 8, 128)) {
            throw ApiException.invalid("密码长度或编码不符合要求");
        }
        return (String) value;
    }

    private static String validateDisplayName(Object value) throws ApiException {
        if (!scalarText(value, 1, 80)) {
            throw ApiException.invalid("显示名长度或编码不符合要求");
        }
        String text = (String) value;
        boolean hasNonSpace = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c <= 0x1f || c == 0x7f) {
                throw ApiException.invalid("显示名不能包含控制字符");
            }
            if (c != ' ') {
                hasNonSpace = true;
            }
        }
        if (!hasNonSpace) {
            throw ApiException.invalid("显示名不能只包含半角空格");
        }
        return text;
    }

    private static String[] parseCredentials(Map<String, Object> obj) throws ApiException {
        requireKeys(obj, new String[]{"username", "password"}, new String[]{});
        String username = validateUsername(obj.get("username"));
        String password = validatePassword(obj.get("password"));
        return new String[]{username, password};
    }

    private static String validateAccessRole(Object value) throws ApiException {
        if (!(value instanceof String) || !SUPPORTED_ROLES.contains((String) value)) {
            throw ApiException.invalid("不支持的角色");
        }
        return (String) value;
    }

    private static String validateStatus(Object value) throws ApiException {
        if (!(value instanceof String)
                || (!"active".equals(value) && !"disabled".equals(value))) {
            throw ApiException.invalid("不支持的账号状态");
        }
        return (String) value;
    }

    private static int normalizeItemValue(Object value) throws ApiException {
        if (!(value instanceof Json.JsonNumber)) {
            throw ApiException.invalid("value 必须为整数金额");
        }
        BigDecimal number;
        try {
            number = new BigDecimal(((Json.JsonNumber) value).text);
        } catch (NumberFormatException error) {
            throw ApiException.invalid("value 必须为整数金额");
        }
        if (number.signum() < 0 || number.compareTo(MAX_ITEM_VALUE) > 0) {
            throw ApiException.invalid("value 超出允许范围");
        }
        try {
            return number.setScale(0, RoundingMode.UNNECESSARY).intValueExact();
        } catch (ArithmeticException error) {
            throw ApiException.invalid("value 必须为整数金额");
        }
    }

    private static int parseItemBody(Map<String, Object> obj) throws ApiException {
        if (!obj.containsKey("value")) {
            throw ApiException.invalid("缺少字段 value");
        }
        for (String key : obj.keySet()) {
            if (!"value".equals(key)) {
                throw ApiException.invalid("请求包含未声明字段");
            }
        }
        return normalizeItemValue(obj.get("value"));
    }

    // ------------------------------------------------------------------
    // 认证
    // ------------------------------------------------------------------

    private String bearerToken(HttpExchange exchange) {
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header == null) {
            return null;
        }
        String[] parts = header.trim().split("\\s+");
        if (parts.length != 2 || !"bearer".equalsIgnoreCase(parts[0])) {
            return null;
        }
        return parts[1];
    }

    private static ApiException unauthenticated(String message) {
        ApiException error = new ApiException(401, "UNAUTHENTICATED", message);
        error.headers.put("WWW-Authenticate", "Bearer");
        return error;
    }

    private static ApiException invalidCredentials() {
        ApiException error = new ApiException(401, "INVALID_CREDENTIALS", "用户名或密码错误");
        error.headers.put("WWW-Authenticate", "CourseLogin realm=\"common-v1\"");
        return error;
    }

    private Auth requireAuth(HttpExchange exchange) throws ApiException {
        String token = bearerToken(exchange);
        if (token == null || !TOKEN_RE.matcher(token).matches()) {
            throw unauthenticated("需要有效的访问令牌");
        }
        String tokenHash = sha256Hex(token);
        Store.Account account = store.read(state -> {
            String accountId = state.sessions.get(tokenHash);
            if (accountId == null) {
                return null;
            }
            Store.Account record = state.accounts.get(accountId);
            if (record == null || !"active".equals(record.status)) {
                return null;
            }
            return record.copy();
        });
        if (account == null) {
            throw unauthenticated("访问令牌无效或已失效");
        }
        return new Auth(account, tokenHash);
    }

    private Auth requireAdmin(HttpExchange exchange) throws ApiException {
        Auth auth = requireAuth(exchange);
        if (!"admin".equals(auth.account.role)) {
            throw ApiException.forbidden("无权执行该操作");
        }
        return auth;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    private static String generateToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    // ------------------------------------------------------------------
    // 系统与账号操作
    // ------------------------------------------------------------------

    private void handleReady(HttpExchange exchange) throws ApiException, IOException {
        boolean initialized = store.read(state -> {
            state.accounts.size();
            state.items.size();
            state.sessions.size();
            return state.initialized;
        });
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ready", true);
        out.put("contract", CONTRACT);
        out.put("project", PROJECT);
        out.put("initialized", initialized);
        sendJson(exchange, 200, out, null);
    }

    private void handleBootstrap(HttpExchange exchange) throws ApiException, IOException {
        String token = bearerToken(exchange);
        boolean tokenMatches = !bootstrapToken.isEmpty()
                && token != null
                && MessageDigest.isEqual(
                        bootstrapToken.getBytes(StandardCharsets.UTF_8),
                        token.getBytes(StandardCharsets.UTF_8));
        if (!tokenMatches) {
            throw unauthenticated("初始化令牌无效");
        }
        boolean already = store.read(state -> state.initialized || !state.accounts.isEmpty());
        if (already) {
            throw new ApiException(409, "ALREADY_INITIALIZED", "系统已完成初始化");
        }
        Map<String, Object> obj = readJsonObject(exchange);
        String[] credentials = parseCredentials(obj);
        String username = credentials[0];
        String password = credentials[1];
        String passwordHash = Passwords.hash(password);

        Store.Account created = store.write(state -> {
            if (state.initialized || !state.accounts.isEmpty()) {
                throw new ApiException(409, "ALREADY_INITIALIZED", "系统已完成初始化");
            }
            Store.Account account = new Store.Account();
            account.id = String.format(Locale.ROOT, "acc_%08d", ++state.accountCounter);
            account.username = username;
            account.displayName = ADMIN_DISPLAY_NAME;
            account.role = "admin";
            account.status = "active";
            account.passwordHash = passwordHash;
            account.initial = true;
            state.accounts.put(account.id, account);
            state.initialized = true;
            return account.copy();
        });
        sendJson(exchange, 201, created.publicJson(), null);
    }

    private void handleRegister(HttpExchange exchange) throws ApiException, IOException {
        Map<String, Object> obj = readJsonObject(exchange);
        requireKeys(obj, new String[]{"username", "password"}, new String[]{"displayName"});
        String username = validateUsername(obj.get("username"));
        String password = validatePassword(obj.get("password"));
        String displayName = obj.containsKey("displayName")
                ? validateDisplayName(obj.get("displayName"))
                : username;
        String passwordHash = Passwords.hash(password);

        Store.Account created = store.write(state -> {
            if (!state.initialized) {
                throw new ApiException(409, "NOT_INITIALIZED", "系统尚未初始化");
            }
            for (Store.Account existing : state.accounts.values()) {
                if (existing.username.equals(username)) {
                    throw new ApiException(409, "USERNAME_TAKEN", "用户名已被注册");
                }
            }
            Store.Account account = new Store.Account();
            account.id = String.format(Locale.ROOT, "acc_%08d", ++state.accountCounter);
            account.username = username;
            account.displayName = displayName;
            account.role = DEFAULT_ROLE;
            account.status = "active";
            account.passwordHash = passwordHash;
            account.initial = false;
            state.accounts.put(account.id, account);
            return account.copy();
        });
        sendJson(exchange, 201, created.publicJson(), null);
    }

    private void handleListAccounts(HttpExchange exchange) throws ApiException, IOException {
        requireAdmin(exchange);
        List<Map<String, Object>> items = store.read(state -> {
            List<Store.Account> accounts = new ArrayList<>(state.accounts.values());
            accounts.sort(Comparator.comparing((Store.Account account) -> account.id));
            List<Map<String, Object>> rows = new ArrayList<>();
            for (Store.Account account : accounts) {
                rows.add(account.publicJson());
            }
            return rows;
        });
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        sendJson(exchange, 200, out, null);
    }

    private void handleLogin(HttpExchange exchange) throws ApiException, IOException {
        Map<String, Object> obj = readJsonObject(exchange);
        String[] credentials = parseCredentials(obj);
        String username = credentials[0];
        String password = credentials[1];

        Store.Account found = store.read(state -> {
            for (Store.Account account : state.accounts.values()) {
                if (account.username.equals(username)) {
                    return account.copy();
                }
            }
            return null;
        });
        boolean valid;
        if (found == null) {
            Passwords.verify(password, Passwords.dummyHash());
            valid = false;
        } else {
            valid = Passwords.verify(password, found.passwordHash);
        }
        if (!valid || found == null || !"active".equals(found.status)) {
            throw invalidCredentials();
        }

        String token = null;
        String tokenHash = null;
        for (int attempt = 0; attempt < 5; attempt++) {
            String candidate = generateToken();
            String candidateHash = sha256Hex(candidate);
            boolean exists = store.read(state -> state.sessions.containsKey(candidateHash));
            if (!exists) {
                token = candidate;
                tokenHash = candidateHash;
                break;
            }
        }
        if (token == null) {
            throw new IllegalStateException("token generation failed");
        }
        final String sessionHash = tokenHash;
        Store.Account user = store.write(state -> {
            Store.Account current = state.accounts.get(found.id);
            if (current == null
                    || !"active".equals(current.status)
                    || !current.username.equals(username)) {
                throw invalidCredentials();
            }
            state.sessions.put(sessionHash, current.id);
            return current.copy();
        });

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("accessToken", token);
        out.put("tokenType", "Bearer");
        out.put("user", user.publicJson());
        sendJson(exchange, 200, out, null);
    }

    private void handleLogout(HttpExchange exchange) throws ApiException, IOException {
        Auth auth = requireAuth(exchange);
        store.write(state -> {
            if (!state.sessions.containsKey(auth.tokenHash)) {
                throw unauthenticated("访问令牌无效或已失效");
            }
            state.sessions.remove(auth.tokenHash);
            return null;
        });
        sendEmpty(exchange, 204);
    }

    private void handleMe(HttpExchange exchange) throws ApiException, IOException {
        Auth auth = requireAuth(exchange);
        sendJson(exchange, 200, auth.account.publicJson(), null);
    }

    private void handleUpdateAccess(HttpExchange exchange, String rawId) throws ApiException, IOException {
        Auth auth = requireAuth(exchange);
        if (!"admin".equals(auth.account.role)) {
            throw ApiException.forbidden("无权执行该操作");
        }
        if (!ID_RE.matcher(rawId).matches()) {
            throw ApiException.invalid("账号 ID 格式无效");
        }
        Map<String, Object> obj = readJsonObject(exchange);
        requireKeys(obj, new String[]{"role", "status"}, new String[]{});
        String role = validateAccessRole(obj.get("role"));
        String status = validateStatus(obj.get("status"));

        Store.Account updated = store.write(state -> {
            Store.Account target = state.accounts.get(rawId);
            if (target == null) {
                throw new ApiException(404, "NOT_FOUND", "目标账号不存在");
            }
            if (target.id.equals(auth.account.id) || target.initial) {
                throw ApiException.forbidden("不允许修改本人或初始业务管理员");
            }
            boolean changed = !target.role.equals(role) || !target.status.equals(status);
            if (changed) {
                target.role = role;
                target.status = status;
                final String targetId = target.id;
                state.sessions.entrySet().removeIf(entry -> entry.getValue().equals(targetId));
            }
            return target.copy();
        });
        sendJson(exchange, 200, updated.publicJson(), null);
    }

    // ------------------------------------------------------------------
    // 业务记录操作
    // ------------------------------------------------------------------

    private void handleItemCreate(HttpExchange exchange, String rawQuery) throws ApiException, IOException {
        requireAdmin(exchange);
        parseItemQuery(rawQuery, QueryMode.NONE);
        Map<String, Object> obj = readJsonObject(exchange);
        int value = parseItemBody(obj);
        String itemId = store.write(state -> {
            int sequence = ++state.itemCounter;
            String id = "I" + sequence;
            state.items.put(id, value);
            return id;
        });
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", itemId);
        sendJson(exchange, 201, out, null);
    }

    private void handleItemRead(HttpExchange exchange, String rawQuery) throws ApiException, IOException {
        requireAuth(exchange);
        String identifier = parseItemQuery(rawQuery, QueryMode.LIST);
        if (identifier == null) {
            List<Map<String, Object>> items = store.read(state -> {
                List<String> ids = new ArrayList<>(state.items.keySet());
                Collections.sort(ids);
                List<Map<String, Object>> rows = new ArrayList<>();
                for (String id : ids) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", id);
                    row.put("value", state.items.get(id));
                    rows.add(row);
                }
                return rows;
            });
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("items", items);
            sendJson(exchange, 200, out, null);
        } else {
            Integer value = store.read(state -> state.items.get(identifier));
            if (value == null) {
                throw new ApiException(404, "NOT_FOUND", "业务记录不存在");
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", identifier);
            out.put("value", value);
            sendJson(exchange, 200, out, null);
        }
    }

    private void handleItemUpdate(HttpExchange exchange, String rawQuery) throws ApiException, IOException {
        requireAdmin(exchange);
        String identifier = parseItemQuery(rawQuery, QueryMode.REQUIRED);
        Map<String, Object> obj = readJsonObject(exchange);
        int value = parseItemBody(obj);
        store.write(state -> {
            if (!state.items.containsKey(identifier)) {
                throw new ApiException(404, "NOT_FOUND", "业务记录不存在");
            }
            state.items.put(identifier, value);
            return null;
        });
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", identifier);
        out.put("value", value);
        sendJson(exchange, 200, out, null);
    }

    private void handleItemDelete(HttpExchange exchange, String rawQuery) throws ApiException, IOException {
        requireAdmin(exchange);
        String identifier = parseItemQuery(rawQuery, QueryMode.REQUIRED);
        store.write(state -> {
            if (!state.items.containsKey(identifier)) {
                throw new ApiException(404, "NOT_FOUND", "业务记录不存在");
            }
            state.items.remove(identifier);
            return null;
        });
        sendEmpty(exchange, 204);
    }

}
