package org.cinepulse.firebase;

import com.google.gson.Gson;
import org.cinepulse.rss.NewsItem;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class FirebaseWriter {

    private static final String DB_URL =
            "https://cinepulse-54397-default-rtdb.asia-southeast1.firebasedatabase.app/";

    private final Gson gson = new Gson();
    private final HttpClient http = HttpClient.newHttpClient();

    public void writeNews(List<NewsItem> items) {
        if (items == null || items.isEmpty()) return;
        String base = DB_URL + "news/data.json";
        for (NewsItem item : items) {
            if (item.getId() == null) item.setId(UUID.randomUUID().toString());
            postJson(base, gson.toJson(item));
        }
    }

    public void writeGossip(List<NewsItem> items) {
        if (items == null || items.isEmpty()) return;
        String base = DB_URL + "gossip/data.json";
        for (NewsItem item : items) {
            if (item.getId() == null) item.setId(UUID.randomUUID().toString());
            postJson(base, gson.toJson(item));
        }
    }

    public Set<String> loadExistingGossipUrls() {
        return loadUrls(DB_URL + "gossip/data.json");
    }
    /** URLs already stored, so a restart does not send them to Gemini again. */
    public Set<String> loadExistingNewsUrls() {
        return loadUrls(DB_URL + "news/data.json");
    }

    private Set<String> loadUrls(String endpoint) {
        Set<String> urls = new HashSet<>();
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .GET()
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 400 || res.body() == null || res.body().isBlank() || "null".equals(res.body())) {
                return urls;
            }
            Map<?, ?> data = gson.fromJson(res.body(), Map.class);
            if (data == null) return urls;
            for (Object value : data.values()) {
                if (value instanceof Map<?, ?> item) {
                    Object url = item.get("url");
                    if (url != null && !url.toString().isBlank()) {
                        urls.add(normalize(url.toString()));
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("Could not load urls: " + e.getMessage());
        }
        return urls;
    }

    public int deleteOlderThanDays(String path, int days) {
        int removed = 0;
        Instant cutoff = Instant.now().minus(days, ChronoUnit.DAYS);
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(DB_URL + path + ".json"))
                    .GET()
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 400 || res.body() == null || res.body().isBlank() || "null".equals(res.body())) {
                return 0;
            }
            Map<?, ?> data = gson.fromJson(res.body(), Map.class);
            if (data == null) return 0;
            for (Map.Entry<?, ?> entry : data.entrySet()) {
                if (!(entry.getValue() instanceof Map<?, ?> item)) continue;
                Instant when = parseTime(String.valueOf(item.get("dateTime")));
                if (when == null || when.isBefore(cutoff)) {
                    delete(path + "/" + entry.getKey());
                    removed++;
                }
            }
        } catch (Exception e) {
            System.err.println("Cleanup failed for " + path + ": " + e.getMessage());
        }
        return removed;
    }

    private Instant parseTime(String raw) {
        if (raw == null || raw.isBlank() || "null".equals(raw)) return null;
        try {
            return ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (Exception ignored) {}
        try {
            return ZonedDateTime.parse(raw, DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss z yyyy", Locale.ENGLISH)).toInstant();
        } catch (Exception ignored) {}
        try {
            return Instant.parse(raw);
        } catch (Exception ignored) {}
        return null;
    }

    private void delete(String path) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(DB_URL + path + ".json"))
                    .DELETE()
                    .build();
            http.send(req, HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            System.err.println("Firebase delete failed: " + e.getMessage());
        }
    }
    public static String normalize(String url) {
        if (url == null) return "";
        String u = url.trim();
        int hash = u.indexOf('#');
        if (hash >= 0) u = u.substring(0, hash);
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u.toLowerCase();
    }

    private void postJson(String url, String json) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 400) {
                System.err.println("Firebase write failed " + res.statusCode() + " for " + url);
            }
        } catch (Exception e) {
            System.err.println("Firebase post error: " + e.getMessage());
        }
    }
}
