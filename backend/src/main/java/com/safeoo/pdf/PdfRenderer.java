package com.safeoo.pdf;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

import org.jsoup.Jsoup;
import org.jsoup.helper.W3CDom;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;

/**
 * HTML → PDF (PROJECT_SPEC §10.5). Jsoup으로 XHTML DOM을 만들고 Openhtmltopdf로 그린다.
 * 한글이 깨지지 않게 NanumGothic(OFL, {@code fonts/})을 넣는다. 글꼴 파일은 처음 한 번만 읽어 둔다.
 */
@Component
public class PdfRenderer {

    public static final String FONT_FAMILY = "NanumGothic";

    private final byte[] regular;
    private final byte[] bold;

    public PdfRenderer() {
        this.regular = read("fonts/NanumGothic-Regular.ttf");
        this.bold = read("fonts/NanumGothic-Bold.ttf");
    }

    public byte[] render(String html) {
        org.w3c.dom.Document document = new W3CDom().fromJsoup(Jsoup.parse(html));
        ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
        try {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFont(() -> new ByteArrayInputStream(regular), FONT_FAMILY, 400, FontStyle.NORMAL, true);
            builder.useFont(() -> new ByteArrayInputStream(bold), FONT_FAMILY, 700, FontStyle.NORMAL, true);
            builder.withW3cDocument(document, "/");
            builder.toStream(out);
            builder.run();
        } catch (IOException e) {
            throw new UncheckedIOException("PDF를 만들지 못했습니다", e);
        }
        return out.toByteArray();
    }

    private static byte[] read(String path) {
        try (var in = new ClassPathResource(path).getInputStream()) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("글꼴 파일을 읽을 수 없습니다: " + path, e);
        }
    }
}
