package app.edge.extension.webapk;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fetches and sanitizes website manifest, title, colors and icon. */
public final class WebApkFetcher {
    private WebApkFetcher() {}

    private static final int MAX_REDIRECTS = 5;
    private static final int MAX_ICON_DIMENSION = 4096;
    private static final int MAX_ICON_DECODE_DIMENSION = 512;
    private static final int MAX_ICON_CANDIDATES = 8;
    private static final int ICON_SIZE = 192;
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 16) Edge/159.0";

    private static final Pattern HTML_ENTITY = Pattern.compile(
            "&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z][a-zA-Z0-9]+);");
    private static final Pattern ICON_SIZE_PATTERN = Pattern.compile("(\\d+)x(\\d+)");

    private static final class HttpResult {
        final String url;
        final byte[] body;
        final String contentType;

        HttpResult(String url, byte[] body, String contentType) {
            this.url = url;
            this.body = body;
            this.contentType = contentType;
        }

        String text() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    private static final class FetchedManifest {
        final String url;
        final JSONObject json;

        FetchedManifest(String url, JSONObject json) {
            this.url = url;
            this.json = json;
        }
    }

    private static final class IconCandidate {
        final String url;
        final int score;
        IconCandidate(String url, int score) {
            this.url = url;
            this.score = score;
        }
    }

    private static boolean isRedirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    private static HttpResult httpGet(String urlString, int maxBytes) throws Exception {
        String current = WebApkPackageValidator.canonicalizeUrl(urlString);
        if (current == null) throw new IllegalArgumentException("Unsafe URL");

        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            WebApkPackageValidator.ParsedHttpUrl parsed =
                    WebApkPackageValidator.parseHttpUrl(current);
            if (parsed == null) throw new IllegalArgumentException("Unsafe URL");
            if (!WebApkPackageValidator.hostResolvesToPublicAddresses(parsed.host, parsed.ipv6)) {
                throw new IllegalArgumentException("Host resolves to non-public address");
            }
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(current).openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(20000);
                conn.setRequestProperty("User-Agent", USER_AGENT);
                int code = conn.getResponseCode();
                if (isRedirect(code)) {
                    String location = conn.getHeaderField("Location");
                    if (location == null || location.trim().isEmpty()) {
                        throw new IllegalStateException("Redirect without Location");
                    }
                    if (hop == MAX_REDIRECTS) {
                        throw new IllegalStateException("Too many redirects");
                    }
                    String next = WebApkPackageValidator.resolveUrl(current, location);
                    WebApkPackageValidator.ParsedHttpUrl nextParsed =
                            WebApkPackageValidator.parseHttpUrl(next);
                    if (nextParsed == null) {
                        throw new IllegalStateException("Unsafe redirect target");
                    }
                    if ("https".equals(parsed.scheme) && !"https".equals(nextParsed.scheme)) {
                        throw new IllegalStateException("HTTPS downgrade redirect blocked");
                    }
                    current = next;
                    continue;
                }
                if (code < 200 || code >= 300) {
                    throw new IllegalStateException("HTTP " + code + " for " + current);
                }
                String contentType = conn.getContentType();
                try (InputStream in = conn.getInputStream();
                     ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[8192];
                    int total = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > maxBytes) {
                            throw new IllegalStateException("Response too large");
                        }
                        out.write(buf, 0, n);
                    }
                    return new HttpResult(current, out.toByteArray(), contentType);
                }
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        throw new IllegalStateException("Too many redirects");
    }

    public static WebApkSiteInfo fetch(String pageUrl, String fallbackTitle) throws Exception {
        return fetch(pageUrl, fallbackTitle, null);
    }

    public static WebApkSiteInfo fetch(String pageUrl, String fallbackTitle, String manifestUrlOverride)
            throws Exception {
        String initialPage = WebApkPackageValidator.canonicalizeUrl(pageUrl);
        if (initialPage == null) {
            throw new IllegalArgumentException("Unsupported URL");
        }
        WebApkSiteInfo info = new WebApkSiteInfo();
        String baseUrl = initialPage;
        String html = "";
        try {
            HttpResult page = httpGet(initialPage, 1024 * 1024);
            baseUrl = page.url;
            html = page.text();
        } catch (Throwable ignored) {
        }
        info.pageUrl = baseUrl;

        String fallback = trimTo(fallbackTitle, 60);
        String pageTitle = trimTo(extractTitle(html), 60);
        info.title = pageTitle.isEmpty() ? fallback : pageTitle;
        if (info.title == null) info.title = "";

        FetchedManifest fetched = fetchManifest(baseUrl, manifestUrlOverride);
        if (fetched == null) {
            fetched = fetchManifest(baseUrl, extractManifestHref(html));
        }
        JSONObject manifest = fetched == null ? null : fetched.json;
        if (fetched != null) info.manifestUrl = fetched.url;
        if (manifest == null) {
            info.manifestUrl = baseUrl;
            info.startUrl = baseUrl;
            info.manifestId = WebApkSiteInfo.sha256Hex(info.manifestUrl + "\n" + baseUrl);
            info.scope = WebApkPackageValidator.defaultScope(baseUrl);
            if (info.title.isEmpty()) info.title = hostOf(baseUrl);
            info.name = info.title;
            info.shortName = info.title;
            info.iconPng = generateLetterIcon(info.name, info.themeColor);
            return info;
        }

        String startUrl = WebApkPackageValidator.resolveUrl(
                info.manifestUrl, manifest.optString("start_url", ""));
        if (startUrl == null || !sameOrigin(baseUrl, startUrl)
                || !WebApkPackageValidator.isValidStartUrl(startUrl)) {
            startUrl = baseUrl;
        }
        info.startUrl = startUrl;

        String scope = null;
        String scopeRaw = manifest.optString("scope", "");
        if (!scopeRaw.trim().isEmpty()) {
            String resolvedScope = WebApkPackageValidator.resolveUrl(info.manifestUrl, scopeRaw);
            String normalized = resolvedScope == null ? null
                    : WebApkPackageValidator.normalizeScope(resolvedScope);
            if (normalized != null && sameOrigin(startUrl, normalized)
                    && WebApkPackageValidator.scopeContains(normalized, startUrl)) {
                scope = normalized;
            }
        }
        if (scope == null) scope = WebApkPackageValidator.defaultScope(startUrl);
        if (scope == null) scope = WebApkPackageValidator.originOf(startUrl);
        if (scope == null) scope = WebApkPackageValidator.defaultScope(baseUrl);
        info.scope = scope;

        String name = trimTo(manifest.optString("name", ""), 60);
        String shortName = trimTo(manifest.optString("short_name", ""), 60);
        if (name == null || name.isEmpty()) name = shortName;
        if (shortName == null || shortName.isEmpty()) shortName = name;
        if (name == null || name.isEmpty()) name = info.title;
        if (shortName == null || shortName.isEmpty()) shortName = name;
        if (name == null || name.isEmpty()) name = hostOf(startUrl);
        if (shortName == null || shortName.isEmpty()) shortName = name;
        info.name = name;
        info.shortName = shortName;
        if (info.title.isEmpty()) info.title = name;

        info.displayMode = resolveDisplayMode(manifest);
        String orientation = manifest.optString("orientation", "natural").toLowerCase(Locale.ROOT);
        if (orientation.equals("any") || orientation.equals("natural")
                || orientation.equals("landscape") || orientation.equals("landscape-primary")
                || orientation.equals("landscape-secondary") || orientation.equals("portrait")
                || orientation.equals("portrait-primary") || orientation.equals("portrait-secondary")) {
            info.orientation = orientation;
        }
        info.manifestId = WebApkSiteInfo.sha256Hex(info.manifestUrl + "\n" + info.startUrl);
        long theme = parseCssColor(manifest.optString("theme_color", ""));
        if ((theme & 0xFF000000L) != 0) {
            info.themeColor = theme;
            info.darkThemeColor = theme;
        }
        long bg = parseCssColor(manifest.optString("background_color", ""));
        if ((bg & 0xFF000000L) != 0) {
            info.backgroundColor = bg;
            info.darkBackgroundColor = bg;
        }

        info.iconPng = fetchBestIcon(manifest.optJSONArray("icons"), info.manifestUrl);
        if (info.iconPng == null) {
            info.iconPng = generateLetterIcon(info.name, info.themeColor);
        }
        return info;
    }

    /** Same-origin fetch/parse of one manifest reference; null on any failure. */
    private static FetchedManifest fetchManifest(String baseUrl, String reference) {
        if (reference == null || reference.trim().isEmpty()) return null;
        try {
            String manifestUrl = WebApkPackageValidator.resolveUrl(baseUrl, reference);
            if (manifestUrl == null || !sameOrigin(baseUrl, manifestUrl)) return null;
            HttpResult res = httpGet(manifestUrl, 512 * 1024);
            if (!sameOrigin(baseUrl, res.url)) return null;
            return new FetchedManifest(res.url, new JSONObject(res.text()));
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Resolves display_override before display, matching Chromium's Android WebAPK behavior:
     * window-controls-overlay is ignored on Android and the first supported mode wins;
     * missing or unsupported values keep the standalone default.
     */
    private static String resolveDisplayMode(JSONObject manifest) {
        JSONArray override = manifest.optJSONArray("display_override");
        if (override != null) {
            for (int i = 0; i < override.length(); i++) {
                String candidate = WebApkSiteInfo.normalizeDisplayMode(
                        override.optString(i, ""));
                if (candidate != null) return candidate;
            }
        }
        String display = WebApkSiteInfo.normalizeDisplayMode(
                manifest.optString("display", ""));
        return display != null ? display : "standalone";
    }

    private static int iconSizeScore(String sizes) {
        if (sizes == null) return 32;
        int best = 32;
        String[] tokens = sizes.trim().split("\\s+");
        for (String token : tokens) {
            if (token.isEmpty()) continue;
            if (token.equalsIgnoreCase("any")) {
                best = Math.max(best, 512);
                continue;
            }
            Matcher m = ICON_SIZE_PATTERN.matcher(token.toLowerCase(Locale.ROOT));
            if (!m.matches()) continue;
            try {
                int w = Integer.parseInt(m.group(1));
                int h = Integer.parseInt(m.group(2));
                int side = Math.min(w, h);
                if (side >= 32 && side <= MAX_ICON_DIMENSION) {
                    best = Math.max(best, Math.min(side, 1024));
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return best;
    }

    private static byte[] fetchBestIcon(JSONArray icons, String manifestUrl) {
        if (icons == null) return null;
        WebApkPackageValidator.ParsedHttpUrl manifestParsed =
                WebApkPackageValidator.parseHttpUrl(manifestUrl);
        List<IconCandidate> candidates = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < icons.length(); i++) {
            JSONObject obj = icons.optJSONObject(i);
            if (obj == null) continue;
            String src = obj.optString("src", "");
            if (src.trim().isEmpty()) continue;
            String resolved = WebApkPackageValidator.resolveUrl(manifestUrl, src);
            if (resolved == null) continue;
            WebApkPackageValidator.ParsedHttpUrl resolvedParsed =
                    WebApkPackageValidator.parseHttpUrl(resolved);
            if (resolvedParsed == null) continue;
            if (manifestParsed != null && "https".equals(manifestParsed.scheme)
                    && !"https".equals(resolvedParsed.scheme)) {
                continue;
            }

            String type = obj.optString("type", "").trim().toLowerCase(Locale.ROOT);
            if (!type.isEmpty()) {
                if (!type.startsWith("image/")) continue;
                if (type.equals("image/svg+xml")) continue;
            }

            String purpose = obj.optString("purpose", "any").trim().toLowerCase(Locale.ROOT);
            if (purpose.isEmpty()) purpose = "any";
            boolean anyPurpose = false;
            boolean maskable = false;
            boolean monochrome = false;
            for (String token : purpose.split("\\s+")) {
                if ("any".equals(token)) anyPurpose = true;
                else if ("maskable".equals(token)) maskable = true;
                else if ("monochrome".equals(token)) monochrome = true;
            }
            if (!anyPurpose && !maskable) continue;
            if (monochrome && !anyPurpose) continue;

            int score = iconSizeScore(obj.optString("sizes", ""));
            if (anyPurpose) score += 1000;
            else if (maskable) score -= 100;
            if (seen.contains(resolved)) continue;
            seen.add(resolved);
            candidates.add(new IconCandidate(resolved, score));
        }
        if (candidates.isEmpty()) return null;
        Collections.sort(candidates, new Comparator<IconCandidate>() {
            @Override
            public int compare(IconCandidate a, IconCandidate b) {
                return Integer.compare(b.score, a.score);
            }
        });

        int attempts = Math.min(candidates.size(), MAX_ICON_CANDIDATES);
        for (int i = 0; i < attempts; i++) {
            IconCandidate candidate = candidates.get(i);
            try {
                HttpResult res = httpGet(candidate.url, 2 * 1024 * 1024);
                String contentType = normalizeContentType(res.contentType);
                if (contentType != null && !contentType.startsWith("image/")) continue;
                byte[] png = decodeAndScaleIcon(res.body);
                if (png != null) return png;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static String normalizeContentType(String contentType) {
        if (contentType == null) return null;
        String ct = contentType.trim().toLowerCase(Locale.ROOT);
        int semicolon = ct.indexOf(';');
        if (semicolon >= 0) ct = ct.substring(0, semicolon).trim();
        return ct.isEmpty() ? null : ct;
    }

    private static byte[] decodeAndScaleIcon(byte[] data) {
        if (data == null || data.length == 0) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        int srcWidth = bounds.outWidth;
        int srcHeight = bounds.outHeight;
        if (srcWidth <= 0 || srcHeight <= 0
                || srcWidth > MAX_ICON_DIMENSION || srcHeight > MAX_ICON_DIMENSION) {
            return null;
        }
        int sample = 1;
        while (srcWidth / sample > MAX_ICON_DECODE_DIMENSION
                || srcHeight / sample > MAX_ICON_DECODE_DIMENSION) {
            sample *= 2;
            if (sample > 64) return null;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bmp = null;
        Bitmap scaled = null;
        Bitmap sized = null;
        try {
            bmp = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            if (bmp == null || bmp.getWidth() <= 0 || bmp.getHeight() <= 0) return null;
            scaled = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(scaled);
            canvas.drawColor(Color.TRANSPARENT);
            float scale = Math.min((float) ICON_SIZE / bmp.getWidth(),
                    (float) ICON_SIZE / bmp.getHeight());
            int w = Math.max(1, Math.round(bmp.getWidth() * scale));
            int h = Math.max(1, Math.round(bmp.getHeight() * scale));
            sized = Bitmap.createScaledBitmap(bmp, w, h, true);
            canvas.drawBitmap(sized, (ICON_SIZE - w) / 2f, (ICON_SIZE - h) / 2f, null);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!scaled.compress(Bitmap.CompressFormat.PNG, 100, out)) return null;
            return out.toByteArray();
        } catch (Throwable t) {
            return null;
        } finally {
            if (sized != null && sized != bmp) sized.recycle();
            if (scaled != null) scaled.recycle();
            if (bmp != null) bmp.recycle();
        }
    }

    private static String extractTitle(String html) {
        String scan = stripNonMarkup(html);
        int open = findOpenTag(scan, "title", 0);
        if (open < 0) return "";
        int openEnd = findTagEnd(scan, open + 1 + "title".length());
        if (openEnd < 0) return "";
        int close = findClosingTag(scan, "title", openEnd + 1);
        if (close < 0) return "";
        String raw = scan.substring(openEnd + 1, close);
        String decoded = htmlDecode(raw);
        decoded = decoded.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
        return trimTo(decoded, 60);
    }

    private static String extractManifestHref(String html) {
        String scan = stripNonMarkup(html);
        int from = 0;
        while (true) {
            int open = findOpenTag(scan, "link", from);
            if (open < 0) return null;
            int tagEnd = findTagEnd(scan, open + 1 + "link".length());
            if (tagEnd < 0) return null;
            String tag = scan.substring(open, tagEnd + 1);
            from = tagEnd + 1;
            String rel = attr(tag, "rel");
            if (!hasRelToken(rel, "manifest")) continue;
            String href = attr(tag, "href");
            if (href == null) continue;
            href = htmlDecode(href).trim();
            if (!href.isEmpty()) return href;
        }
    }

    private static boolean hasRelToken(String rel, String wanted) {
        if (rel == null) return false;
        String trimmed = rel.trim();
        if (trimmed.isEmpty()) return false;
        for (String token : trimmed.split("\\s+")) {
            if (token.equalsIgnoreCase(wanted)) return true;
        }
        return false;
    }

    private static String attr(String tag, String name) {
        Pattern p = Pattern.compile("(?is)(?:^|[\\s])" + Pattern.quote(name)
                + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");
        Matcher m = p.matcher(tag);
        if (!m.find()) return null;
        if (m.group(1) != null) return m.group(1);
        if (m.group(2) != null) return m.group(2);
        return m.group(3);
    }

    private static boolean isTagBoundary(char c) {
        return c == '>' || c == '/' || Character.isWhitespace(c);
    }

    private static int findOpenTag(String html, String tag, int from) {
        int i = from;
        while (i < html.length()) {
            int lt = html.indexOf('<', i);
            if (lt < 0) return -1;
            int nameStart = lt + 1;
            if (nameStart + tag.length() <= html.length()
                    && html.regionMatches(true, nameStart, tag, 0, tag.length())) {
                int after = nameStart + tag.length();
                if (after >= html.length() || isTagBoundary(html.charAt(after))) {
                    return lt;
                }
            }
            i = lt + 1;
        }
        return -1;
    }

    private static int findTagEnd(String html, int from) {
        char quote = 0;
        for (int i = from; i < html.length(); i++) {
            char c = html.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '>') {
                return i;
            }
        }
        return -1;
    }

    private static int findClosingTag(String html, String tag, int from) {
        int i = from;
        String needle = "</" + tag;
        while (i < html.length()) {
            int at = indexOfIgnoreCase(html, needle, i);
            if (at < 0) return -1;
            int after = at + needle.length();
            if (after >= html.length() || isTagBoundary(html.charAt(after))) return at;
            i = at + 2;
        }
        return -1;
    }

    private static int indexOfIgnoreCase(String haystack, String needle, int from) {
        int max = haystack.length() - needle.length();
        for (int i = Math.max(0, from); i <= max; i++) {
            if (haystack.regionMatches(true, i, needle, 0, needle.length())) return i;
        }
        return -1;
    }

    /** Removes comments, scripts and styles so fake manifest/title tags are ignored. */
    private static String stripNonMarkup(String html) {
        if (html == null || html.isEmpty()) return "";
        StringBuilder out = new StringBuilder(html.length());
        int i = 0;
        int n = html.length();
        while (i < n) {
            int lt = html.indexOf('<', i);
            if (lt < 0) {
                out.append(html, i, n);
                break;
            }
            if (lt > i) out.append(html, i, lt);
            if (html.startsWith("<!--", lt)) {
                int end = html.indexOf("-->", lt + 4);
                out.append(' ');
                i = end < 0 ? n : end + 3;
                continue;
            }
            String rawTag = null;
            if (startsTag(html, lt, "script")) rawTag = "script";
            else if (startsTag(html, lt, "style")) rawTag = "style";
            if (rawTag != null) {
                int openEnd = findTagEnd(html, lt + 1 + rawTag.length());
                if (openEnd < 0) {
                    i = n;
                    break;
                }
                int close = findClosingTag(html, rawTag, openEnd + 1);
                if (close < 0) {
                    i = n;
                    break;
                }
                int closeEnd = findTagEnd(html, close + 2 + rawTag.length());
                i = closeEnd < 0 ? n : closeEnd + 1;
                out.append(' ');
                continue;
            }
            out.append('<');
            i = lt + 1;
        }
        return out.toString();
    }

    private static boolean startsTag(String html, int lt, String tag) {
        int start = lt + 1;
        if (start + tag.length() > html.length()) return false;
        if (!html.regionMatches(true, start, tag, 0, tag.length())) return false;
        int after = start + tag.length();
        return after >= html.length() || isTagBoundary(html.charAt(after));
    }

    private static String htmlDecode(String s) {
        if (s == null || s.indexOf('&') < 0) return s == null ? "" : s;
        Matcher m = HTML_ENTITY.matcher(s);
        StringBuffer sb = new StringBuffer(s.length());
        while (m.find()) {
            String entity = m.group(1);
            String replacement = null;
            try {
                if (entity.startsWith("#x") || entity.startsWith("#X")) {
                    int cp = Integer.parseInt(entity.substring(2), 16);
                    if (isValidCodePoint(cp)) replacement = new String(Character.toChars(cp));
                } else if (entity.startsWith("#")) {
                    int cp = Integer.parseInt(entity.substring(1), 10);
                    if (isValidCodePoint(cp)) replacement = new String(Character.toChars(cp));
                } else {
                    replacement = namedEntity(entity);
                }
            } catch (Throwable ignored) {
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(
                    replacement != null ? replacement : m.group()));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static boolean isValidCodePoint(int cp) {
        return cp > 0 && cp <= 0x10FFFF && !(cp >= 0xD800 && cp <= 0xDFFF);
    }

    private static String namedEntity(String entity) {
        String name = entity.toLowerCase(Locale.ROOT);
        if ("amp".equals(name)) return "&";
        if ("lt".equals(name)) return "<";
        if ("gt".equals(name)) return ">";
        if ("quot".equals(name)) return "\"";
        if ("apos".equals(name)) return "'";
        if ("nbsp".equals(name)) return "\u00a0";
        return null;
    }

    private static boolean sameOrigin(String a, String b) {
        WebApkPackageValidator.ParsedHttpUrl ua = WebApkPackageValidator.parseHttpUrl(a);
        WebApkPackageValidator.ParsedHttpUrl ub = WebApkPackageValidator.parseHttpUrl(b);
        if (ua == null || ub == null) return false;
        return ua.scheme.equals(ub.scheme)
                && ua.host.equals(ub.host)
                && ua.effectivePort() == ub.effectivePort();
    }

    private static String hostOf(String url) {
        WebApkPackageValidator.ParsedHttpUrl parsed = WebApkPackageValidator.parseHttpUrl(url);
        return parsed == null ? "Web app" : parsed.host;
    }

    private static String trimTo(String value, int max) {
        if (value == null || max <= 0) return "";
        value = value.trim();
        if (value.length() <= max) return value;
        int end = max;
        if (end > 0 && end < value.length()
                && Character.isHighSurrogate(value.charAt(end - 1))
                && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end).trim();
    }

    public static long parseCssColor(String value) {
        if (value == null) return 0;
        String s = value.trim();
        if (s.isEmpty()) return 0;
        String lower = s.toLowerCase(Locale.ROOT);
        Long named = NAMED_COLORS.get(lower);
        if (named != null) return named;

        if (s.charAt(0) == '#') return parseHexColor(s);

        boolean rgb = lower.startsWith("rgb(");
        boolean rgba = lower.startsWith("rgba(");
        if (!rgb && !rgba) return 0;
        if (!s.endsWith(")")) return 0;
        int open = s.indexOf('(');
        if (open < 0) return 0;
        String inner = s.substring(open + 1, s.length() - 1);
        String[] parts = inner.split(",", -1);
        int expected = rgba ? 4 : 3;
        if (parts.length != expected) return 0;
        int r = parseColorChannel(parts[0]);
        int g = parseColorChannel(parts[1]);
        int b = parseColorChannel(parts[2]);
        int a = rgba ? parseAlpha(parts[3]) : 255;
        if (r < 0 || g < 0 || b < 0 || a < 0 || a == 0) return 0;
        return ((long) a << 24) | ((long) r << 16) | ((long) g << 8) | b;
    }

    private static long parseHexColor(String s) {
        String hex = s.substring(1);
        int len = hex.length();
        if (len != 3 && len != 4 && len != 6 && len != 8) return 0;
        for (int i = 0; i < len; i++) {
            if (Character.digit(hex.charAt(i), 16) < 0) return 0;
        }
        if (len == 3 || len == 4) {
            int r = Character.digit(hex.charAt(0), 16) * 17;
            int g = Character.digit(hex.charAt(1), 16) * 17;
            int b = Character.digit(hex.charAt(2), 16) * 17;
            int a = len == 4 ? Character.digit(hex.charAt(3), 16) * 17 : 255;
            if (a == 0) return 0;
            return ((long) a << 24) | ((long) r << 16) | ((long) g << 8) | b;
        }
        long rgb = Long.parseLong(hex.substring(0, 6), 16);
        int a = len == 8 ? Integer.parseInt(hex.substring(6, 8), 16) : 255;
        if (a == 0) return 0;
        return ((long) a << 24) | rgb;
    }

    private static boolean isFinite(float f) {
        return !Float.isNaN(f) && !Float.isInfinite(f);
    }

    private static int parseColorChannel(String raw) {
        try {
            String part = raw.trim();
            if (part.isEmpty()) return -1;
            if (part.endsWith("%")) {
                Float pct = Float.valueOf(part.substring(0, part.length() - 1).trim());
                if (!isFinite(pct) || pct < 0f || pct > 100f) return -1;
                return Math.round(pct * 255f / 100f);
            }
            Float value = Float.valueOf(part);
            if (!isFinite(value) || value < 0f || value > 255f) return -1;
            return Math.round(value);
        } catch (Throwable t) {
            return -1;
        }
    }

    private static int parseAlpha(String raw) {
        try {
            String part = raw.trim();
            if (part.isEmpty()) return -1;
            if (part.endsWith("%")) {
                Float pct = Float.valueOf(part.substring(0, part.length() - 1).trim());
                if (!isFinite(pct) || pct < 0f || pct > 100f) return -1;
                return Math.round(pct * 255f / 100f);
            }
            Float value = Float.valueOf(part);
            if (!isFinite(value) || value < 0f || value > 1f) return -1;
            return Math.round(value * 255f);
        } catch (Throwable t) {
            return -1;
        }
    }

    static byte[] generateLetterIcon(String name, long color) {
        int argb = (int) color;
        if ((argb >>> 24) == 0) argb = 0xFF202124;
        Bitmap bmp = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(bmp);
            canvas.drawColor(argb);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(Color.WHITE);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(104f);
            String letter = "?";
            if (name != null && !name.isEmpty()) {
                int cp = name.codePointAt(0);
                letter = new String(Character.toChars(cp)).toUpperCase(Locale.ROOT);
            }
            Paint.FontMetrics fm = paint.getFontMetrics();
            float y = 96f - (fm.ascent + fm.descent) / 2f;
            canvas.drawText(letter, 96f, y, paint);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            return out.toByteArray();
        } finally {
            bmp.recycle();
        }
    }

    private static final Map<String, Long> NAMED_COLORS = new HashMap<>();
    static {
        NAMED_COLORS.put("transparent", 0L);
        NAMED_COLORS.put("aliceblue", 0xFFF0F8FFL);
        NAMED_COLORS.put("antiquewhite", 0xFFFAEBD7L);
        NAMED_COLORS.put("aqua", 0xFF00FFFFL);
        NAMED_COLORS.put("aquamarine", 0xFF7FFFD4L);
        NAMED_COLORS.put("azure", 0xFFF0FFFFL);
        NAMED_COLORS.put("beige", 0xFFF5F5DCL);
        NAMED_COLORS.put("bisque", 0xFFFFE4C4L);
        NAMED_COLORS.put("black", 0xFF000000L);
        NAMED_COLORS.put("blanchedalmond", 0xFFFFEBCDL);
        NAMED_COLORS.put("blue", 0xFF0000FFL);
        NAMED_COLORS.put("blueviolet", 0xFF8A2BE2L);
        NAMED_COLORS.put("brown", 0xFFA52A2AL);
        NAMED_COLORS.put("burlywood", 0xFFDEB887L);
        NAMED_COLORS.put("cadetblue", 0xFF5F9EA0L);
        NAMED_COLORS.put("chartreuse", 0xFF7FFF00L);
        NAMED_COLORS.put("chocolate", 0xFFD2691EL);
        NAMED_COLORS.put("coral", 0xFFFF7F50L);
        NAMED_COLORS.put("cornflowerblue", 0xFF6495EDL);
        NAMED_COLORS.put("cornsilk", 0xFFFFF8DCL);
        NAMED_COLORS.put("crimson", 0xFFDC143CL);
        NAMED_COLORS.put("cyan", 0xFF00FFFFL);
        NAMED_COLORS.put("darkblue", 0xFF00008BL);
        NAMED_COLORS.put("darkcyan", 0xFF008B8BL);
        NAMED_COLORS.put("darkgoldenrod", 0xFFB8860BL);
        NAMED_COLORS.put("darkgray", 0xFFA9A9A9L);
        NAMED_COLORS.put("darkgreen", 0xFF006400L);
        NAMED_COLORS.put("darkgrey", 0xFFA9A9A9L);
        NAMED_COLORS.put("darkkhaki", 0xFFBDB76BL);
        NAMED_COLORS.put("darkmagenta", 0xFF8B008BL);
        NAMED_COLORS.put("darkolivegreen", 0xFF556B2FL);
        NAMED_COLORS.put("darkorange", 0xFFFF8C00L);
        NAMED_COLORS.put("darkorchid", 0xFF9932CCL);
        NAMED_COLORS.put("darkred", 0xFF8B0000L);
        NAMED_COLORS.put("darksalmon", 0xFFE9967AL);
        NAMED_COLORS.put("darkseagreen", 0xFF8FBC8FL);
        NAMED_COLORS.put("darkslateblue", 0xFF483D8BL);
        NAMED_COLORS.put("darkslategray", 0xFF2F4F4FL);
        NAMED_COLORS.put("darkslategrey", 0xFF2F4F4FL);
        NAMED_COLORS.put("darkturquoise", 0xFF00CED1L);
        NAMED_COLORS.put("darkviolet", 0xFF9400D3L);
        NAMED_COLORS.put("deeppink", 0xFFFF1493L);
        NAMED_COLORS.put("deepskyblue", 0xFF00BFFFL);
        NAMED_COLORS.put("dimgray", 0xFF696969L);
        NAMED_COLORS.put("dimgrey", 0xFF696969L);
        NAMED_COLORS.put("dodgerblue", 0xFF1E90FFL);
        NAMED_COLORS.put("firebrick", 0xFFB22222L);
        NAMED_COLORS.put("floralwhite", 0xFFFFFAF0L);
        NAMED_COLORS.put("forestgreen", 0xFF228B22L);
        NAMED_COLORS.put("fuchsia", 0xFFFF00FFL);
        NAMED_COLORS.put("gainsboro", 0xFFDCDCDCL);
        NAMED_COLORS.put("ghostwhite", 0xFFF8F8FFL);
        NAMED_COLORS.put("gold", 0xFFFFD700L);
        NAMED_COLORS.put("goldenrod", 0xFFDAA520L);
        NAMED_COLORS.put("gray", 0xFF808080L);
        NAMED_COLORS.put("green", 0xFF008000L);
        NAMED_COLORS.put("greenyellow", 0xFFADFF2FL);
        NAMED_COLORS.put("grey", 0xFF808080L);
        NAMED_COLORS.put("honeydew", 0xFFF0FFF0L);
        NAMED_COLORS.put("hotpink", 0xFFFF69B4L);
        NAMED_COLORS.put("indianred", 0xFFCD5C5CL);
        NAMED_COLORS.put("indigo", 0xFF4B0082L);
        NAMED_COLORS.put("ivory", 0xFFFFFFF0L);
        NAMED_COLORS.put("khaki", 0xFFF0E68CL);
        NAMED_COLORS.put("lavender", 0xFFE6E6FAL);
        NAMED_COLORS.put("lavenderblush", 0xFFFFF0F5L);
        NAMED_COLORS.put("lawngreen", 0xFF7CFC00L);
        NAMED_COLORS.put("lemonchiffon", 0xFFFFFACDL);
        NAMED_COLORS.put("lightblue", 0xFFADD8E6L);
        NAMED_COLORS.put("lightcoral", 0xFFF08080L);
        NAMED_COLORS.put("lightcyan", 0xFFE0FFFFL);
        NAMED_COLORS.put("lightgoldenrodyellow", 0xFFFAFAD2L);
        NAMED_COLORS.put("lightgray", 0xFFD3D3D3L);
        NAMED_COLORS.put("lightgreen", 0xFF90EE90L);
        NAMED_COLORS.put("lightgrey", 0xFFD3D3D3L);
        NAMED_COLORS.put("lightpink", 0xFFFFB6C1L);
        NAMED_COLORS.put("lightsalmon", 0xFFFFA07AL);
        NAMED_COLORS.put("lightseagreen", 0xFF20B2AAL);
        NAMED_COLORS.put("lightskyblue", 0xFF87CEFAL);
        NAMED_COLORS.put("lightslategray", 0xFF778899L);
        NAMED_COLORS.put("lightslategrey", 0xFF778899L);
        NAMED_COLORS.put("lightsteelblue", 0xFFB0C4DEL);
        NAMED_COLORS.put("lightyellow", 0xFFFFFFE0L);
        NAMED_COLORS.put("lime", 0xFF00FF00L);
        NAMED_COLORS.put("limegreen", 0xFF32CD32L);
        NAMED_COLORS.put("linen", 0xFFFAF0E6L);
        NAMED_COLORS.put("magenta", 0xFFFF00FFL);
        NAMED_COLORS.put("maroon", 0xFF800000L);
        NAMED_COLORS.put("mediumaquamarine", 0xFF66CDAAL);
        NAMED_COLORS.put("mediumblue", 0xFF0000CDL);
        NAMED_COLORS.put("mediumorchid", 0xFFBA55D3L);
        NAMED_COLORS.put("mediumpurple", 0xFF9370DBL);
        NAMED_COLORS.put("mediumseagreen", 0xFF3CB371L);
        NAMED_COLORS.put("mediumslateblue", 0xFF7B68EEL);
        NAMED_COLORS.put("mediumspringgreen", 0xFF00FA9AL);
        NAMED_COLORS.put("mediumturquoise", 0xFF48D1CCL);
        NAMED_COLORS.put("mediumvioletred", 0xFFC71585L);
        NAMED_COLORS.put("midnightblue", 0xFF191970L);
        NAMED_COLORS.put("mintcream", 0xFFF5FFFAL);
        NAMED_COLORS.put("mistyrose", 0xFFFFE4E1L);
        NAMED_COLORS.put("moccasin", 0xFFFFE4B5L);
        NAMED_COLORS.put("navajowhite", 0xFFFFDEADL);
        NAMED_COLORS.put("navy", 0xFF000080L);
        NAMED_COLORS.put("oldlace", 0xFFFDF5E6L);
        NAMED_COLORS.put("olive", 0xFF808000L);
        NAMED_COLORS.put("olivedrab", 0xFF6B8E23L);
        NAMED_COLORS.put("orange", 0xFFFFA500L);
        NAMED_COLORS.put("orangered", 0xFFFF4500L);
        NAMED_COLORS.put("orchid", 0xFFDA70D6L);
        NAMED_COLORS.put("palegoldenrod", 0xFFEEE8AAL);
        NAMED_COLORS.put("palegreen", 0xFF98FB98L);
        NAMED_COLORS.put("paleturquoise", 0xFFAFEEEEL);
        NAMED_COLORS.put("palevioletred", 0xFFDB7093L);
        NAMED_COLORS.put("papayawhip", 0xFFFFEFD5L);
        NAMED_COLORS.put("peachpuff", 0xFFFFDAB9L);
        NAMED_COLORS.put("peru", 0xFFCD853FL);
        NAMED_COLORS.put("pink", 0xFFFFC0CBL);
        NAMED_COLORS.put("plum", 0xFFDDA0DDL);
        NAMED_COLORS.put("powderblue", 0xFFB0E0E6L);
        NAMED_COLORS.put("purple", 0xFF800080L);
        NAMED_COLORS.put("rebeccapurple", 0xFF663399L);
        NAMED_COLORS.put("red", 0xFFFF0000L);
        NAMED_COLORS.put("rosybrown", 0xFFBC8F8FL);
        NAMED_COLORS.put("royalblue", 0xFF4169E1L);
        NAMED_COLORS.put("saddlebrown", 0xFF8B4513L);
        NAMED_COLORS.put("salmon", 0xFFFA8072L);
        NAMED_COLORS.put("sandybrown", 0xFFF4A460L);
        NAMED_COLORS.put("seagreen", 0xFF2E8B57L);
        NAMED_COLORS.put("seashell", 0xFFFFF5EEL);
        NAMED_COLORS.put("sienna", 0xFFA0522DL);
        NAMED_COLORS.put("silver", 0xFFC0C0C0L);
        NAMED_COLORS.put("skyblue", 0xFF87CEEBL);
        NAMED_COLORS.put("slateblue", 0xFF6A5ACDL);
        NAMED_COLORS.put("slategray", 0xFF708090L);
        NAMED_COLORS.put("slategrey", 0xFF708090L);
        NAMED_COLORS.put("snow", 0xFFFFFAFAL);
        NAMED_COLORS.put("springgreen", 0xFF00FF7FL);
        NAMED_COLORS.put("steelblue", 0xFF4682B4L);
        NAMED_COLORS.put("tan", 0xFFD2B48CL);
        NAMED_COLORS.put("teal", 0xFF008080L);
        NAMED_COLORS.put("thistle", 0xFFD8BFD8L);
        NAMED_COLORS.put("tomato", 0xFFFF6347L);
        NAMED_COLORS.put("turquoise", 0xFF40E0D0L);
        NAMED_COLORS.put("violet", 0xFFEE82EEL);
        NAMED_COLORS.put("wheat", 0xFFF5DEB3L);
        NAMED_COLORS.put("white", 0xFFFFFFFFL);
        NAMED_COLORS.put("whitesmoke", 0xFFF5F5F5L);
        NAMED_COLORS.put("yellow", 0xFFFFFF00L);
        NAMED_COLORS.put("yellowgreen", 0xFF9ACD32L);
    }
}
