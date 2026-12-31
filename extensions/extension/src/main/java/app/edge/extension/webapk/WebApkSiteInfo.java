package app.edge.extension.webapk;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

/** Sanitized website metadata used to mint a local WebAPK. */
public final class WebApkSiteInfo {
    public String pageUrl;
    public String title;
    public String manifestUrl;
    public String manifestId;
    public String name;
    public String shortName;
    public String startUrl;
    public String scope;
    public String displayMode = "standalone";
    public String orientation = "natural";
    public long themeColor = 0xFF202124L;
    public long darkThemeColor = 0xFF202124L;
    public long backgroundColor = 0xFFFFFFFFL;
    public long darkBackgroundColor = 0xFF202124L;
    public byte[] iconPng;

    public static String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static String localPackageName(String hostPackage, String manifestId, String startUrl) {
        String hash = sha256Hex(manifestId + "\n" + startUrl);
        return hostPackage + ".webapk.w" + hash.substring(0, 12);
    }
}
