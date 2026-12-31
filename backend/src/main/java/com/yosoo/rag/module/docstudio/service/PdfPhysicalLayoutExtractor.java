package com.yosoo.rag.module.docstudio.service;

import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.pdfbox.util.Matrix;
import org.springframework.stereotype.Component;

import java.awt.geom.Point2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 全行业通用 PDF 物理线框与坐标表格提取引擎（基于 Apache PDFBox 3.0.4，零外部依赖）
 * <p>
 * 原理（与 Tabula / Camelot Lattice 算法一致）：
 * 1. 遍历 PDF 页面底层矢量绘图指令（矩形框、描边线段、细填充线），提取所有水平/垂直物理边框线；
 * 2. 对相交的横竖线段做连通聚类，识别出页面内所有独立物理表格及精确行列边界，并自动检测跨列合并单元格 (colspan)；
 * 3. 提取页面全部字符的物理 (x, y) 坐标，精确落入对应表格单元格或非表格段落行；
 * 4. 严格按物理纵坐标 (Y) 交错输出段落文本与 [[TABLE_START]] / [[TABLE_ROW]] 结构化表格，彻底摆脱行业关键词依赖。
 */
@Slf4j
@Component
public class PdfPhysicalLayoutExtractor {

    private static final float COORD_TOL = 2.5f;
    private static final float MIN_H_LEN = 18.0f;
    private static final float MIN_V_LEN = 8.0f;

    public record Segment(float x1, float y1, float x2, float y2) {
        boolean isHorizontal() {
            return Math.abs(y1 - y2) <= COORD_TOL && Math.abs(x2 - x1) >= MIN_H_LEN;
        }
        boolean isVertical() {
            return Math.abs(x1 - x2) <= COORD_TOL && Math.abs(y2 - y1) >= MIN_V_LEN;
        }
        float minX() { return Math.min(x1, x2); }
        float maxX() { return Math.max(x1, x2); }
        float minY() { return Math.min(y1, y2); }
        float maxY() { return Math.max(y1, y2); }
    }

    private record Glyph(String text, float x, float y, float width, float height) {}

    private record CellData(String text, int colspan) {}

    private record TableRegion(
            float minX, float maxX, float minY, float maxY,
            List<Float> rowYs, List<Float> colXs,
            List<Segment> vLines,
            List<List<CellData>> rows
    ) {}

    private record LayoutBlock(float sortY, String serialized) {}

    /**
     * 提取 PDF 全部页面的结构化文本（段落 + 物理表格按真实阅读顺序交错输出）
     */
    public String extractStructuredPdf(byte[] pdfBytes) {
        try (PDDocument document = Loader.loadPDF(pdfBytes)) {
            int pageCount = document.getNumberOfPages();
            StringBuilder out = new StringBuilder();
            for (int pageIdx = 0; pageIdx < pageCount; pageIdx++) {
                PDPage page = document.getPage(pageIdx);
                PDRectangle mediaBox = page.getMediaBox();
                float pageHeight = mediaBox.getHeight();

                // 1. 提取该页所有矢量横竖线（已转为左上角为原点的坐标系）
                RulingLineExtractor lineExtractor = new RulingLineExtractor(page, pageHeight);
                lineExtractor.processPage(page);

                // 2. 聚类识别所有物理表格区域
                List<TableRegion> tables = detectTables(lineExtractor.hLines, lineExtractor.vLines);

                // 3. 提取该页所有带坐标的字符
                List<Glyph> glyphs = extractPageGlyphs(document, pageIdx + 1);

                // 4. 分离“表格内字符”与“表格外正文字符”
                List<Glyph> bodyGlyphs = new ArrayList<>();
                List<List<Glyph>> tableGlyphBuckets = new ArrayList<>();
                for (int t = 0; t < tables.size(); t++) {
                    tableGlyphBuckets.add(new ArrayList<>());
                }

                for (Glyph g : glyphs) {
                    float cx = g.x + g.width * 0.5f;
                    float cy = g.y - g.height * 0.3f;
                    int hitTable = -1;
                    for (int t = 0; t < tables.size(); t++) {
                        TableRegion tr = tables.get(t);
                        if (cx >= tr.minX - 2f && cx <= tr.maxX + 2f && cy >= tr.minY - 2f && cy <= tr.maxY + 2f) {
                            hitTable = t;
                            break;
                        }
                    }
                    if (hitTable >= 0) {
                        tableGlyphBuckets.get(hitTable).add(g);
                    } else {
                        bodyGlyphs.add(g);
                    }
                }

                // 5. 组装正文行与表格块，按 Y 坐标严格交错排序
                List<LayoutBlock> pageBlocks = new ArrayList<>();
                pageBlocks.addAll(groupBodyLines(bodyGlyphs));

                for (int t = 0; t < tables.size(); t++) {
                    TableRegion tr = tables.get(t);
                    String serialized = serializeTable(tr, tableGlyphBuckets.get(t));
                    if (serialized != null) {
                        pageBlocks.add(new LayoutBlock(tr.minY, serialized));
                    }
                }

                pageBlocks.sort(Comparator.comparingDouble(LayoutBlock::sortY));
                for (LayoutBlock blk : pageBlocks) {
                    out.append(blk.serialized).append("\n");
                }
            }
            return out.toString().trim();
        } catch (Exception ex) {
            log.warn("PDFBox 物理线框解析失败，回退 Tika: {}", ex.getMessage());
            return null;
        }
    }

