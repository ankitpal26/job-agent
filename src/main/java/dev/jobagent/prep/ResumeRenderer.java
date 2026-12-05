package dev.jobagent.prep;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import dev.jobagent.config.AgentProperties;
import dev.jobagent.domain.Job;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.io.File;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** Renders templates/resume.html with Thymeleaf, then converts to PDF. The LLM never touches layout. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ResumeRenderer {

    /** Font family name the template asks for first. */
    private static final String FAMILY = "ResumeSerif";

    private final TemplateEngine templates;
    private final AgentProperties props;

    public Path render(Job job, ResumeTailor.TailoredResume resume) throws Exception {
        Context ctx = new Context();
        ctx.setVariable("r", resume);
        String html = templates.process("resume", ctx);

        Path dir = Path.of(props.outputDir(), "resumes");
        Files.createDirectories(dir);
        String safeCompany = job.getCompany() == null ? "company" : job.getCompany().replaceAll("[^A-Za-z0-9]+", "_");
        String safeName = resume.base().name().replaceAll("[^A-Za-z0-9]+", "_");
        Path pdf = dir.resolve("%s_Resume_%s_%d.pdf".formatted(safeName, safeCompany, job.getId()));

        try (OutputStream os = Files.newOutputStream(pdf)) {
            var builder = new PdfRendererBuilder().useFastMode().withHtmlContent(html, null);
            registerFonts(builder);
            builder.toStream(os).run();
        }
        return pdf;
    }

    /**
     * OpenHTMLtoPDF embeds TrueType (.ttf) fonts only. Drop the four files below into
     * agent.resume-fonts-dir to match the LaTeX look exactly; any missing file falls back to Times.
     */
    private void registerFonts(PdfRendererBuilder builder) {
        if (props.resumeFontsDir() == null) return;
        register(builder, "serif-regular.ttf", 400, FontStyle.NORMAL);
        register(builder, "serif-bold.ttf", 700, FontStyle.NORMAL);
        register(builder, "serif-italic.ttf", 400, FontStyle.ITALIC);
        register(builder, "serif-bolditalic.ttf", 700, FontStyle.ITALIC);
    }

    private void register(PdfRendererBuilder builder, String file, int weight, FontStyle style) {
        File f = Path.of(props.resumeFontsDir(), file).toFile();
        if (f.isFile()) builder.useFont(f, FAMILY, weight, style, true);
    }
}
