package com.campusflow.showcase;

import com.campusflow.shared.ApiException;
import java.net.URI;
import java.net.URISyntaxException;
import org.springframework.http.HttpStatus;

/** Accepts only plain absolute https links; everything else (javascript:, data:, http:, userinfo, markup) is rejected. */
final class ShowcaseUrlPolicy {

    static final int MAX_LENGTH = 500;

    private ShowcaseUrlPolicy() {}

    /** Normalizes optional input: blank becomes {@code null}; invalid values throw a 400 problem. */
    static String normalize(String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        if (value.isEmpty()) return null;
        if (!isSafe(value)) throw new ApiException(HttpStatus.BAD_REQUEST, "showcase.invalidUrl");
        return value;
    }

    static boolean isSafe(String value) {
        if (value == null || value.length() > MAX_LENGTH || !value.startsWith("https://")) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= 0x20 || c >= 0x7f || c == '<' || c == '>' || c == '"' || c == '\'' || c == '\\' || c == '`') return false;
        }
        try {
            URI uri = new URI(value);
            return "https".equals(uri.getScheme()) && uri.getUserInfo() == null && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
