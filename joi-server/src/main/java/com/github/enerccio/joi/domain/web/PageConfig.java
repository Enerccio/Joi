package com.github.enerccio.joi.domain.web;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

/**
 * The options of reading a page: the {@code config} of the {@code fetch_page} settings. The token of a crawl4ai server
 * is the secret {@value #TOKEN_SECRET}.
 *
 * @param type           how a page is read
 * @param url            the address of the crawl4ai server or its proxy (not for {@link PageSourceType#DIRECT})
 * @param local          whether the reader is on the user's own network: the only one used when the web options say
 *                       local only ({@code DIRECT} never is)
 * @param proxy          an HTTP(S) proxy for {@code DIRECT} reads
 * @param timeoutSeconds how long a page may take
 * @param maxChars       how much of a page goes to the model; the rest is cut
 * @param allowPrivate   let {@code DIRECT} reach addresses of the server's own network (localhost, 192.168...); off
 *                       by default, so a page she is led to cannot send the server to its own network
 * @param downloadMaxMb  the largest file a task downloads into her workspace and the largest document (a PDF at a link) read, in
 *                       MB; the workspace's own limits hold too
 * @param downloadTypes  the filter of downloads: the file types (extensions, {@code pdf, csv}) a task may download, separated by
 *                       commas; {@code *} for any
 * @param documentMaxChars how much of a document's text (a PDF) is kept when it is converted, in characters: what {@code read_file}
 *                       and {@code grep_files} see of it
 */
public record PageConfig(PageSourceType type, String url, boolean local, String proxy, int timeoutSeconds, int maxChars,
                         boolean allowPrivate, int downloadMaxMb, String downloadTypes, int documentMaxChars) {

    private static final Gson GSON = new Gson();

    public static final String TOKEN_SECRET = "token";
    public static final int TIMEOUT = 30;
    public static final int MAX_CHARS = 20000;
    public static final int DOWNLOAD_MAX_MB = 25;
    public static final String DOWNLOAD_TYPES = "pdf, txt, md, csv, tsv, json, xml, html, epub, zip, png, jpg, jpeg, gif, webp";
    public static final int DOCUMENT_MAX_CHARS = 2_000_000;

    public PageConfig {
        type = type == null ? PageSourceType.DIRECT : type;
        timeoutSeconds = timeoutSeconds <= 0 ? TIMEOUT : Math.min(timeoutSeconds, 300);
        maxChars = maxChars <= 0 ? MAX_CHARS : Math.min(maxChars, 200_000);
        downloadMaxMb = downloadMaxMb <= 0 ? DOWNLOAD_MAX_MB : Math.min(downloadMaxMb, 4096);
        downloadTypes = downloadTypes == null || downloadTypes.isBlank() ? DOWNLOAD_TYPES : downloadTypes.strip();
        documentMaxChars = documentMaxChars <= 0 ? DOCUMENT_MAX_CHARS : Math.min(documentMaxChars, 50_000_000);
    }

    /** The options of reading pages, with the defaults of downloads and documents. */
    public PageConfig(PageSourceType type, String url, boolean local, String proxy, int timeoutSeconds, int maxChars, boolean allowPrivate) {
        this(type, url, local, proxy, timeoutSeconds, maxChars, allowPrivate, 0, null, 0);
    }

    /** The largest download and document, in bytes. */
    public long downloadMaxBytes() {
        return downloadMaxMb * 1024L * 1024L;
    }

    /** Whether the filter lets a file of this name (its extension) be downloaded. */
    public boolean downloads(String fileName) {
        String name = fileName == null ? "" : fileName.toLowerCase(java.util.Locale.ROOT);
        String extension = name.lastIndexOf('.') < 0 ? "" : name.substring(name.lastIndexOf('.') + 1);
        for (String type : downloadTypes.toLowerCase(java.util.Locale.ROOT).split("[,\\s]+")) {
            String wanted = type.strip();
            if (wanted.startsWith(".")) {
                wanted = wanted.substring(1);
            }
            if (wanted.equals("*") || !wanted.isEmpty() && wanted.equals(extension)) {
                return true;
            }
        }
        return false;
    }

    /** The options in the JSON of the settings; the defaults when it is empty or cannot be read. */
    public static PageConfig from(JsonObject json) {
        try {
            PageConfig read = json == null ? null : GSON.fromJson(json, PageConfig.class);
            if (read != null) {
                return read;
            }
        } catch (RuntimeException e) {
            // a broken text is no options
        }
        return new PageConfig(null, null, false, null, 0, 0, false);
    }

    /** The same options without {@link #allowPrivate}: what a user's own options are when the administrator's do not allow it. */
    public PageConfig withoutPrivate() {
        return allowPrivate ? new PageConfig(type, url, local, proxy, timeoutSeconds, maxChars, false, downloadMaxMb, downloadTypes,
                documentMaxChars) : this;
    }

    /** The JSON to keep. */
    public JsonObject toJson() {
        return GSON.toJsonTree(this).getAsJsonObject();
    }
}
