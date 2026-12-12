package com.sens.lush.util;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * 주문관리 : 쇼핑몰 주문서 · 송장 · 맵핑 엑셀 읽기 → 줄마다 칸 글자 목록.
 * <pre>
 *   .xlsx · .xls (Apache POI, 비밀번호 걸린 파일도),  .csv (UTF-8 또는 CP949),
 *   엑셀 이름만 붙인 HTML 표 (일부 쇼핑몰이 이렇게 내려 줌)
 *   숫자 칸 : 일반 서식이면 그대로 (지수 표기 없이), 서식이 있으면 화면에 보이는 글자.  날짜 칸 : yyyy-MM-dd HH:mm:ss
 * </pre>
 */
public final class OmExcel {

    private OmExcel() { }

    /** 사람이 읽을 수 있는 오류 (화면에 그대로 보임) */
    public static final class Bad extends RuntimeException {
        public Bad(String m) { super(m); }
    }

    public static final int MAX_ROWS = 20000;

    /** sheetNo 는 1 부터.  password 가 비면 없음 */
    public static List<List<String>> read(byte[] b, String password, int sheetNo) {
        if (b == null || b.length == 0) throw new Bad("파일이 비어 있습니다");
        boolean ole = b.length > 8 && (b[0] & 0xFF) == 0xD0 && (b[1] & 0xFF) == 0xCF && (b[2] & 0xFF) == 0x11 && (b[3] & 0xFF) == 0xE0;
        boolean zip = b.length > 4 && b[0] == 'P' && b[1] == 'K';
        if (ole || zip) return poi(b, password, sheetNo);
        String t = text(b);
        if (Pattern.compile("<table", Pattern.CASE_INSENSITIVE).matcher(t).find()) return html(t);
        return csv(t);
    }

    // ------------------------------------------------------------ 엑셀
    private static List<List<String>> poi(byte[] b, String password, int sheetNo) {
        Workbook wb;
        try {
            wb = WorkbookFactory.create(new ByteArrayInputStream(b), password == null || password.isEmpty() ? null : password);
        } catch (EncryptedDocumentException e) {
            throw new Bad(password == null || password.isEmpty() ? "비밀번호가 걸린 엑셀입니다. 쇼핑몰 설정에 엑셀 비밀번호를 넣어 주세요"
                    : "엑셀 비밀번호가 맞지 않습니다");
        } catch (Exception e) {
            throw new Bad("엑셀 파일을 읽지 못했습니다 (" + e.getMessage() + ")");
        }
        try {
            int si = Math.max(1, sheetNo) - 1;
            if (si >= wb.getNumberOfSheets()) throw new Bad("엑셀에 " + sheetNo + "번째 시트가 없습니다");
            Sheet sh = wb.getSheetAt(si);
            DataFormatter fmt = new DataFormatter();
            SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
            List<List<String>> out = new ArrayList<>();
            int last = Math.min(sh.getLastRowNum(), MAX_ROWS);
            for (int r = 0; r <= last; r++) {
                Row row = sh.getRow(r);
                List<String> line = new ArrayList<>();
                if (row != null) {
                    int lc = row.getLastCellNum();
                    for (int c = 0; c < lc; c++) line.add(cell(row.getCell(c), fmt, df));
                }
                trimEnd(line);
                out.add(line);
            }
            return out;
        } finally {
            try { wb.close(); } catch (Exception ignored) { }
        }
    }

    private static String cell(Cell c, DataFormatter fmt, SimpleDateFormat df) {
        if (c == null) return "";
        CellType t = c.getCellType();
        if (t == CellType.FORMULA) t = c.getCachedFormulaResultType();
        try {
            switch (t) {
                case STRING: return clean(c.getStringCellValue());
                case BOOLEAN: return c.getBooleanCellValue() ? "TRUE" : "FALSE";
                case NUMERIC: {
                    if (DateUtil.isCellDateFormatted(c)) {
                        String s = df.format(c.getDateCellValue());
                        return s.endsWith(" 00:00:00") ? s.substring(0, 10) : s;
                    }
                    String f = c.getCellStyle() == null ? "General" : c.getCellStyle().getDataFormatString();
                    if (f == null || "General".equalsIgnoreCase(f) || "@".equals(f)) {
                        return BigDecimal.valueOf(c.getNumericCellValue()).stripTrailingZeros().toPlainString();
                    }
                    return clean(fmt.formatCellValue(c));
                }
                default: return "";
            }
        } catch (Exception e) {
            return clean(fmt.formatCellValue(c));
        }
    }

