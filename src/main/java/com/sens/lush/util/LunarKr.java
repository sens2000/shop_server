package com.sens.lush.util;

import java.time.LocalDate;

/**
 * 음력 → 양력 (한국 천문연구원 기준 만세력, 음력 1900 ~ 2049년)
 *   표는 korean-lunar-calendar (KASI 자료) 로 만듦.  NY = 음력 1월 1일의 양력 (1970-01-01 부터 날 수),
 *   INFO = 아래 13비트 : 그해 달 차례 (윤달 포함) 마다 30일이면 1, 29일이면 0,  16비트 위 : 윤달 (없으면 0)
 */
public final class LunarKr {
    private LunarKr() { }
    public static final int MIN = 1900, MAX = 2049;
    private static final int[] NY = {
        -25537, -25153, -24799, -24444, -24061, -23707, -23352, -22968, -22614, -22259,
        -21875, -21521, -21137, -20783, -20429, -20045, -19690, -19336, -18952, -18597,
        -18213, -17859, -17505, -17121, -16767, -16413, -16028, -15674, -15319, -14935,
        -14581, -14198, -13844, -13489, -13105, -12750, -12396, -12012, -11658, -11274,
        -10920, -10566, -10182, -9827, -9472, -9088, -8734, -8380, -7996, -7642,
        -7258, -6904, -6549, -6165, -5810, -5456, -5072, -4718, -4334, -3980,
        -3626, -3242, -2887, -2533, -2149, -1794, -1440, -1057, -702, -318,
        36, 391, 775, 1129, 1483, 1867, 2221, 2605, 2959, 3314,
        3698, 4053, 4407, 4791, 5145, 5529, 5883, 6237, 6622, 6976,
        7331, 7715, 8069, 8423, 8806, 9161, 9545, 9900, 10254, 10638,
        10992, 11346, 11730, 12084, 12439, 12823, 13177, 13562, 13916, 14270,
        14654, 15008, 15362, 15746, 16101, 16485, 16839, 17194, 17578, 17932,
        18286, 18670, 19024, 19379, 19763, 20117, 20501, 20856, 21210, 21593,
        21948, 22302, 22686, 23041, 23425, 23779, 24133, 24517, 24871, 25225,
        25609, 25964, 26319, 26703, 27057, 27441, 27795, 28149, 28533, 28887
    };
    private static final int[] INFO = {
        0x816D2, 0x00752, 0x00EA5, 0x5164A, 0x0064B, 0x00A9B, 0x41556, 0x0056A, 0x00B59, 0x21752,
        0x00752, 0x61B25, 0x00B25, 0x00A4B, 0x5129B, 0x00AAD, 0x0056A, 0x20B69, 0x00BA9, 0x71B52,
        0x00D92, 0x00D25, 0x51A4D, 0x00956, 0x002B5, 0x415AD, 0x006D4, 0x00DA9, 0x21D92, 0x00E92,
        0x60D26, 0x00527, 0x00A57, 0x512B6, 0x00ADA, 0x006D4, 0x30EA9, 0x00749, 0x71693, 0x00A93,
        0x0052B, 0x60A5B, 0x0096D, 0x00B6A, 0x41B54, 0x00BA4, 0x00B49, 0x21A93, 0x00A95, 0x7152B,
        0x0052D, 0x00AAD, 0x5156A, 0x00DB2, 0x00DA4, 0x31D49, 0x00D4A, 0x81A95, 0x00A96, 0x00556,
        0x60AB5, 0x00AD5, 0x006D2, 0x40EA5, 0x00EA5, 0x00E4A, 0x30C96, 0x00A9B, 0x71556, 0x0056A,
        0x00B59, 0x51752, 0x00752, 0x00725, 0x4164B, 0x00A4B, 0x812AB, 0x002AD, 0x0056B, 0x60B69,
        0x00DA9, 0x00D92, 0x41B25, 0x00D25, 0xA1A4D, 0x00A56, 0x002B6, 0x615AD, 0x006D4, 0x00DA9,
        0x51D92, 0x00E92, 0x00D26, 0x30A56, 0x00A57, 0x812B6, 0x00B5A, 0x006D4, 0x50EC9, 0x00749,
        0x00693, 0x41527, 0x0052B, 0x00A5B, 0x2155A, 0x0036A, 0x71B55, 0x00BA4, 0x00B49, 0x51A93,
        0x00A95, 0x0052D, 0x30A5D, 0x00AAD, 0x915AA, 0x005D2, 0x00DA5, 0x51D4A, 0x00D4A, 0x00A95,
        0x4152D, 0x00556, 0x00AB5, 0x215AA, 0x006D2, 0x60EA5, 0x00EA5, 0x00E4A, 0x50C96, 0x00C9B,
        0x0055A, 0x30AD5, 0x00B69, 0xB1752, 0x00752, 0x00B25, 0x6164B, 0x00A4B, 0x004AB, 0x5055B,
        0x0056D, 0x00B69, 0x21B52, 0x00D92, 0x71D25, 0x00D25, 0x00A4D, 0x514AD, 0x002B6, 0x005B5
    };

    /** 음력 (윤달 아님) → 양력.  없는 30일은 그달 마지막 날 (29일).  범위 밖이면 null */
    public static LocalDate toSolar(int y, int m, int d) { return toSolar(y, m, d, false); }

    public static LocalDate toSolar(int y, int m, int d, boolean leap) {
        if (y < MIN || y > MAX || m < 1 || m > 12 || d < 1 || d > 30) return null;
        int inf = INFO[y - MIN], lp = inf >>> 16;
        if (leap && lp != m) leap = false;   // 그해 윤달이 아니면 평달로
        long day = NY[y - MIN];
        int idx = 0;
        for (int k = 1; k <= 12; k++) {
            int len = (inf >>> idx & 1) == 1 ? 30 : 29;
            if (k == m && !leap) return LocalDate.ofEpochDay(day + Math.min(d, len) - 1);
            day += len; idx++;
            if (k == lp) {
                len = (inf >>> idx & 1) == 1 ? 30 : 29;
                if (k == m) return LocalDate.ofEpochDay(day + Math.min(d, len) - 1);
                day += len; idx++;
            }
        }
        return null;
    }

    /**
     * 음력 생일 (MMDD) 이 양력 sy 년에 오는 날.  음력 sy 년 생일이 양력 다음 해로 넘어가면 (늦은 음력 달) 음력 sy - 1 년 생일을 씀.
     *   못 구하면 null
     */
    public static LocalDate birthInYear(String md, int sy) {
        if (md == null || !md.matches("\\d{4}")) return null;
        int m = Integer.parseInt(md.substring(0, 2)), d = Integer.parseInt(md.substring(2));
        LocalDate a = toSolar(sy, m, d);
        if (a != null && a.getYear() == sy) return a;
        LocalDate b = toSolar(sy - 1, m, d);
        if (b != null && b.getYear() == sy) return b;
        return a;
    }

    /** 양력 sy 년의 음력 생일을 MMDD 로.  못 구하면 null */
    public static String solarMd(String md, int sy) {
        LocalDate x = birthInYear(md, sy);
        return x == null ? null : String.format("%02d%02d", x.getMonthValue(), x.getDayOfMonth());
    }
}
