package com.yosoo.rag.common.util;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.util.StringUtils;

public final class IpUaUtil {

    private IpUaUtil() {
    }

    public static String getClientIp(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String ip = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(ip) && !"unknown".equalsIgnoreCase(ip)) {
            int comma = ip.indexOf(',');
            ip = comma > 0 ? ip.substring(0, comma).trim() : ip.trim();
            return normalizeLocal(ip);
        }
        ip = request.getHeader("X-Real-IP");
        if (StringUtils.hasText(ip) && !"unknown".equalsIgnoreCase(ip)) {
            return normalizeLocal(ip.trim());
        }
        return normalizeLocal(request.getRemoteAddr());
    }

    public static String parseBrowser(String ua) {
        if (!StringUtils.hasText(ua)) {
            return "Unknown";
        }
        String lower = ua.toLowerCase();
        if (lower.contains("postmanruntime") || lower.contains("postman")) {
            return "Postman";
        }
        if (lower.contains("edg/") || lower.contains("edge/")) {
            return "Edge";
        }
        if (lower.contains("chrome/") && !lower.contains("chromium")) {
            return "Chrome";
        }
        if (lower.contains("firefox/")) {
            return "Firefox";
        }
        if (lower.contains("safari/") && !lower.contains("chrome/")) {
            return "Safari";
        }
        return "Unknown";
    }

    public static String parseOs(String ua) {
        if (!StringUtils.hasText(ua)) {
            return "Unknown";
        }
        String lower = ua.toLowerCase();
        if (lower.contains("windows")) {
            return "Windows";
        }
        if (lower.contains("android")) {
            return "Android";
        }
        if (lower.contains("iphone") || lower.contains("ipad") || lower.contains("cpu os")) {
            return "iOS";
        }
        if (lower.contains("mac os x") || lower.contains("macintosh")) {
            return "macOS";
        }
        if (lower.contains("linux")) {
            return "Linux";
        }
        return "Unknown";
    }

    private static String normalizeLocal(String ip) {
        if (!StringUtils.hasText(ip)) {
            return "unknown";
        }
        return ("0:0:0:0:0:0:0:1".equals(ip) || "::1".equals(ip)) ? "127.0.0.1" : ip;
    }
}
