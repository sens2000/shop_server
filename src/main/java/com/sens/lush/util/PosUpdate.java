package com.sens.lush.util;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * POS 프로그램 업데이트 파일 (exe · pbd …) 보관.
 * <pre>
 *   폴더 : sens-pos.properties (server.properties) 의 pos.update.dir,  없으면 톰캣 폴더/pos_update
 *     stage/   관리 화면에서 올린 파일 (아직 배포 전)
 *     live/    지금 배포 중인 파일 (POS 가 /api/update · /api/update_file 로 받음)
 *     prev/    바로 전 배포 (되돌리기용)
 *   파일 이름 : 영문 · 숫자 · _ . - 만 (POS 폴더에 그대로 덮어씀, 하위 폴더 없음)
 * </pre>
 */
public final class PosUpdate {

    private PosUpdate() { }

    public static final long MAX_FILE = 300L * 1024 * 1024;   // 파일 하나 300MB
    private static final Pattern NAME = Pattern.compile("^[A-Za-z0-9_][A-Za-z0-9_.\\-]{0,79}$");

    public static File base() {
        String d = PosConf.get("pos.update.dir", "");
        if (d.isEmpty()) {
            String cb = System.getProperty("catalina.base");
            d = (cb != null ? cb : System.getProperty("user.home") + File.separator + "sens-pos") + File.separator + "pos_update";
        }
        File f = new File(d);
        if (!f.isDirectory()) f.mkdirs();
        return f;
    }

    public static File dir(String which) {
        File f = new File(base(), which);
        if (!f.isDirectory()) f.mkdirs();
        return f;
    }

    public static boolean okName(String n) {
        return n != null && NAME.matcher(n).matches() && !n.contains("..");
    }

    /** 폴더 안 파일 목록 : name · size · md5 · dt (이름 순) */
    public static List<Map<String, Object>> list(String which) {
        List<Map<String, Object>> r = new ArrayList<>();
        File[] fs = dir(which).listFiles(File::isFile);
        if (fs == null) return r;
        Arrays.sort(fs, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        for (File x : fs) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", x.getName());
            m.put("size", x.length());
            m.put("md5", md5(x));
            m.put("dt", f.format(new Date(x.lastModified())));
            r.add(m);
        }
        return r;
    }

    /** 올린 파일 저장 (stage).  같은 이름은 덮어씀 */
    public static long save(String name, InputStream in) throws IOException {
        if (!okName(name)) throw new IOException("파일 이름은 영문 · 숫자 · _ . - 만 쓸 수 있습니다 : " + name);
        File tmp = new File(dir("stage"), name + ".part"), dst = new File(dir("stage"), name);
        long n = 0;
        try (OutputStream out = new FileOutputStream(tmp)) {
            byte[] b = new byte[65536];
            int k;
            while ((k = in.read(b)) > 0) {
                n += k;
                if (n > MAX_FILE) throw new IOException("파일이 너무 큽니다 (300MB 까지)");
                out.write(b, 0, k);
            }
        } catch (IOException e) {
            tmp.delete();
            throw e;
        }
        if (dst.exists() && !dst.delete()) { tmp.delete(); throw new IOException("예전 파일을 지우지 못했습니다 : " + name); }
        if (!tmp.renameTo(dst)) { tmp.delete(); throw new IOException("파일을 저장하지 못했습니다 : " + name); }
        return n;
    }

    public static boolean remove(String which, String name) {
        return okName(name) && new File(dir(which), name).delete();
    }

    /** stage → live (live 는 prev 로).  stage 가 비어 있으면 false */
    public static synchronized boolean publish() throws IOException {
        File stage = dir("stage"), live = dir("live"), prev = dir("prev");
        File[] s = stage.listFiles(f -> f.isFile() && !f.getName().endsWith(".part"));
        if (s == null || s.length == 0) return false;
        clear(prev);
        File[] l = live.listFiles(File::isFile);
        if (l != null) for (File f : l) move(f, new File(prev, f.getName()));
        for (File f : s) move(f, new File(live, f.getName()));
        return true;
    }

    /** prev → live (되돌리기).  prev 가 비어 있으면 false */
    public static synchronized boolean rollback() throws IOException {
        File live = dir("live"), prev = dir("prev");
        File[] p = prev.listFiles(File::isFile);
        if (p == null || p.length == 0) return false;
        clear(live);
        for (File f : p) move(f, new File(live, f.getName()));
        return true;
    }

    public static File liveFile(String name) {
        if (!okName(name)) return null;
        File f = new File(dir("live"), name);
        return f.isFile() ? f : null;
    }

    private static void clear(File d) throws IOException {
        File[] l = d.listFiles(File::isFile);
        if (l != null) for (File f : l) if (!f.delete()) throw new IOException("지우지 못했습니다 : " + f);
    }

    private static void move(File a, File b) throws IOException {
        if (b.exists() && !b.delete()) throw new IOException("지우지 못했습니다 : " + b);
        if (a.renameTo(b)) return;
        // 다른 디스크면 복사 후 지움
        try (InputStream in = new FileInputStream(a); OutputStream out = new FileOutputStream(b)) {
            byte[] buf = new byte[65536];
            int k;
            while ((k = in.read(buf)) > 0) out.write(buf, 0, k);
        }
        if (!a.delete()) throw new IOException("옮긴 뒤 지우지 못했습니다 : " + a);
    }

    public static String md5(File f) {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest d = MessageDigest.getInstance("MD5");
            byte[] b = new byte[65536];
            int k;
            while ((k = in.read(b)) > 0) d.update(b, 0, k);
            StringBuilder s = new StringBuilder();
            for (byte x : d.digest()) s.append(String.format("%02x", x));
            return s.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