    // ------------------------------------------------------------ 글자 (CSV · HTML)
    private static String text(byte[] b) {
        int off = b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF ? 3 : 0;
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(b, off, b.length - off)).toString();
        } catch (CharacterCodingException e) {
            return new String(b, Charset.forName("MS949"));
        }
    }

    private static List<List<String>> csv(String t) {
        List<List<String>> out = new ArrayList<>();
        List<String> line = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        char sep = guessSep(t);
        boolean q = false;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (q) {
                if (ch == '"') {
                    if (i + 1 < t.length() && t.charAt(i + 1) == '"') { f.append('"'); i++; } else q = false;
                } else f.append(ch);
            } else if (ch == '"' && f.length() == 0) q = true;
            else if (ch == sep) { line.add(clean(f.toString())); f.setLength(0); }
            else if (ch == '\n' || ch == '\r') {
                if (ch == '\r' && i + 1 < t.length() && t.charAt(i + 1) == '\n') i++;
                line.add(clean(f.toString())); f.setLength(0);
                trimEnd(line);
                out.add(line);
                line = new ArrayList<>();
                if (out.size() > MAX_ROWS) break;
            } else f.append(ch);
        }
        if (f.length() > 0 || !line.isEmpty()) { line.add(clean(f.toString())); trimEnd(line); out.add(line); }
        return out;
    }

    private static char guessSep(String t) {
        int nl = t.indexOf('\n');
        String first = nl < 0 ? t : t.substring(0, nl);
        int tabs = first.length() - first.replace("\t", "").length(), commas = first.length() - first.replace(",", "").length();
        return tabs > commas ? '\t' : ',';
    }

    private static final Pattern TR = Pattern.compile("<tr[^>]*>(.*?)</tr>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern TD = Pattern.compile("<t[dh][^>]*>(.*?)</t[dh]>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static List<List<String>> html(String t) {
        List<List<String>> out = new ArrayList<>();
        Matcher mr = TR.matcher(t);
        while (mr.find() && out.size() <= MAX_ROWS) {
            List<String> line = new ArrayList<>();
            Matcher md = TD.matcher(mr.group(1));
            while (md.find()) {
                String v = md.group(1).replaceAll("(?i)<br\\s*/?>", " ").replaceAll("<[^>]+>", "");
                v = v.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&");
                line.add(clean(v));
            }
            trimEnd(line);
            out.add(line);
        }
        return out;
    }

    // ------------------------------------------------------------ 도우미
    static String clean(String s) {
        if (s == null) return "";
        return s.replace(' ', ' ').replace("\r", " ").replace("\n", " ").replace("\t", " ").trim();
    }

    private static void trimEnd(List<String> l) {
        while (!l.isEmpty() && l.get(l.size() - 1).isEmpty()) l.remove(l.size() - 1);
    }

    /** 칸 번호 (0 부터) → A, B, …, Z, AA */
    public static String colName(int i) {
        StringBuilder b = new StringBuilder();
        i++;
        while (i > 0) { int m = (i - 1) % 26; b.insert(0, (char) ('A' + m)); i = (i - 1) / 26; }
        return b.toString();
    }

    /** A → 0, AB → 27.  글자가 아니면 -1 */
    public static int colIndex(String s) {
        if (s == null) return -1;
        s = s.trim().toUpperCase();
        if (!s.matches("[A-Z]{1,3}")) return -1;
        int n = 0;
        for (char ch : s.toCharArray()) n = n * 26 + (ch - 'A' + 1);
        return n - 1;
    }

    /** 금액 · 수량 글자 → 숫자 (쉼표 · 원 · 공백 빼고).  숫자가 아니면 null */
    public static BigDecimal num(String s) {
        if (s == null) return null;
        String t = s.replaceAll("[,\\s원₩]", "");
        if (t.isEmpty() || !t.matches("-?\\d+(\\.\\d+)?")) return null;
        return new BigDecimal(t);
    }
}
