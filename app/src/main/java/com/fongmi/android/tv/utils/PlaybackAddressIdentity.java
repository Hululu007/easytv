package com.fongmi.android.tv.utils;

import android.text.TextUtils;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Stateless address and identity hashing, shared by the playback identity layer and the
 * database migrations.
 *
 * <p>These members used to live inside {@code playback.PlaybackConfigIdentity}. The migrations
 * needed them too, which made {@code db} depend on {@code playback}; both packages already
 * depend on {@code utils}, so the pure part moved here and the cycle went away.
 *
 * <p>Nothing in this class touches a cache, a preference or an Android context - the same
 * input always produces the same key. The process-local caches stay in
 * {@code PlaybackConfigIdentity}, which delegates here.
 */
public final class PlaybackAddressIdentity {

    private PlaybackAddressIdentity() {
    }

    /** The old protocol is intentionally byte-for-byte URL hashing. */
    public static String keyForUrl(String url) {
        url = safe(url).trim();
        return TextUtils.isEmpty(url) ? "" : sha256(url);
    }

    public static String configType(int type) {
        if (type == 1) return "live";
        if (type == 2) return "wall";
        return "vod";
    }

    public static CanonicalAddress canonicalize(String value) {
        String source = safe(value).trim();
        if (TextUtils.isEmpty(source)) return null;
        try {
            URI uri = URI.create(source);
            String scheme = safe(uri.getScheme()).toLowerCase(Locale.ROOT);
            if (!"http".equals(scheme) && !"https".equals(scheme)) return null;
            if (!TextUtils.isEmpty(uri.getUserInfo()) || TextUtils.isEmpty(uri.getHost())) return null;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            int portNumber = uri.getPort();
            if (("http".equals(scheme) && portNumber == 80) || ("https".equals(scheme) && portNumber == 443)) portNumber = -1;
            String port = portNumber < 0 ? "" : String.valueOf(portNumber);
            String path = normalizePath(uri.getRawPath());
            String query = normalizePercentEncoding(uri.getRawQuery());
            return new CanonicalAddress(scheme, host, port, path, query);
        } catch (Exception ignored) {
            return null;
        }
    }

    public static String normalizePath(String value) {
        String input = TextUtils.isEmpty(value) ? "/" : value;
        if (!input.startsWith("/")) input = "/" + input;
        boolean trailing = input.length() > 1 && input.endsWith("/");
        ArrayDeque<String> stack = new ArrayDeque<>();
        for (String part : input.split("/", -1)) {
            if (TextUtils.isEmpty(part) || ".".equals(part)) continue;
            if ("..".equals(part)) {
                if (!stack.isEmpty()) stack.removeLast();
            } else stack.addLast(part);
        }
        StringBuilder output = new StringBuilder("/");
        for (String item : stack) {
            if (output.length() > 1) output.append('/');
            output.append(item);
        }
        if (trailing && output.length() > 1) output.append('/');
        return normalizePercentEncoding(output.toString());
    }

    public static String normalizePercentEncoding(String value) {
        String input = safe(value);
        StringBuilder output = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char current = input.charAt(i);
            if (current == '%' && i + 2 < input.length()) {
                int high = Character.digit(input.charAt(i + 1), 16);
                int low = Character.digit(input.charAt(i + 2), 16);
                if (high >= 0 && low >= 0) {
                    int decoded = high * 16 + low;
                    if (isUnreserved(decoded)) output.append((char) decoded);
                    else output.append('%').append(Character.toUpperCase(input.charAt(i + 1))).append(Character.toUpperCase(input.charAt(i + 2)));
                    i += 2;
                    continue;
                }
            }
            output.append(current);
        }
        return output.toString();
    }

    public static List<String> keysFor(int type, List<String> urls, String kind) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        if (urls != null) for (String url : urls) {
            CanonicalAddress address = canonicalize(url);
            if (address != null) result.add(sha256(material(configType(type), address, kind)));
        }
        return new ArrayList<>(result);
    }

    /** All three alias kinds at once - one pass over the URL list for callers that want them all. */
    public static List<String> allAddressKeys(int type, List<String> urls) {
        List<String> all = new ArrayList<>(keysFor(type, urls, "strict"));
        all.addAll(keysFor(type, urls, "endpoint"));
        all.addAll(keysFor(type, urls, "host"));
        return all;
    }

    public static String material(String type, CanonicalAddress address, String kind) {
        if ("strict".equals(kind)) return String.join("\n", "webhtv.address.strict.v1", type, address.scheme, address.host, address.port, address.path, address.query);
        if ("endpoint".equals(kind)) return String.join("\n", "webhtv.address.endpoint.v1", type, address.host, address.port, address.path, address.query);
        return String.join("\n", "webhtv.address.host.v1", type, address.host, address.port);
    }

    public static boolean isUnreserved(int value) {
        return value >= 'A' && value <= 'Z' || value >= 'a' && value <= 'z' || value >= '0' && value <= '9' || value == '-' || value == '_' || value == '.' || value == '~';
    }

    public static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(safe(value).getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) builder.append(String.format(Locale.ROOT, "%02x", b));
            return builder.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public static String safe(String value) {
        return value == null ? "" : value;
    }

    public static final class CanonicalAddress {
        public final String scheme;
        public final String host;
        public final String port;
        public final String path;
        public final String query;

        private CanonicalAddress(String scheme, String host, String port, String path, String query) {
            this.scheme = scheme;
            this.host = host;
            this.port = port;
            this.path = path;
            this.query = query;
        }
    }
}
