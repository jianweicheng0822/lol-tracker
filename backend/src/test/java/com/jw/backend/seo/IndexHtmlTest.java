package com.jw.backend.seo;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IndexHtmlTest {

    /** The real page the frontend builds from; tests run with backend/ as the working directory. */
    private static String realIndexHtml() throws Exception {
        return Files.readString(Path.of("../frontend/index.html"));
    }

    @Test
    void realIndexHtml_hasEveryTagToFillIn() throws Exception {
        IndexHtml html = new IndexHtml(realIndexHtml());
        PageMeta meta = PageMeta.forSegments(List.of("player", "EUW", "Caps", "G2"));
        String out = html.render(meta);

        String title = "Caps#G2: LoL Stats &amp; Match History · LoL Tracker";
        assertThat(out).contains("<title>" + title + "</title>");
        assertThat(out).contains("<meta property=\"og:title\" content=\"" + title + "\"");
        assertThat(out).contains("<meta name=\"twitter:title\" content=\"" + title + "\"");
        assertThat(out).contains("<meta name=\"description\" content=\"Caps#G2&#39;s League of Legends stats on EUW");
        assertThat(out).contains("<meta property=\"og:description\" content=\"Caps#G2&#39;s");
        assertThat(out).contains("<meta name=\"twitter:description\" content=\"Caps#G2&#39;s");
        assertThat(out).contains("<meta property=\"og:url\" content=\"https://loltracker.lol/player/EUW/Caps/G2\"");
        assertThat(out).contains("<link rel=\"canonical\" href=\"https://loltracker.lol/player/EUW/Caps/G2\" />\n</head>");
        assertThat(out).doesNotContain("{{");
    }

    @Test
    void home_keepsTheFilesOwnTitleAndDescription() throws Exception {
        String original = realIndexHtml();
        String out = new IndexHtml(original).render(PageMeta.forSegments(List.of()));
        assertThat(out).contains("<title>LoL Tracker: League of Legends Stats &amp; Match History</title>");
        // Same as the file apart from the canonical link
        assertThat(out.replace("<link rel=\"canonical\" href=\"https://loltracker.lol/\" />\n", "")).isEqualTo(original);
    }

    @Test
    void placeholderLookingNames_areNotFilledIn() {
        String out = new IndexHtml(IndexHtml.FALLBACK)
                .render(PageMeta.forSegments(List.of("player", "NA", "{{DESC}}", "$1")));
        assertThat(out).contains("<title>{{DESC}}#$1: LoL Stats");
    }

    @Test
    void htmlWithoutTheTags_isRejected() {
        assertThatThrownBy(() -> new IndexHtml("<html><head></head></html>"))
                .isInstanceOf(IllegalStateException.class);
    }
}
