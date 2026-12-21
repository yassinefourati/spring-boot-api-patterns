package com.reference.fileapi.storage;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** RFC 6266 / 5987 Content-Disposition with an ASCII fallback and a UTF-8 filename*. */
public final class ContentDisposition {

    public static String attachment(String filename) { return build("attachment", filename); }

    public static String inline(String filename) { return build("inline", filename); }

    private static String build(String type, String filename) {
        String ascii = filename.replaceAll("[^\\x20-\\x7E]", "_").replace("\"", "'").replace("\\", "_");
        String encoded = URLEncoder.encode(filename, StandardCharsets.UTF_8).replace("+", "%20");
        return type + "; filename=\"" + ascii + "\"; filename*=UTF-8''" + encoded;
    }

    private ContentDisposition() {}
}
