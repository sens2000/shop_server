package com.sens.lush.util;

import java.math.BigDecimal;
import java.util.*;

/** 작은 JSON 파서 · 출력기 (외부 라이브러리 없음).  객체 → LinkedHashMap, 배열 → ArrayList, 숫자 → BigDecimal */
public final class PosJson {
    private final String s;
    private int p;

    private PosJson(String s) { this.s = s; }

    public static Object parse(String text) {
        PosJson j = new PosJson(text);
        j.ws();
        Object v = j.value();
        j.ws();
        if (j.p != j.s.length()) throw j.err("JSON 뒤에 남는 문자");
        return v;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> obj(String text) {
        Object o = parse(text);
        if (!(o instanceof Map)) throw new IllegalArgumentException("JSON 객체가 아닙니다");
        return (Map<String, Object>) o;
    }

    private IllegalArgumentException err(String m) { return new IllegalArgumentException(m + " (위치 " + p + ")"); }

    private void ws() { while (p < s.length() && Character.isWhitespace(s.charAt(p))) p++; }

    private Object value() {
        if (p >= s.length()) throw err("JSON 이 끝났습니다");
        char c = s.charAt(p);
        switch (c) {
            case '{': return object();
            case '[': return array();
            case '"': return string();
            case 't': lit("true"); return Boolean.TRUE;
            case 'f': lit("false"); return Boolean.FALSE;
            case 'n': lit("null"); return null;
            default: return number();
        }
    }

    private void lit(String w) {
        if (!s.startsWith(w, p)) throw err("알 수 없는 값");
        p += w.length();
    }

    private Map<String, Object> object() {
        Map<String, Object> m = new LinkedHashMap<>();
        p++; ws();
        if (p < s.length() && s.charAt(p) == '}') { p++; return m; }
        while (true) {
            ws();
            if (p >= s.length() || s.charAt(p) != '"') throw err("키가 필요합니다");
            String k = string();
            ws();
            if (p >= s.length() || s.charAt(p) != ':') throw err("':' 가 필요합니다");
            p++; ws();
            m.put(k, value());
            ws();
            if (p >= s.length()) throw err("객체가 닫히지 않았습니다");
            char c = s.charAt(p++);
            if (c == '}') return m;
            if (c != ',') throw err("',' 또는 '}' 가 필요합니다");
        }
    }

    private List<Object> array() {
        List<Object> a = new ArrayList<>();
        p++; ws();
        if (p < s.length() && s.charAt(p) == ']') { p++; return a; }
        while (true) {
            ws();
            a.add(value());
            ws();
            if (p >= s.length()) throw err("배열이 닫히지 않았습니다");
            char c = s.charAt(p++);
            if (c == ']') return a;
            if (c != ',') throw err("',' 또는 ']' 가 필요합니다");
        }
    }

    private String string() {
        StringBuilder b = new StringBuilder();
        p++;
        while (true) {
            if (p >= s.length()) throw err("문자열이 닫히지 않았습니다");
            char c = s.charAt(p++);
            if (c == '"') return b.toString();
            if (c != '\\') { b.append(c); continue; }
            if (p >= s.length()) throw err("잘못된 escape");
            char e = s.charAt(p++);
            switch (e) {
                case '"': b.append('"'); break;
                case '\\': b.append('\\'); break;
                case '/': b.append('/'); break;
                case 'b': b.append('\b'); break;
                case 'f': b.append('\f'); break;
                case 'n': b.append('\n'); break;
                case 'r': b.append('\r'); break;
                case 't': b.append('\t'); break;
                case 'u':
                    if (p + 4 > s.length()) throw err("잘못된 \\u");
                    b.append((char) Integer.parseInt(s.substring(p, p + 4), 16));
                    p += 4;
                    break;
                default: throw err("잘못된 escape");
            }
        }
    }

    private BigDecimal number() {
        int st = p;
        while (p < s.length() && "+-0123456789.eE".indexOf(s.charAt(p)) >= 0) p++;
        if (st == p) throw err("값이 필요합니다");
        try { return new BigDecimal(s.substring(st, p)); } catch (NumberFormatException x) { throw err("잘못된 숫자"); }
    }

    // ------------------------------------------------------------ 출력
    public static String str(Object v) {
        StringBuilder b = new StringBuilder();
        write(b, v);
        return b.toString();
    }

    @SuppressWarnings("unchecked")
    private static void write(StringBuilder b, Object v) {
        if (v == null) { b.append("null"); return; }
        if (v instanceof String) { quote(b, (String) v); return; }
        if (v instanceof BigDecimal) { b.append(((BigDecimal) v).toPlainString()); return; }
        if (v instanceof Number || v instanceof Boolean) { b.append(v); return; }
        if (v instanceof java.sql.Timestamp) { quote(b, String.valueOf(v).replaceFirst("\\.\\d+$", "")); return; }
        if (v instanceof java.time.LocalDateTime) { quote(b, String.valueOf(v).replace('T', ' ').replaceFirst("\\.\\d+$", "")); return; }
        if (v instanceof Map) {
            b.append('{');
            boolean first = true;
            for (Map.Entry<String, Object> e : ((Map<String, Object>) v).entrySet()) {
                if (!first) b.append(',');
                first = false;
                quote(b, e.getKey());
                b.append(':');
                write(b, e.getValue());
            }
            b.append('}');
            return;
        }
        if (v instanceof Collection) {
            b.append('[');
            boolean first = true;
            for (Object o : (Collection<Object>) v) {
                if (!first) b.append(',');
                first = false;
                write(b, o);
            }
            b.append(']');
            return;
        }
        quote(b, String.valueOf(v));
    }

    /** 한글 · 중국어는 그대로 (UTF-8), 따옴표 · 역슬래시 · 제어문자만 escape */
    public static void quote(StringBuilder b, String s) {
        b.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        b.append('"');
    }

    /** 응답용 : PosJson.map("ok", 1, "msg", "...") */
    public static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }
}
