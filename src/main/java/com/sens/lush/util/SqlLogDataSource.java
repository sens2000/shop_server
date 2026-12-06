package com.sens.lush.util;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.logging.Logger;
import javax.sql.DataSource;

/**
 * SQL 로그 : DataSource 를 감싸서 실행한 모든 SQL 을 파일로 남김 (JdbcTemplate · MyBatis · 트랜잭션 모두 같은 연결을 쓰므로 빠짐없이)
 *
 *   root-context.xml :  <bean id="dataSourceSensdb" class="com.sens.lush.util.SqlLogDataSource">
 *                           <constructor-arg value="SENSDB"/> <constructor-arg ref="dataSourceSensdbRaw"/> </bean>
 *
 *   파일 : {sql.log.dir}/sql_YYYYMMDD.log  (UTF-8, 하루 한 파일, sql.log.days 일 지나면 지움)
 *   한 줄 : 시각 | DB | 걸린 ms | 결과 (행 수 · SELECT · 오류) | 스레드 | 값을 채운 SQL
 *
 *   설정 (sens-pos.properties 또는 C:/sens-pos/server.properties)
 *     sql.log=Y            N 이면 남기지 않음
 *     sql.log.dir=         비우면 톰캣 logs 폴더 ({catalina.base}/logs)
 *     sql.log.days=30      보관 일수
 *     sql.log.slow_ms=0    이 ms 이상 걸린 것만 (0 = 전부)
 *     sql.log.select=Y     N 이면 SELECT 는 빼고 INSERT · UPDATE · DELETE 등만
 *
 *   파일 쓰기는 별도 스레드가 하므로 요청 속도에는 거의 영향 없음.  긴 값 (200자 넘는 문자 · 바이너리) 은 줄여서 남김.
 */
public class SqlLogDataSource implements DataSource {

    private final String name;
    private final DataSource target;

    public SqlLogDataSource(String name, DataSource target) {
        this.name = name;
        this.target = target;
    }

    public DataSource getTarget() { return target; }

    @Override public Connection getConnection() throws SQLException { return wrap(target.getConnection()); }
    @Override public Connection getConnection(String u, String p) throws SQLException { return wrap(target.getConnection(u, p)); }
    @Override public PrintWriter getLogWriter() throws SQLException { return target.getLogWriter(); }
    @Override public void setLogWriter(PrintWriter out) throws SQLException { target.setLogWriter(out); }
    @Override public void setLoginTimeout(int seconds) throws SQLException { target.setLoginTimeout(seconds); }
    @Override public int getLoginTimeout() throws SQLException { return target.getLoginTimeout(); }
    @Override public Logger getParentLogger() throws SQLFeatureNotSupportedException { return target.getParentLogger(); }
    @Override public <T> T unwrap(Class<T> iface) throws SQLException {
        if (iface.isInstance(this)) return iface.cast(this);
        return target.unwrap(iface);
    }
    @Override public boolean isWrapperFor(Class<?> iface) throws SQLException {
        return iface.isInstance(this) || target.isWrapperFor(iface);
    }

