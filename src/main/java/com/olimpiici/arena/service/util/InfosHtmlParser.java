package com.olimpiici.arena.service.util;

import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.web.util.UriUtils;

import com.olimpiici.arena.service.dto.InfosAnnouncementDTO;
import com.olimpiici.arena.service.dto.InfosAnnouncementDTO.Group;
import com.olimpiici.arena.service.dto.InfosAnnouncementDTO.Problem;

/**
 * Parses server-rendered INFOS HTML pages ({@code /home}, {@code /contests/...},
 * {@code /schools/...}) into announcements, groups, and problem ZIPs, and validates
 * INFOS URLs/redirects against the allowed INFOS hosts.
 */
public final class InfosHtmlParser {

    public static final Set<String> ALLOWED_FILE_HOSTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        "infos.infosbg.com",
        "infos-archive.infosbg.com",
        "old.infosbg.com"
    )));

    private static final Pattern CONTEST_OR_SCHOOL_PATH = Pattern.compile("^/(?:contests|schools)/[^?#]+/[^?#]+$");
    private static final Pattern DAY_SEGMENT = Pattern.compile("^day\\d*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern YEAR_SEGMENT = Pattern.compile("^(?:19|20)\\d{2}$");
    private static final Pattern YEAR_IN_TEXT = Pattern.compile("\\b((?:19|20)\\d{2})\\b");

    private InfosHtmlParser() {}

    public static List<InfosAnnouncementDTO> parseHomePage(String html, String baseUrl) {
        if (html == null || html.trim().isEmpty()) {
            return Collections.emptyList();
        }
        URI baseUri = URI.create(baseUrl);
        Document doc = Jsoup.parse(html, baseUrl);
        List<InfosAnnouncementDTO> results = new ArrayList<>();
        for (Element article : doc.select("article")) {
            InfosAnnouncementDTO dto = parseArticle(article, baseUri, true);
            if (dto != null && (!dto.groups.isEmpty() || dto.materialsUrl != null)) {
                results.add(dto);
            }
        }
        return results;
    }

    /**
     * Parses contest/school announcements from {@code /contests/...} or {@code /schools/...}.
     * Matches {@code preferredTitle} against all articles before dropping empty ones so a
     * matched round without ZIPs yet returns empty instead of another round's problems.
     */
    public static List<InfosAnnouncementDTO> parseContestPage(String html, String baseUrl, String preferredTitle) {
        if (html == null || html.trim().isEmpty()) {
            return Collections.emptyList();
        }
        URI baseUri = URI.create(baseUrl);
        Document doc = Jsoup.parse(html, baseUrl);
        List<InfosAnnouncementDTO> allParsed = new ArrayList<>();
        for (Element article : doc.select("article")) {
            InfosAnnouncementDTO dto = parseArticle(article, baseUri, false);
            if (dto != null) {
                allParsed.add(dto);
            }
        }

        if (preferredTitle != null && !preferredTitle.trim().isEmpty()) {
            String target = normalizeWhitespace(preferredTitle).toLowerCase(Locale.ROOT);
            for (InfosAnnouncementDTO candidate : allParsed) {
                if (candidate.title != null
                        && normalizeWhitespace(candidate.title).toLowerCase(Locale.ROOT).equals(target)) {
                    return candidate.groups.isEmpty() ? Collections.emptyList() : Collections.singletonList(candidate);
                }
            }
        }

        List<InfosAnnouncementDTO> withProblems = new ArrayList<>();
        for (InfosAnnouncementDTO dto : allParsed) {
            if (!dto.groups.isEmpty()) {
                withProblems.add(dto);
            }
        }
        return withProblems;
    }

    private static InfosAnnouncementDTO parseArticle(Element article, URI baseUri, boolean checkLinkedMaterials) {
        Element titleEl = article.selectFirst("h5.card-title");
        if (titleEl == null) {
            return null;
        }
        InfosAnnouncementDTO dto = new InfosAnnouncementDTO();
        dto.title = normalizeWhitespace(titleEl.text());

        Element materialsSpan = article.selectFirst("span.materials");
        if (materialsSpan != null) {
            extractGroupsInto(materialsSpan, baseUri, dto);
        }

        if (dto.groups.isEmpty()) {
            Element cardText = article.selectFirst(".card-text");
            if (cardText != null) {
                if (checkLinkedMaterials) {
                    dto.materialsUrl = findLinkedMaterialsUrl(cardText, baseUri);
                    if (dto.materialsUrl != null) {
                        dto.year = extractYearFromPath(URI.create(dto.materialsUrl).getPath());
                    }
                }
                if (dto.materialsUrl == null) {
                    extractGroupsInto(cardText, baseUri, dto);
                }
            }
        }

        if (dto.year == null) {
            dto.year = extractYearFromText(dto.title);
        }
        return dto;
    }

    private static String findLinkedMaterialsUrl(Element cardText, URI baseUri) {
        for (Element link : cardText.select("a[href]")) {
            if (link.closest("span.information") != null) {
                continue;
            }
            URI uri = resolveSafeUri(link.absUrl("href"), baseUri, false);
            if (uri != null && uri.getPath() != null && CONTEST_OR_SCHOOL_PATH.matcher(uri.getPath()).matches()) {
                return uri.toString();
            }
        }
        return null;
    }

    private static void extractGroupsInto(Element container, URI baseUri, InfosAnnouncementDTO target) {
        Map<String, Group> groupsByLabel = new LinkedHashMap<>();
        Set<String> seenZipUrls = new HashSet<>();

        for (Element link : container.select("a[href]")) {
            URI uri = resolveSafeUri(link.absUrl("href"), baseUri, true);
            if (uri == null || uri.getPath() == null || !uri.getPath().toLowerCase(Locale.ROOT).endsWith(".zip")) {
                continue;
            }
            ParsedProblemPath parsed = parseProblemZipPath(uri.getPath());
            if (parsed == null || !seenZipUrls.add(uri.toString())) {
                continue;
            }
            if (target.year == null && parsed.year != null) {
                target.year = parsed.year;
            }
            String linkText = normalizeWhitespace(link.text());
            String title = !linkText.isEmpty() ? linkText : parsed.stem;
            groupsByLabel.computeIfAbsent(parsed.groupLabel, Group::new)
                .problems.add(new Problem(parsed.stem, title, uri.toString()));
        }

        target.groups = new ArrayList<>(groupsByLabel.values());
    }

    /**
     * Parses an INFOS problem archive path such as
     * {@code /files/Contests/ETI/2026/A/problems/bitmax.zip},
     * {@code /files/Contests/NOI-3/2026/day1/AB/problems/madcows.zip}, or
     * {@code /files/Schools/2026/NSI/A/problems/task.zip}.
     * Returns {@code null} for non-problem archives (e.g. {@code submissions_A.zip}).
     */
    static ParsedProblemPath parseProblemZipPath(String path) {
        List<String> segments = new ArrayList<>();
        for (String s : path.replace('\\', '/').split("/")) {
            if (!s.isEmpty()) {
                segments.add(s);
            }
        }
        int problemsIdx = -1;
        for (int i = segments.size() - 2; i >= 0; i--) {
            String lower = segments.get(i).toLowerCase(Locale.ROOT);
            if ("problems".equals(lower) || "tasks".equals(lower)) {
                problemsIdx = i;
                break;
            }
        }
        if (problemsIdx < 0) {
            return null;
        }

        String fileName = segments.get(segments.size() - 1);
        int dot = fileName.lastIndexOf('.');
        String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
        if (stem.isEmpty()) {
            return null;
        }

        String year = null;
        for (int i = 0; i < problemsIdx; i++) {
            if (YEAR_SEGMENT.matcher(segments.get(i)).matches()) {
                year = segments.get(i);
                break;
            }
        }

        int startIdx = "files".equalsIgnoreCase(segments.get(0)) ? 1 : 0;
        if (startIdx < problemsIdx
                && ("contests".equalsIgnoreCase(segments.get(startIdx))
                    || "schools".equalsIgnoreCase(segments.get(startIdx)))) {
            // Skip section + short_name + year (3 segments)
            startIdx = Math.min(problemsIdx, startIdx + 3);
        }

        List<String> groupParts = new ArrayList<>();
        for (int i = startIdx; i < problemsIdx; i++) {
            String seg = segments.get(i);
            if (!DAY_SEGMENT.matcher(seg).matches() && !YEAR_SEGMENT.matcher(seg).matches()) {
                groupParts.add(seg);
            }
        }
        return new ParsedProblemPath(String.join(" / ", groupParts), year, stem);
    }

    /**
     * Resolves {@code rawUrl} (absolute or relative to {@code resolveAgainst}) into a safe,
     * normalized URI on {@code baseUri}'s host or (when {@code allowArchiveHosts} is true) an
     * allowed INFOS archive host. Returns {@code null} on malformed URLs, disallowed hosts,
     * userinfo, or {@code ..} traversal.
     */
    public static URI resolveSafeUri(String rawUrl, URI baseUri, boolean allowArchiveHosts) {
        return resolveSafeUri(rawUrl, baseUri, baseUri, allowArchiveHosts);
    }

    public static URI resolveSafeUri(String rawUrl, URI resolveAgainst, URI baseUri, boolean allowArchiveHosts) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) {
            return null;
        }
        try {
            String trimmed = rawUrl.trim();
            URL url = trimmed.startsWith("http://") || trimmed.startsWith("https://")
                ? new URL(trimmed)
                : new URL(resolveAgainst.toURL(), trimmed);
            String scheme = url.getProtocol().toLowerCase(Locale.ROOT);
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                return null;
            }
            if (url.getUserInfo() != null) {
                return null;
            }
            String host = url.getHost().toLowerCase(Locale.ROOT);
            String baseHost = baseUri.getHost() != null ? baseUri.getHost().toLowerCase(Locale.ROOT) : "";
            boolean sameAsBase = host.equals(baseHost) && url.getPort() == baseUri.getPort();
            boolean allowedArchive = allowArchiveHosts && ALLOWED_FILE_HOSTS.contains(host) && url.getPort() == -1;
            if (!sameAsBase && !allowedArchive) {
                return null;
            }
            if ("https".equalsIgnoreCase(baseUri.getScheme()) && "http".equals(scheme)) {
                scheme = "https";
            }
            String decodedPath = UriUtils.decode(url.getPath(), StandardCharsets.UTF_8);
            if (decodedPath != null && (decodedPath.contains("..") || decodedPath.contains("\\"))) {
                return null;
            }
            String decodedQuery = url.getQuery() != null ? UriUtils.decode(url.getQuery(), StandardCharsets.UTF_8) : null;
            URI raw = new URI(scheme, null, host, url.getPort(), decodedPath, decodedQuery, null);
            return URI.create(raw.toASCIIString());
        } catch (Exception e) {
            return null;
        }
    }

    private static String extractYearFromPath(String path) {
        if (path == null) {
            return null;
        }
        for (String seg : path.split("/")) {
            if (YEAR_SEGMENT.matcher(seg).matches()) {
                return seg;
            }
        }
        return null;
    }

    private static String extractYearFromText(String text) {
        if (text == null) {
            return null;
        }
        Matcher m = YEAR_IN_TEXT.matcher(text);
        String last = null;
        while (m.find()) {
            last = m.group(1);
        }
        return last;
    }

    private static String normalizeWhitespace(String text) {
        return text == null ? "" : text.replace('\u00A0', ' ').trim().replaceAll("\\s+", " ");
    }

    static final class ParsedProblemPath {
        final String groupLabel;
        final String year;
        final String stem;

        ParsedProblemPath(String groupLabel, String year, String stem) {
            this.groupLabel = groupLabel;
            this.year = year;
            this.stem = stem;
        }
    }
}
