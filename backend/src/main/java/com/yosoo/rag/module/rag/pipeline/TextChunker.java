package com.yosoo.rag.module.rag.pipeline;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class TextChunker {

    private static final String SENTENCE_DELIMITERS = "。！？；.!?;";
    private static final String CLAUSE_DELIMITERS = "，,、 \t";

    public List<String> split(String text, int chunkSize, int chunkOverlap) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String normalized = text.replace("\r\n", "\n")
                .replace('\r', '\n')
                .replaceAll("\n{3,}", "\n\n")
                .trim();

        int effectiveSize = Math.max(chunkSize, 50);
        int effectiveOverlap = Math.max(0, Math.min(chunkOverlap, effectiveSize / 2));

        if (normalized.length() <= effectiveSize) {
            return List.of(normalized);
        }

        List<String> chunks = new ArrayList<>();
        int len = normalized.length();
        int start = 0;

        while (start < len) {
            int targetEnd = Math.min(start + effectiveSize, len);
            int end = (targetEnd < len) ? findBoundary(normalized, start, targetEnd, effectiveSize) : len;

            String slice = normalized.substring(start, end).trim();
            if (!slice.isEmpty()) {
                chunks.add(slice);
            }
            if (end >= len) {
                break;
            }
            int nextStart = Math.max(end - effectiveOverlap, start + 1);
            while (nextStart < len && Character.isWhitespace(normalized.charAt(nextStart))) {
                nextStart++;
            }
            start = nextStart;
        }
        return chunks;
    }

    private int findBoundary(String text, int start, int targetEnd, int chunkSize) {
        int minBreak = start + chunkSize / 2;

        // 1. Prefer paragraph or line break
        for (int i = targetEnd; i > minBreak; i--) {
            if (text.charAt(i - 1) == '\n') {
                return i;
            }
        }
        // 2. Sentence-ending punctuation (Chinese & English)
        for (int i = targetEnd; i > minBreak; i--) {
            if (SENTENCE_DELIMITERS.indexOf(text.charAt(i - 1)) >= 0) {
                return i;
            }
        }
        // 3. Clause delimiter or space
        for (int i = targetEnd; i > minBreak; i--) {
            if (CLAUSE_DELIMITERS.indexOf(text.charAt(i - 1)) >= 0) {
                return i;
            }
        }
        return targetEnd;
    }
}