    /**
     * 矢量线段提取器：捕获矩形框、描边线段以及用极细填充矩形画出的表格边框
     */
    private static class RulingLineExtractor extends PDFGraphicsStreamEngine {
        private final float pageHeight;
        final List<Segment> hLines = new ArrayList<>();
        final List<Segment> vLines = new ArrayList<>();
        private final List<Segment> pendingPath = new ArrayList<>();
        private float curX = 0, curY = 0;
        private float startX = 0, startY = 0;

        protected RulingLineExtractor(PDPage page, float pageHeight) {
            super(page);
            this.pageHeight = pageHeight;
        }

        private Point2D.Float toTopDown(float x, float y) {
            Matrix ctm = getGraphicsState().getCurrentTransformationMatrix();
            Point2D.Float p = ctm.transformPoint(x, y);
            return new Point2D.Float(p.x, pageHeight - p.y);
        }

        private void addSegment(Point2D.Float a, Point2D.Float b) {
            Segment seg = new Segment(a.x, a.y, b.x, b.y);
            if (seg.isHorizontal() || seg.isVertical()) {
                pendingPath.add(seg);
            }
        }

        private void commitPendingPath() {
            for (Segment s : pendingPath) {
                if (s.isHorizontal()) hLines.add(s);
                else if (s.isVertical()) vLines.add(s);
            }
            pendingPath.clear();
        }

        @Override
        public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
            Point2D.Float a = new Point2D.Float((float) p0.getX(), pageHeight - (float) p0.getY());
            Point2D.Float b = new Point2D.Float((float) p1.getX(), pageHeight - (float) p1.getY());
            Point2D.Float c = new Point2D.Float((float) p2.getX(), pageHeight - (float) p2.getY());
            Point2D.Float d = new Point2D.Float((float) p3.getX(), pageHeight - (float) p3.getY());
            float minX = Math.min(Math.min(a.x, b.x), Math.min(c.x, d.x));
            float maxX = Math.max(Math.max(a.x, b.x), Math.max(c.x, d.x));
            float minY = Math.min(Math.min(a.y, b.y), Math.min(c.y, d.y));
            float maxY = Math.max(Math.max(a.y, b.y), Math.max(c.y, d.y));
            float w = maxX - minX;
            float h = maxY - minY;

