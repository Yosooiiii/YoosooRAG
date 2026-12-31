package com.yosoo.rag.module.docstudio;

import com.yosoo.rag.module.docstudio.service.PdfPhysicalLayoutExtractor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PdfPhysicalLayoutExtractorTest {

    private final PdfPhysicalLayoutExtractor extractor = new PdfPhysicalLayoutExtractor();

    @Test
    void extractsArbitraryVectorGridTableWithMergedColspan() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                // Header text outside table
                cs.beginText();
                cs.setFont(font, 14);
                cs.newLineAtOffset(50, 780);
                cs.showText("Universal Contract Title");
                cs.endText();

                // Draw a 3-row x 3-col table with bottom row col 2+3 merged (colspan=2)
                float x0 = 50, x1 = 200, x2 = 350, x3 = 500;
                float yTop = 740, yRow1 = 710, yRow2 = 680, yBot = 650;

                // Horizontal lines
                for (float y : new float[]{yTop, yRow1, yRow2, yBot}) {
                    cs.moveTo(x0, y);
                    cs.lineTo(x3, y);
                }
                // Vertical lines (x2 stops at yRow2 so bottom row merges col 2 & 3!)
                cs.moveTo(x0, yTop); cs.lineTo(x0, yBot);
                cs.moveTo(x1, yTop); cs.lineTo(x1, yBot);
                cs.moveTo(x2, yTop); cs.lineTo(x2, yRow2);
                cs.moveTo(x3, yTop); cs.lineTo(x3, yBot);
                cs.stroke();

                writeCell(cs, font, 60, 720, "ColA");
                writeCell(cs, font, 210, 720, "ColB");
                writeCell(cs, font, 360, 720, "ColC");
                writeCell(cs, font, 60, 690, "Val1");
                writeCell(cs, font, 210, 690, "Val2");
                writeCell(cs, font, 360, 690, "Val3");
                writeCell(cs, font, 60, 660, "Total");
                writeCell(cs, font, 250, 660, "99999");
            }
            doc.save(baos);
        }

        String out = extractor.extractStructuredPdf(baos.toByteArray());
        assertNotNull(out);
        assertTrue(out.contains("Universal Contract Title"), "Should preserve body text");
        assertTrue(out.contains("[[TABLE_START]]"), "Should detect vector table");
        assertTrue(out.contains("ColA || ColB || ColC"), "Should preserve exact columns");
        assertTrue(out.contains("Val1 || Val2 || Val3"), "Should preserve exact data row");
        assertTrue(out.contains("99999##colspan=2"), "Should auto-detect merged colspan=2 cell");
    }

    @Test
    void extractsRealUploadedTradePdfIfAvailable() throws Exception {
        Path realPdf = Path.of("C:/Users/zytx/.gemini/antigravity/brain/b2cecdb5-94b5-4e5c-9122-dff1a57937fd/.user_uploaded/media_1798696132258_0c3567ac.pdf");
        if (!Files.exists(realPdf)) return;
        String out = extractor.extractStructuredPdf(Files.readAllBytes(realPdf));
        assertNotNull(out);
        assertTrue(out.contains("[[TABLE_START]]"), "Real trade PDF should detect physical tables");
        System.out.println("=== REAL PDF EXTRACTED PREVIEW ===\n" + out.substring(0, Math.min(1200, out.length())));
    }

    private void writeCell(PDPageContentStream cs, PDType1Font font, float x, float y, String text) throws Exception {
        cs.beginText();
        cs.setFont(font, 11);
        cs.newLineAtOffset(x, y);
        cs.showText(text);
        cs.endText();
    }
}
