package com.yosoo.rag.common.util;

import org.springframework.util.StringUtils;

import java.util.regex.Pattern;

public final class MaskingUtil {

    private static final Pattern SENSITIVE_JSON_FIELD = Pattern.compile(
            "(\"(?:password|oldPassword|newPassword|secretKey|accessKey|apiKey|token)\"\\s*:\\s*\")([^\"]*)(\")",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern CN_ID_CARD = Pattern.compile("(?<!\\d)([1-9]\\d{5})(\\d{8})(\\d{3}[0-9Xx])(?!\\d)");
    private static final Pattern CN_PHONE = Pattern.compile("(?<!\\d)(1[3-9]\\d)(\\d{4})(\\d{4})(?!\\d)");
    private static final Pattern BANK_CARD = Pattern.compile("(?<!\\d)(\\d{4})\\d{8,11}(\\d{4})(?!\\d)");

    private MaskingUtil() {
    }

    public static String maskPii(String text) {
        if (!StringUtils.hasText(text)) {
            return text;
        }
        String masked = CN_ID_CARD.matcher(text).replaceAll("$1********$3");
        masked = BANK_CARD.matcher(masked).replaceAll("$1********$2");
        masked = CN_PHONE.matcher(masked).replaceAll("$1****$3");
        return masked;
    }

    public static String maskSecret(String val) {
        if (!StringUtils.hasText(val)) {
            return "";
        }
        String trimmed = val.trim();
        if (trimmed.length() <= 4) {
            return "****";
        }
        return trimmed.substring(0, 2) + "****" + trimmed.substring(trimmed.length() - 2);
    }

    public static String maskJson(String json) {
        if (!StringUtils.hasText(json)) {
            return json;
        }
        return SENSITIVE_JSON_FIELD.matcher(json).replaceAll("$1****$3");
    }
}