            // 细长矩形（Word/WPS/Chrome 转 PDF 常用细填充矩形画表格线）
            if (h <= 3.0f && w >= MIN_H_LEN) {
                float midY = (minY + maxY) * 0.5f;
                pendingPath.add(new Segment(minX, midY, maxX, midY));
            } else if (w <= 3.0f && h >= MIN_V_LEN) {
                float midX = (minX + maxX) * 0.5f;
                pendingPath.add(new Segment(midX, minY, midX, maxY));
            } else if (w >= MIN_H_LEN && h >= MIN_V_LEN) {
                pendingPath.add(new Segment(minX, minY, maxX, minY));
                pendingPath.add(new Segment(minX, maxY, maxX, maxY));
                pendingPath.add(new Segment(minX, minY, minX, maxY));
                pendingPath.add(new Segment(maxX, minY, maxX, maxY));
            }
        }

        @Override
        public void moveTo(float x, float y) {
            Point2D.Float p = toTopDown(x, y);
            curX = startX = p.x;
            curY = startY = p.y;
        }

        @Override
        public void lineTo(float x, float y) {
            Point2D.Float next = toTopDown(x, y);
            addSegment(new Point2D.Float(curX, curY), next);
            curX = next.x;
            curY = next.y;
        }

        @Override
        public void closePath() {
            addSegment(new Point2D.Float(curX, curY), new Point2D.Float(startX, startY));
            curX = startX;
            curY = startY;
        }

        @Override
        public void strokePath() { commitPendingPath(); }

        @Override
        public void fillPath(int windingRule) { commitPendingPath(); }

        @Override
        public void fillAndStrokePath(int windingRule) { commitPendingPath(); }

        @Override
        public void endPath() { pendingPath.clear(); }

