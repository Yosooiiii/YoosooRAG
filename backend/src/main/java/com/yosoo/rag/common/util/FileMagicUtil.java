package com.yosoo.rag.common.util;

import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;

import java.nio.charset.StandardCharsets;

public final class FileMagicUtil {

    private FileMagicUtil() {
    }

    public static void validateMagicBytes(String ext, byte[] bytes) {
        if (bytes == null || bytes.length == 0 || ext == null) {
            return;
        }
        String lower = ext.toLowerCase();
        switch (lower) {
            case "pdf" -> {
                if (bytes.length < 4 || !new String(bytes, 0, 4, StandardCharsets.US_ASCII).equals("%PDF")) {
                    throw new BusinessException(ErrorCode.FILE_INVALID, "文件头校验失败：非真实 PDF 文件");
                }
            }
            case "docx", "xlsx" -> {
                if (bytes.length < 4 || bytes[0] != 0x50 || bytes[1] != 0x4B || bytes[2] != 0x03 || bytes[3] != 0x04) {
                    throw new BusinessException(ErrorCode.FILE_INVALID, "文件头校验失败：非真实 Office (OOXML) 文件");
                }
            }
            case "png" -> {
                if (bytes.length < 4 || (bytes[0] & 0xFF) != 0x89 || bytes[1] != 0x50 || bytes[2] != 0x4E || bytes[3] != 0x47) {
                    throw new BusinessException(ErrorCode.FILE_INVALID, "文件头校验失败：非真实 PNG 图片");
                }
            }
            case "jpg", "jpeg" -> {
                if (bytes.length < 3 || (bytes[0] & 0xFF) != 0xFF || (bytes[1] & 0xFF) != 0xD8 || (bytes[2] & 0xFF) != 0xFF) {
                    throw new BusinessException(ErrorCode.FILE_INVALID, "文件头校验失败：非真实 JPEG 图片");
                }
            }
            default -> {
                // text / md / legacy binary formats allowed
            }
        }
    }
}
