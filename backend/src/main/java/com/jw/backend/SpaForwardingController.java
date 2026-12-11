/**
 * @file SpaForwardingController.java
 * @description Serves the React app's index.html for every app route, with that page's own meta tags.
 * @module backend.controller
 */
package com.jw.backend;

import com.jw.backend.seo.IndexHtml;
import com.jw.backend.seo.PageMeta;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Answer app routes with index.html so React Router can take over, filling in each page's title,
 * description, link-preview tags and canonical link (or noindex) from the URL; see {@link PageMeta}.
 * Paths the app has no page for get its "Page not found" screen with a real 404 status.
 *
 * <p>The patterns skip paths containing a dot, so static assets (JS, CSS, images, robots.txt) are
 * served normally, and paths under /api/, so an unknown API path gets a JSON 404 instead of HTML.</p>
 */
@Controller
public class SpaForwardingController {

    private final IndexHtml indexHtml;

    public SpaForwardingController(IndexHtml indexHtml) {
        this.indexHtml = indexHtml;
    }

    @GetMapping(value = {
            "/",
            "/{path:(?!api$)[^\\.]*}",
            "/{path1:(?!api$)[^\\.]*}/{path2:[^\\.]*}",
            "/{p1:(?!api$)[^\\.]*}/{p2:[^\\.]*}/{p3:[^\\.]*}",
            "/{p1:(?!api$)[^\\.]*}/{p2:[^\\.]*}/{p3:[^\\.]*}/{p4:[^\\.]*}",
    })
    public ResponseEntity<String> page(HttpServletRequest request) {
        PageMeta meta = PageMeta.forSegments(segments(request.getRequestURI()));
        return ResponseEntity.status(meta.status())
                // Always revalidate, so a deploy's new asset links reach everyone right away
                .cacheControl(CacheControl.noCache())
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .body(indexHtml.render(meta));
    }

    /** Decoded, non-empty path segments; an undecodable one stays as sent (and won't match a page). */
    static List<String> segments(String rawPath) {
        List<String> out = new ArrayList<>();
        for (String seg : rawPath.split("/")) {
            if (seg.isEmpty()) continue;
            try {
                out.add(UriUtils.decode(seg, StandardCharsets.UTF_8));
            } catch (IllegalArgumentException e) {
                out.add(seg);
            }
        }
        return out;
    }
}
