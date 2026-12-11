package com.jw.backend.seo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The app's index.html with each page's own title, description, link-preview tags and canonical
 * link (or noindex) filled in, so crawlers that don't run JavaScript still see what the page is.
 *
 * <p>The built index.html (frontend/index.html after Vite) is turned into a template once: its
 * default title, description and og:url become placeholders. If someone changes those tags so
 * they can't be found, the constructor fails, and IndexHtmlTest (which reads the real file) with it.</p>
 */
@Component
public class IndexHtml {

    private static final Logger log = LoggerFactory.getLogger(IndexHtml.class);

    private static final Pattern TITLE = Pattern.compile("<title>([^<]*)</title>");
    private static final Pattern DESCRIPTION = Pattern.compile("<meta name=\"description\" content=\"([^\"]*)\"");
    private static final String OG_URL = "<meta property=\"og:url\" content=\"" + PageMeta.SITE + "/\"";
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{(TITLE|DESC|URL|HEAD)}}");

    /** Stand-in when there's no frontend build on the classpath (tests, backend-only runs). */
    static final String FALLBACK = """
            <!doctype html>
            <html lang="en">
              <head>
                <title>LoL Tracker: League of Legends Stats &amp; Match History</title>
                <meta name="description" content="League of Legends stats and match history." />
                <meta property="og:url" content="https://loltracker.lol/" />
              </head>
              <body><div id="root"></div></body>
            </html>
            """;

    private final String template;
    private final String defaultTitle;
    private final String defaultDescription;

    public IndexHtml() throws IOException {
        this(load());
    }

    IndexHtml(String html) {
        Matcher title = TITLE.matcher(html);
        Matcher desc = DESCRIPTION.matcher(html);
        if (!title.find() || !desc.find() || !html.contains(OG_URL) || !html.contains("</head>")) {
            throw new IllegalStateException("index.html lacks the <title>, description or og:url tags to fill in");
        }
        // Kept as found: already HTML-escaped in the file
        defaultTitle = title.group(1);
        defaultDescription = desc.group(1);
        template = html
                .replace(title.group(0), "<title>{{TITLE}}</title>")
                // Every copy: og:description and twitter:description repeat it
                .replace("content=\"" + defaultDescription + "\"", "content=\"{{DESC}}\"")
                .replace("content=\"" + defaultTitle + "\"", "content=\"{{TITLE}}\"")
                .replace(OG_URL, "<meta property=\"og:url\" content=\"{{URL}}\"")
                .replace("</head>", "{{HEAD}}</head>");
    }

    private static String load() throws IOException {
        ClassPathResource built = new ClassPathResource("static/index.html");
        if (!built.exists()) {
            // Fine in tests and backend-only runs; in the Docker image it means the frontend build is missing
            log.warn("No static/index.html on the classpath: app pages are served without the React app");
            return FALLBACK;
        }
        try (InputStream in = built.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Escapes only what HTML needs (& < > " '), so names in other scripts stay readable. */
    private static String escape(String s) {
        return HtmlUtils.htmlEscape(s, "UTF-8");
    }

    /** The page's HTML. Everything taken from the URL is escaped. */
    public String render(PageMeta meta) {
        String url = escape(PageMeta.SITE + meta.path());
        Map<String, String> values = Map.of(
                "TITLE", meta.title() == null ? defaultTitle : escape(meta.title() + " · LoL Tracker"),
                "DESC", meta.description() == null ? defaultDescription : escape(meta.description()),
                "URL", url,
                "HEAD", meta.indexable()
                        ? "<link rel=\"canonical\" href=\"" + url + "\" />\n"
                        : "<meta name=\"robots\" content=\"noindex\" />\n");
        // One pass, so a placeholder-looking string inside a value is never filled in itself
        return PLACEHOLDER.matcher(template)
                .replaceAll(m -> Matcher.quoteReplacement(values.get(m.group(1))));
    }
}