        @Override public void drawImage(PDImage pdImage) {}
        @Override public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {}
        @Override public Point2D getCurrentPoint() { return new Point2D.Float(curX, curY); }
        @Override public void clip(int windingRule) {}
        @Override public void shadingFill(COSName shadingName) {}
    }

    /**
     * 连通聚类算法：将相交的横竖线聚类为独立物理表格，提取行列边界
     */
    private List<TableRegion> detectTables(List<Segment> rawH, List<Segment> rawV) {
        List<Segment> all = new ArrayList<>();
        all.addAll(mergeHorizontal(rawH));
        all.addAll(mergeVertical(rawV));
        if (all.size() < 4) return List.of();

        int n = all.size();
        boolean[] visited = new boolean[n];
        List<TableRegion> regions = new ArrayList<>();

        for (int i = 0; i < n; i++) {
            if (visited[i]) continue;
            List<Segment> cluster = new ArrayList<>();
            List<Integer> queue = new ArrayList<>();
            queue.add(i);
            visited[i] = true;
            for (int q = 0; q < queue.size(); q++) {
                Segment cur = all.get(queue.get(q));
                cluster.add(cur);
                for (int j = 0; j < n; j++) {
                    if (!visited[j] && segmentsTouch(cur, all.get(j))) {
                        visited[j] = true;
                        queue.add(j);
                    }
                }
            }

            List<Segment> ch = cluster.stream().filter(Segment::isHorizontal).toList();
            List<Segment> cv = cluster.stream().filter(Segment::isVertical).toList();
            if (ch.size() < 2 || cv.size() < 2) continue;

            List<Float> rowYs = clusterCoords(ch.stream().map(s -> (s.y1 + s.y2) * 0.5f).toList(), 3.0f);
            List<Float> colXs = clusterCoords(cv.stream().map(s -> (s.x1 + s.x2) * 0.5f).toList(), 3.0f);
            if (rowYs.size() < 2 || colXs.size() < 2) continue;

            float minX = colXs.getFirst();
            float maxX = colXs.getLast();
            float minY = rowYs.getFirst();
            float maxY = rowYs.getLast();
            // 排除单个孤立细框（至少需 2 行或 2 列）
            if ((rowYs.size() - 1) * (colXs.size() - 1) < 2) continue;
            if ((maxX - minX) < 60f || (maxY - minY) < 16f) continue;

            regions.add(new TableRegion(minX, maxX, minY, maxY, rowYs, colXs, cv, new ArrayList<>()));
        }

        regions.sort(Comparator.comparingDouble(TableRegion::minY));
        return regions;
    }

    private boolean segmentsTouch(Segment a, Segment b) {
        float tol = 4.0f;
        return a.minX() - tol <= b.maxX() && a.maxX() + tol >= b.minX()
                && a.minY() - tol <= b.maxY() && a.maxY() + tol >= b.minY();
    }

    private List<Segment> mergeHorizontal(List<Segment> raw) {
        List<Segment> sorted = new ArrayList<>(raw);
        sorted.sort(Comparator.comparingDouble((Segment s) -> s.minY()).thenComparingDouble(Segment::minX));
        List<Segment> merged = new ArrayList<>();
        for (Segment s : sorted) {
            if (!merged.isEmpty()) {
                Segment last = merged.getLast();
                if (Math.abs(last.minY() - s.minY()) <= COORD_TOL && s.minX() <= last.maxX() + 3.0f) {
                    float y = (last.minY() + s.minY()) * 0.5f;
                    merged.set(merged.size() - 1, new Segment(Math.min(last.minX(), s.minX()), y, Math.max(last.maxX(), s.maxX()), y));
                    continue;
                }
            }
            merged.add(new Segment(s.minX(), (s.y1 + s.y2) * 0.5f, s.maxX(), (s.y1 + s.y2) * 0.5f));
        }
        return merged;
    }

    private List<Segment> mergeVertical(List<Segment> raw) {
        List<Segment> sorted = new ArrayList<>(raw);
        sorted.sort(Comparator.comparingDouble((Segment s) -> s.minX()).thenComparingDouble(Segment::minY));
        List<Segment> merged = new ArrayList<>();
        for (Segment s : sorted) {
            if (!merged.isEmpty()) {
                Segment last = merged.getLast();
                if (Math.abs(last.minX() - s.minX()) <= COORD_TOL && s.minY() <= last.maxY() + 3.0f) {
                    float x = (last.minX() + s.minX()) * 0.5f;
                    merged.set(merged.size() - 1, new Segment(x, Math.min(last.minY(), s.minY()), x, Math.max(last.maxY(), s.maxY())));
                    continue;
                }
            }
            merged.add(new Segment((s.x1 + s.x2) * 0.5f, s.minY(), (s.x1 + s.x2) * 0.5f, s.maxY()));
        }
        return merged;
    }

    private List<Float> clusterCoords(List<Float> vals, float tol) {
        List<Float> sorted = new ArrayList<>(vals);
        sorted.sort(Float::compare);
        List<Float> result = new ArrayList<>();
        for (float v : sorted) {
            if (result.isEmpty() || Math.abs(v - result.getLast()) > tol) {
                result.add(v);
            } else {
                result.set(result.size() - 1, (result.getLast() + v) * 0.5f);
            }
        }
        return result;
    }

    private List<Glyph> extractPageGlyphs(PDDocument document, int pageNum) throws IOException {
        List<Glyph> glyphs = new ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void writeString(String text, List<TextPosition> textPositions) {
                for (TextPosition tp : textPositions) {
                    String ch = tp.getUnicode();
                    if (ch != null && !ch.isEmpty()) {
                        glyphs.add(new Glyph(ch, tp.getXDirAdj(), tp.getYDirAdj(), tp.getWidthDirAdj(), tp.getHeightDir()));
                    }
                }
            }
        };
        stripper.setSortByPosition(true);
        stripper.setStartPage(pageNum);
        stripper.setEndPage(pageNum);
        stripper.getText(document);
        return glyphs;
    }

    private List<LayoutBlock> groupBodyLines(List<Glyph> bodyGlyphs) {
        if (bodyGlyphs.isEmpty()) return List.of();
        List<Glyph> sorted = new ArrayList<>(bodyGlyphs);
        sorted.sort(Comparator.comparingDouble(Glyph::y).thenComparingDouble(Glyph::x));

        List<List<Glyph>> lines = new ArrayList<>();
        for (Glyph g : sorted) {
            if (lines.isEmpty()) {
                List<Glyph> nl = new ArrayList<>();
                nl.add(g);
                lines.add(nl);
            } else {
                List<Glyph> lastLine = lines.getLast();
                float lineY = lastLine.getFirst().y;
                if (Math.abs(g.y - lineY) <= 4.5f) {
                    lastLine.add(g);
                } else {
                    List<Glyph> nl = new ArrayList<>();
                    nl.add(g);
                    lines.add(nl);
                }
            }
        }

        List<LayoutBlock> out = new ArrayList<>();
        for (List<Glyph> line : lines) {
            line.sort(Comparator.comparingDouble(Glyph::x));
            String text = joinGlyphs(line).trim();
            if (!text.isEmpty()) {
                out.add(new LayoutBlock(line.getFirst().y, text));
            }
        }
        return out;
    }

    private String serializeTable(TableRegion tr, List<Glyph> glyphs) {
        int numRows = tr.rowYs.size() - 1;
        int numCols = tr.colXs.size() - 1;
        if (numRows <= 0 || numCols <= 0) return null;

        StringBuilder sb = new StringBuilder();
        sb.append("[[TABLE_START]]\n");
        int nonEmptyRowCount = 0;

        for (int r = 0; r < numRows; r++) {
            float yTop = tr.rowYs.get(r);
            float yBot = tr.rowYs.get(r + 1);
            List<String> serializedCells = new ArrayList<>();
            boolean rowHasText = false;

            int c = 0;
            while (c < numCols) {
                // 自动检测跨列合并 (colspan)：检查右侧内竖线是否在本行缺失
                int span = 1;
                while (c + span < numCols) {
                    float boundaryX = tr.colXs.get(c + span);
                    if (hasVerticalDivider(tr.vLines, boundaryX, yTop, yBot)) {
                        break;
                    }
                    span++;
                }
                float xLeft = tr.colXs.get(c);
                float xRight = tr.colXs.get(c + span);

                List<Glyph> cellGlyphs = new ArrayList<>();
                for (Glyph g : glyphs) {
                    float cx = g.x + g.width * 0.5f;
                    float cy = g.y - g.height * 0.3f;
                    if (cx >= xLeft - 1.5f && cx <= xRight + 1.5f && cy >= yTop - 1.5f && cy <= yBot + 1.5f) {
                        cellGlyphs.add(g);
                    }
                }
                String cellText = extractCellText(cellGlyphs);
                if (!cellText.isEmpty()) rowHasText = true;
                serializedCells.add(span > 1 ? cellText + "##colspan=" + span : cellText);
                c += span;
            }

            if (rowHasText) {
                sb.append("[[TABLE_ROW]]").append(String.join(" || ", serializedCells)).append("\n");
                nonEmptyRowCount++;
            }
        }
        sb.append("[[TABLE_END]]");
        return nonEmptyRowCount > 0 ? sb.toString() : null;
    }

    private boolean hasVerticalDivider(List<Segment> vLines, float targetX, float yTop, float yBot) {
        float rowHeight = yBot - yTop;
        for (Segment v : vLines) {
            if (Math.abs((v.x1 + v.x2) * 0.5f - targetX) <= 3.5f) {
                float overlap = Math.min(v.maxY(), yBot) - Math.max(v.minY(), yTop);
                if (overlap >= rowHeight * 0.45f) {
                    return true;
                }
            }
        }
        return false;
    }

    private String extractCellText(List<Glyph> cellGlyphs) {
        if (cellGlyphs.isEmpty()) return "";
        List<LayoutBlock> lines = groupBodyLines(cellGlyphs);
        StringBuilder sb = new StringBuilder();
        for (LayoutBlock l : lines) {
            if (!sb.isEmpty()) sb.append(" ");
            sb.append(l.serialized);
        }
        return sb.toString().replaceAll("\\s{2,}", " ").trim();
    }

    private String joinGlyphs(List<Glyph> line) {
        StringBuilder sb = new StringBuilder();
        Glyph prev = null;
        for (Glyph g : line) {
            if (prev != null) {
                float gap = g.x - (prev.x + prev.width);
                if (gap > Math.max(3.5f, prev.width * 0.6f)) {
                    sb.append(" ");
                }
            }
            sb.append(g.text);
            prev = g;
        }
        return sb.toString();
    }
}