    // ------------------------------------------------------------------ 연결 · 문장 감싸기
    private Connection wrap(Connection c) {
        if (!Writer.enabled()) return c;
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] { Connection.class }, new ConnH(c));
    }

    private final class ConnH implements InvocationHandler {
        private final Connection c;
        ConnH(Connection c) { this.c = c; }

        @Override public Object invoke(Object proxy, Method m, Object[] a) throws Throwable {
            String n = m.getName();
            Object r;
            try {
                r = m.invoke(c, a);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
            if (r instanceof CallableStatement && a != null && a.length > 0 && a[0] instanceof String)
                return stmt(r, CallableStatement.class, (String) a[0]);
            if (r instanceof PreparedStatement && a != null && a.length > 0 && a[0] instanceof String)
                return stmt(r, PreparedStatement.class, (String) a[0]);
            if (r instanceof Statement && "createStatement".equals(n))
                return stmt(r, Statement.class, null);
            if ("unwrap".equals(n) && a != null && a[0] == Connection.class) return proxy;
            return r;
        }
    }

    private Object stmt(Object s, Class<?> type, String sql) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, new StmtH((Statement) s, sql));
    }

    private final class StmtH implements InvocationHandler {
        private final Statement s;
        private final String sql;
        private final Map<Integer, Object> params = new TreeMap<>();
        private int batch = 0;

        StmtH(Statement s, String sql) { this.s = s; this.sql = sql; }

        @Override public Object invoke(Object proxy, Method m, Object[] a) throws Throwable {
            String n = m.getName();
            // 값 기억 : setString(1, "x") 등
            if (n.startsWith("set") && a != null && a.length >= 2 && a[0] instanceof Integer) {
                params.put((Integer) a[0], "setNull".equals(n) ? null : a[1]);
            } else if ("clearParameters".equals(n)) {
                params.clear();
            }
            boolean exec = n.startsWith("execute");
            String run = sql;
            if (exec && a != null && a.length > 0 && a[0] instanceof String) run = (String) a[0];   // Statement.execute(sql)
            if ("addBatch".equals(n)) {
                batch++;
                if (a != null && a.length > 0 && a[0] instanceof String) Writer.put(name, 0, "배치", (String) a[0], null);
            }
            long t0 = System.nanoTime();
            Object r;
            try {
                r = m.invoke(s, a);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                if (exec) Writer.put(name, (System.nanoTime() - t0) / 1000000L, "오류 " + cause.getMessage(), run, params);
                throw cause;
            }
            if (exec) {
                long ms = (System.nanoTime() - t0) / 1000000L;
                String res;
                if (r instanceof ResultSet) res = "SELECT";
                else if (r instanceof Integer) res = r + "행";
                else if (r instanceof int[]) res = "배치 " + ((int[]) r).length + "건";
                else if (r instanceof Boolean) res = ((Boolean) r) ? "SELECT" : safeCount();
                else res = "";
                if ("executeBatch".equals(n)) { res = "배치 " + batch + "건"; batch = 0; }
                Writer.put(name, ms, res, run, params);
            }
            if ("unwrap".equals(n) && a != null && (a[0] == Statement.class || a[0] == PreparedStatement.class)) return proxy;
            return r;
        }

        private String safeCount() {
            try { return s.getUpdateCount() + "행"; } catch (Exception e) { return ""; }
        }
    }

    // ------------------------------------------------------------------ 파일 쓰기 (별도 스레드)
    /** 로그 파일 경로 (아직 안 썼으면 쓸 곳), 쓰기 오류 */
    public static String logFile() { return Writer.file.isEmpty() ? new File(Writer.dir(), "sql_" + LocalDate.now(PosConf.KST).format(Writer.DAY) + ".log").getAbsolutePath() : Writer.file; }
    public static String logError() { return Writer.err; }

    /** 최근 SQL 로그 (최신이 위, max 줄).  관리 화면 /admin/sqllog 에서 씀 */
    public static java.util.List<String> recent(int max) {
        java.util.List<String> l = new java.util.ArrayList<>();
        synchronized (Writer.RECENT) {
            java.util.Iterator<String> it = Writer.RECENT.descendingIterator();
            while (it.hasNext() && l.size() < max) l.add(it.next());
        }
        return l;
    }

    static final class Writer {
        private static final LinkedBlockingQueue<String> Q = new LinkedBlockingQueue<>(200000);
        private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
        static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
        private static volatile Thread thread;
        private static volatile long dropped = 0;

        static boolean enabled() { return !"N".equalsIgnoreCase(PosConf.get("sql.log", "Y")); }

        static volatile String file = "", err = "";   // 지금 쓰는 파일 · 마지막 쓰기 오류 (관리 화면 표시)

        /** 최근 SQL 로그 줄 (최대 2000, 오래된 것부터) */
        static final java.util.ArrayDeque<String> RECENT = new java.util.ArrayDeque<>();

        static void put(String db, long ms, String res, String sql, Map<Integer, Object> params) {
            if (sql == null) return;
            long slow = num(PosConf.get("sql.log.slow_ms", "0"));
            if (ms < slow) return;
            String t = sql.trim();
            if ("N".equalsIgnoreCase(PosConf.get("sql.log.select", "Y")) && t.regionMatches(true, 0, "SELECT", 0, 6) && "SELECT".equals(res)) return;
            String line = LocalDateTime.now(PosConf.KST).format(TS) + " | " + db + " | " + ms + "ms | " + res + " | "
                    + Thread.currentThread().getName() + " | " + fill(t.replaceAll("\\s+", " "), params);
            if (!Q.offer(line)) dropped++;
            start();
        }

        private static synchronized void start() {
            if (thread != null && thread.isAlive()) return;
            thread = new Thread(Writer::loop, "sql-log");
            thread.setDaemon(true);
            thread.start();
        }

        private static void loop() {
            String day = null;
            PrintWriter out = null;
            while (true) {
                try {
                    String line = Q.take();
                    String today = LocalDate.now(PosConf.KST).format(DAY);
                    if (!today.equals(day) || out == null) {
                        if (out != null) out.close();
                        File dir = dir();
                        dir.mkdirs();
                        File f = new File(dir, "sql_" + today + ".log");
                        out = new PrintWriter(new OutputStreamWriter(new FileOutputStream(f, true), StandardCharsets.UTF_8));
                        day = today;
                        file = f.getAbsolutePath();
                        err = "";
                        System.out.println("[SQL] 로그 파일 : " + file);
                        clean(dir);
                    }
                    if (dropped > 0) {
                        out.println("---- 로그가 밀려 " + dropped + "줄을 버림 ----");
                        dropped = 0;
                    }
                    out.println(line);
                    if (Q.isEmpty()) out.flush();
                    // 화면 보기용 최근 줄 (관리 화면 /admin/sqllog) · 톰캣 콘솔
                    synchronized (RECENT) {
                        RECENT.addLast(line);
                        while (RECENT.size() > 2000) RECENT.removeFirst();
                    }
                    if ("Y".equalsIgnoreCase(PosConf.get("sql.log.console", "Y")))
                        System.out.println("[SQL] " + (line.length() > 3000 ? line.substring(0, 3000) + " …" : line));
                } catch (InterruptedException e) {
                    if (out != null) out.close();
                    return;
                } catch (Exception e) {
                    // 파일을 못 쓰면 잠깐 쉬고 다시 (서버 동작에는 영향 없음).  이유는 콘솔 · 관리 화면에
                    String m = "SQL 로그 파일을 쓰지 못함 (" + dir().getAbsolutePath() + ") : " + e;
                    if (!m.equals(err)) System.out.println("[SQL] " + m);
                    err = m;
                    try { Thread.sleep(5000); } catch (InterruptedException ie) { return; }
                    if (out != null) out.close();
                    out = null;
                }
            }
        }

        static File dir() {
            String d = PosConf.get("sql.log.dir", "");
            if (d.isEmpty()) {
                String base = System.getProperty("catalina.base");
                d = (base == null ? System.getProperty("java.io.tmpdir") : base) + File.separator + "logs";
            }
            return new File(d);
        }

        private static void clean(File dir) {
            long days = num(PosConf.get("sql.log.days", "30"));
            if (days <= 0) return;
            String keep = LocalDate.now(PosConf.KST).minusDays(days).format(DAY);
            File[] fs = dir.listFiles((x, nm) -> nm.startsWith("sql_") && nm.endsWith(".log"));
            if (fs == null) return;
            for (File f : fs) {
                String nm = f.getName();
                if (nm.length() >= 16 && nm.substring(4, 12).compareTo(keep) < 0) f.delete();
            }
        }

        private static long num(String s) {
            try { return Long.parseLong(s.trim()); } catch (Exception e) { return 0; }
        }

        /** ? 자리에 값을 채운 SQL (따옴표 안의 ? 는 그대로) */
        static String fill(String sql, Map<Integer, Object> params) {
            if (params == null || params.isEmpty()) return sql;
            StringBuilder b = new StringBuilder(sql.length() + 64);
            boolean q = false;
            int idx = 0;
            for (int i = 0; i < sql.length(); i++) {
                char ch = sql.charAt(i);
                if (ch == '\'') q = !q;
                if (ch == '?' && !q) {
                    idx++;
                    b.append(params.containsKey(idx) ? lit(params.get(idx)) : "?");
                } else {
                    b.append(ch);
                }
            }
            return b.toString();
        }

        private static String lit(Object v) {
            if (v == null) return "NULL";
            if (v instanceof Number || v instanceof Boolean) return v.toString();
            if (v instanceof byte[]) return "<바이너리 " + ((byte[]) v).length + "바이트>";
            String s = v.toString();
            if (s.length() > 200) s = s.substring(0, 200) + "…(" + s.length() + "자)";
            return "'" + s.replace("'", "''").replace("\r", " ").replace("\n", " ") + "'";
        }
    }
}
