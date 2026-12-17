package lab5;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 严格 JSON 解析与输出：拒绝重复字段、非法常量与未转义控制字符。 */
final class Json {
    private Json() {
    }

    static final class JsonNumber {
        final String text;

        JsonNumber(String text) {
            this.text = text;
        }

        @Override
        public String toString() {
            return text;
        }
    }

    static final class ParseException extends Exception {
        private static final long serialVersionUID = 1L;

        ParseException(String message) {
            super(message);
        }
    }

    static Object parse(String text) throws ParseException {
        Parser parser = new Parser(text);
        parser.skipWhitespace();
        Object value = parser.parseValue(0);
        parser.skipWhitespace();
        if (!parser.atEnd()) {
            throw new ParseException("trailing content");
        }
        return value;
    }

    private static final class Parser {
        private final String text;
        private int index = 0;

        Parser(String text) {
            this.text = text;
        }

        boolean atEnd() {
            return index >= text.length();
        }

        void skipWhitespace() {
            while (!atEnd()) {
                char c = text.charAt(index);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                    index++;
                } else {
                    break;
                }
            }
        }

        Object parseValue(int depth) throws ParseException {
            if (depth > 64) {
                throw new ParseException("too deep");
            }
            skipWhitespace();
            if (atEnd()) {
                throw new ParseException("unexpected end");
            }
            char c = text.charAt(index);
            if (c == '{') {
                return parseObject(depth);
            }
            if (c == '[') {
                return parseArray(depth);
            }
            if (c == '"') {
                return parseString();
            }
            if (c == 't') {
                expectLiteral("true");
                return Boolean.TRUE;
            }
            if (c == 'f') {
                expectLiteral("false");
                return Boolean.FALSE;
            }
            if (c == 'n') {
                expectLiteral("null");
                return null;
            }
            if (c == '-' || isDigit(c)) {
                return parseNumber();
            }
            throw new ParseException("unexpected character");
        }

        private static boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }

        void expectLiteral(String literal) throws ParseException {
            if (!text.startsWith(literal, index)) {
                throw new ParseException("bad literal");
            }
            index += literal.length();
        }

        Map<String, Object> parseObject(int depth) throws ParseException {
            index++;
            Map<String, Object> map = new LinkedHashMap<>();
            skipWhitespace();
            if (!atEnd() && text.charAt(index) == '}') {
                index++;
                return map;
            }
            while (true) {
                skipWhitespace();
                if (atEnd() || text.charAt(index) != '"') {
                    throw new ParseException("expected key");
                }
                String key = parseString();
                if (map.containsKey(key)) {
                    throw new ParseException("duplicate key");
                }
                skipWhitespace();
                if (atEnd() || text.charAt(index) != ':') {
                    throw new ParseException("expected colon");
                }
                index++;
                Object value = parseValue(depth + 1);
                map.put(key, value);
                skipWhitespace();
                if (atEnd()) {
                    throw new ParseException("unterminated object");
                }
                char c = text.charAt(index);
                if (c == ',') {
                    index++;
                    continue;
                }
                if (c == '}') {
                    index++;
                    return map;
                }
                throw new ParseException("expected comma or brace");
            }
        }

        List<Object> parseArray(int depth) throws ParseException {
            index++;
            List<Object> list = new ArrayList<>();
            skipWhitespace();
            if (!atEnd() && text.charAt(index) == ']') {
                index++;
                return list;
            }
            while (true) {
                list.add(parseValue(depth + 1));
                skipWhitespace();
                if (atEnd()) {
                    throw new ParseException("unterminated array");
                }
                char c = text.charAt(index);
                if (c == ',') {
                    index++;
                    continue;
                }
                if (c == ']') {
                    index++;
                    return list;
                }
                throw new ParseException("expected comma or bracket");
            }
        }

        String parseString() throws ParseException {
            index++;
            StringBuilder sb = new StringBuilder();
            while (true) {
                if (atEnd()) {
                    throw new ParseException("unterminated string");
                }
                char c = text.charAt(index++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c < 0x20) {
                    throw new ParseException("unescaped control character");
                }
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                if (atEnd()) {
                    throw new ParseException("bad escape");
                }
                char escape = text.charAt(index++);
                switch (escape) {
                    case '"':
                        sb.append('"');
                        break;
                    case '\\':
                        sb.append('\\');
                        break;
                    case '/':
                        sb.append('/');
                        break;
                    case 'b':
                        sb.append('\b');
                        break;
                    case 'f':
                        sb.append('\f');
                        break;
                    case 'n':
                        sb.append('\n');
                        break;
                    case 'r':
                        sb.append('\r');
                        break;
                    case 't':
                        sb.append('\t');
                        break;
                    case 'u':
                        if (index + 4 > text.length()) {
                            throw new ParseException("bad unicode escape");
                        }
                        int code = 0;
                        for (int i = 0; i < 4; i++) {
                            int digit = Character.digit(text.charAt(index++), 16);
                            if (digit < 0) {
                                throw new ParseException("bad hex");
                            }
                            code = (code << 4) | digit;
                        }
                        sb.append((char) code);
                        break;
                    default:
                        throw new ParseException("bad escape");
                }
            }
        }

        JsonNumber parseNumber() throws ParseException {
            int start = index;
            if (text.charAt(index) == '-') {
                index++;
            }
            if (atEnd()) {
                throw new ParseException("bad number");
            }
            char c = text.charAt(index);
            if (c == '0') {
                index++;
            } else if (c >= '1' && c <= '9') {
                index++;
                while (!atEnd() && isDigit(text.charAt(index))) {
                    index++;
                }
            } else {
                throw new ParseException("bad number");
            }
            if (!atEnd() && text.charAt(index) == '.') {
                index++;
                int digitsStart = index;
                while (!atEnd() && isDigit(text.charAt(index))) {
                    index++;
                }
                if (index == digitsStart) {
                    throw new ParseException("bad fraction");
                }
            }
            if (!atEnd() && (text.charAt(index) == 'e' || text.charAt(index) == 'E')) {
                index++;
                if (!atEnd() && (text.charAt(index) == '+' || text.charAt(index) == '-')) {
                    index++;
                }
                int expStart = index;
                while (!atEnd() && isDigit(text.charAt(index))) {
                    index++;
                }
                if (index == expStart) {
                    throw new ParseException("bad exponent");
                }
            }
            return new JsonNumber(text.substring(start, index));
        }
    }

    static String stringify(Object value) {
        StringBuilder sb = new StringBuilder();
        writeValue(sb, value);
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private static void writeValue(StringBuilder sb, Object value) {
        if (value == null) {
            sb.append("null");
        } else if (value instanceof String) {
            writeString(sb, (String) value);
        } else if (value instanceof Boolean) {
            sb.append(((Boolean) value).booleanValue() ? "true" : "false");
        } else if (value instanceof Integer || value instanceof Long) {
            sb.append(value.toString());
        } else if (value instanceof JsonNumber) {
            sb.append(((JsonNumber) value).text);
        } else if (value instanceof Map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                writeString(sb, String.valueOf(entry.getKey()));
                sb.append(':');
                writeValue(sb, entry.getValue());
            }
            sb.append('}');
        } else if (value instanceof List) {
            sb.append('[');
            boolean first = true;
            for (Object item : (List<Object>) value) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                writeValue(sb, item);
            }
            sb.append(']');
        } else {
            throw new IllegalArgumentException("unsupported JSON value: " + value.getClass());
        }
    }

    private static void writeString(StringBuilder sb, String value) {
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }
}
