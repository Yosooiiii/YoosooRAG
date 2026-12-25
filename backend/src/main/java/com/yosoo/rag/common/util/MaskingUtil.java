package com.yosoo.rag.common.util;

import org.springframework.util.StringUtils;

import java.util.regex.Pattern;

public final class MaskingUtil {

    private static final Pattern SENSITIVE_JSON_FIELD = Pattern.compile(
            "(\"(?:password|oldPassword|newPassword|secretKey|accessKey|apiKey|token)\"\\s*:\\s*\")([^\"]*)(\")",
            Pattern.CASE_INSENSITIVE
    );

    private MaskingUtil() {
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
