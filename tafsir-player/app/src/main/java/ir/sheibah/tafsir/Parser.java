package ir.sheibah.tafsir;

import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the three things we need from javadi.esra.ir pages. Pure Java, so it can be tested off-device. */
final class Parser {
    static final class Link {
        final String url, title;
        Link(String url, String title) { this.url = url; this.title = title; }
    }

    private static final Pattern ANCHOR =
        Pattern.compile("<a\\b[^>]*?href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL);

    static List<Link> lessons(String html, String base) {
        int start = html.indexOf("class=\"lesson-content\"");
        String part = html;
        if (start >= 0) {
            int end = html.indexOf("</ul>", start);
            part = html.substring(start, end < 0 ? html.length() : end);
        }
        List<Link> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        Matcher m = ANCHOR.matcher(part);
        while (m.find()) {
            String url = resolve(base, unescape(m.group(1)));
            String title = plain(m.group(2));
            if (url == null || !url.contains("/w/") || title.isEmpty()) continue;
            if (start < 0 && !(title.contains("جلسه") && title.contains("سوره"))) continue;
            int cut = url.indexOf('?');
            if (cut > 0) url = url.substring(0, cut);
            if (seen.contains(url)) continue;
            seen.add(url);
            out.add(new Link(url, title));
        }
        return out;
    }

    static String nextPage(String html, String base) {
        Matcher m = ANCHOR.matcher(html);
        while (m.find()) {
            if (plain(m.group(2)).equals("بعدی")) return resolve(base, unescape(m.group(1)));
        }
        return null;
    }

    static String audio(String html, String base) {
        Matcher m = Pattern.compile("(?:src|href)=\"([^\"]+?\\.(?:mp3|m4a|ogg|wma))\"", Pattern.CASE_INSENSITIVE)
            .matcher(html);
        return m.find() ? resolve(base, unescape(m.group(1)).replace(" ", "%20")) : null;
    }

    /** The lesson transcript as simple HTML, or an empty string. */
    static String text(String html) {
        int start = html.indexOf("single-content-section-paragraph-container");
        if (start < 0) return "";
        start = html.indexOf('>', start) + 1;
        int end = html.indexOf("single-content-video-wrapper", start);
        if (end < 0) end = html.indexOf("single-content-footnote", start);
        if (end < 0) return "";
        end = html.lastIndexOf('<', end);
        return html.substring(start, end)
            .replaceAll("(?s)<!--.*?-->|<(script|style)\\b.*?</\\1>", "")
            .replaceAll("</?(a|div|span|img|font)\\b[^>]*>", "")
            .replaceAll("<p[^>]*>(\\s|&nbsp;|\u200b)*</p>", "")
            .trim();
    }

    private static String resolve(String base, String href) {
        try {
            String u = new URL(new URL(base), href).toString();
            return u.startsWith("http") ? u : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String unescape(String s) {
        return s.replace("&amp;", "&").replace("&#x3d;", "=").replace("&#61;", "=").trim();
    }

    private static String plain(String s) {
        return s.replaceAll("<[^>]+>", " ").replace("&nbsp;", " ").replaceAll("\\s+", " ").trim();
    }
}
