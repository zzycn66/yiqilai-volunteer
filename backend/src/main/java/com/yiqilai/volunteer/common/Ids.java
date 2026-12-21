package com.yiqilai.volunteer.common;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;

public final class Ids {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    private static final HexFormat HEX = HexFormat.of().withUpperCase();

    private Ids() {}

    /** e.g. R20261221A1B2C3D4E5F6 */
    public static String businessNo(String prefix, LocalDate beijingDate) {
        byte[] bytes = new byte[6];
        RANDOM.nextBytes(bytes);
        return prefix + DAY.format(beijingDate) + HEX.formatHex(bytes);
    }

    public static String secureToken(int bytes) {
        byte[] buf = new byte[bytes];
        RANDOM.nextBytes(buf);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
    }

    public static String secureHex(int bytes) {
        byte[] buf = new byte[bytes];
        RANDOM.nextBytes(buf);
        return HexFormat.of().formatHex(buf);
    }
}
