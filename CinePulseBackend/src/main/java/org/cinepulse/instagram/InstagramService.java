package org.cinepulse.instagram;

import org.cinepulse.rss.NewsItem;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class InstagramService {

    private final boolean enabled;
    private final String userId;
    private final String token;
    private final String playStore;
    private final HttpClient http = HttpClient.newHttpClient();

    public InstagramService(
            @Value("${instagram.enabled:false}") boolean enabled,
            @Value("${instagram.user.id:}") String userId,
            @Value("${instagram.access.token:}") String token,
            @Value("${instagram.playstore:https://play.google.com/store/apps/details?id=com.mnews.movie_news}") String playStore) {
        this.enabled = enabled;
        this.userId = userId == null ? "" : userId.trim();
        this.token = token == null ? "" : token.trim();
        this.playStore = playStore;
    }

    public void postAll(List<NewsItem> items) {
        if (!enabled || userId.isEmpty() || token.isEmpty() || items == null) return;
        for (NewsItem item : items) {
            try {
                post(item);
            } catch (Exception e) {
                System.err.println("Instagram post failed: " + e.getMessage());
            }
        }
    }

    private void post(NewsItem item) throws Exception {
        String image = item.getImgUrl();
        if (image == null || !image.startsWith("https://")) {
            System.out.println("Instagram skipped, no public image: " + item.getHead());
            return;
        }
        String caption = caption(item);
        String create = "https://graph.facebook.com/v21.0/" + userId + "/media"
                + "?image_url=" + enc(image)
                + "&caption=" + enc(caption)
                + "&access_token=" + enc(token);
        String created = send(create);
        String creationId = field(created, "id");
        if (creationId == null) {
            System.err.println("Instagram container failed: " + created);
            return;
        }
        Thread.sleep(3000);
        String publish = "https://graph.facebook.com/v21.0/" + userId + "/media_publish"
                + "?creation_id=" + enc(creationId)
                + "&access_token=" + enc(token);
        String result = send(publish);
        System.out.println("Instagram posted: " + item.getHead() + " -> " + result);
    }

    private String caption(NewsItem item) {
        String head = clean(item.getHead());
        String body = clean(item.getContent());
        if (body.length() > 500) body = body.substring(0, 500).trim() + "...";
        return head + "\n\n"
                + body + "\n\n"
                + "Stay connected with cinema. Download CinePulse now.\n"
                + playStore + "\n\n"
                + hashtags(item);
    }

    private String hashtags(NewsItem item) {
        List<String> tags = new ArrayList<>();
        tags.add("#CinePulse");
        tags.add("#MovieNews");
        tags.add("#Cinema");
        tags.add("#Film");
        String source = item.getSource() == null ? "" : item.getSource().toLowerCase(Locale.ROOT);
        String url = item.getUrl() == null ? "" : item.getUrl().toLowerCase(Locale.ROOT);
        if (source.contains("bollywood") || url.contains("bollywood")) tags.add("#Bollywood");
        else if (url.contains("timesofindia") || url.contains("indiatimes")) tags.add("#IndianCinema");
        else if (url.contains("korean")) tags.add("#KoreanCinema");
        else if (url.contains("allocine")) tags.add("#FrenchCinema");
        else tags.add("#Hollywood");
        String text = (item.getHead() + " " + item.getContent()).toLowerCase(Locale.ROOT);
        if (text.contains("trailer")) tags.add("#Trailer");
        if (text.contains("oscar") || text.contains("award")) tags.add("#Awards");
        if (text.contains("netflix") || text.contains("prime") || text.contains("disney")) tags.add("#Streaming");
        tags.add("#NowWatching");
        tags.add("#BoxOffice");
        return String.join(" ", tags);
    }

    private String send(String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder().uri(URI.create(url)).POST(HttpRequest.BodyPublishers.noBody()).build();
        return http.send(req, HttpResponse.BodyHandlers.ofString()).body();
    }

    private String field(String json, String name) {
        Matcher m = Pattern.compile("\"" + name + "\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }

    private String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private String clean(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }
}
