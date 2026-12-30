package org.cinepulse.rss;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rometools.modules.content.ContentModule;
import com.rometools.modules.mediarss.MediaEntryModule;
import com.rometools.modules.mediarss.MediaModule;
import com.rometools.modules.mediarss.types.MediaContent;
import com.rometools.modules.mediarss.types.Thumbnail;
import com.rometools.rome.feed.synd.SyndEntry;
import com.rometools.rome.feed.synd.SyndFeed;
import com.rometools.rome.io.SyndFeedInput;
import com.rometools.rome.io.XmlReader;
import org.cinepulse.firebase.FirebaseWriter;
import org.cinepulse.gemini.GeminiService;
import org.jsoup.Jsoup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URL;
import java.time.Instant;
import java.util.*;

@Service
public class NewsService {

    private static final Logger log = LoggerFactory.getLogger(NewsService.class);

    private final GeminiService geminiService;
    private final ObjectMapper objectMapper;

    public NewsService(GeminiService geminiService, ObjectMapper objectMapper) {
        this.geminiService = geminiService;
        this.objectMapper = objectMapper;
    }

    public List<NewsItem> fetchAndProcessFeed(String feedUrl, Set<String> seenLinks) {
        return process(feedUrl, seenLinks, false);
    }

    public List<NewsItem> fetchAndProcessGossip(String feedUrl, Set<String> seenLinks) {
        return process(feedUrl, seenLinks, true);
    }

    private List<NewsItem> process(String feedUrl, Set<String> seenLinks, boolean gossip) {
        log.info("Processing feed: {}", feedUrl);
        try {
            SyndFeedInput input = new SyndFeedInput();
            SyndFeed feed = input.build(new XmlReader(new URL(feedUrl)));
            List<SyndEntry> entries = feed.getEntries();

            if (entries == null || entries.isEmpty()) {
                log.info("No entries in {}", feedUrl);
                return Collections.emptyList();
            }

            List<Map<String, Object>> rawArticles = new ArrayList<>();

            for (SyndEntry entry : entries) {
                String link = entry.getLink();
                if (link == null || link.isBlank()) continue;
                String key = FirebaseWriter.normalize(link);
                if (seenLinks.contains(key)) {
                    continue;
                }

                String html = "";
                try {
                    ContentModule content = (ContentModule) entry.getModule(ContentModule.URI);
                    if (content != null && content.getContents() != null) {
                        html = content.getContents().toString();
                    }
                } catch (Exception ignored) {}

                String plain = Jsoup.parse(html).text();
                String description = (entry.getDescription() != null ? entry.getDescription().getValue() : "") + " " + plain;

                // --- Image extraction (multiple fallbacks) ---
                String img = null;

                // 1. Enclosure
                if (entry.getEnclosures() != null && !entry.getEnclosures().isEmpty()) {
                    img = entry.getEnclosures().get(0).getUrl();
                }

                // 2. MediaEntryModule (media:content / media:thumbnail) — Deadline, Variety, THR
                if (img == null || img.isBlank()) {
                    try {
                        MediaEntryModule media = (MediaEntryModule) entry.getModule(MediaModule.URI);
                        if (media != null) {
                            // Prefer media:content
                            MediaContent[] contents = media.getMediaContents();
                            if (contents != null && contents.length > 0 && contents[0].getReference() != null) {
                                img = contents[0].getReference().toString();
                            }
                            // Fallback to media:thumbnail via metadata
                            if ((img == null || img.isBlank()) && media.getMetadata() != null) {
                                Thumbnail[] thumbs = media.getMetadata().getThumbnail();
                                if (thumbs != null && thumbs.length > 0 && thumbs[0].getUrl() != null) {
                                    img = thumbs[0].getUrl().toString();
                                }
                            }
                        }
                    } catch (Exception ignored) {}
                }

                // 3. First <img> in content HTML
                if ((img == null || img.isBlank()) && !html.isBlank()) {
                    var doc = Jsoup.parse(html, link != null ? link : feedUrl);
                    var imgTag = doc.selectFirst("img[src]");
                    if (imgTag != null) {
                        img = imgTag.absUrl("src");
                    }
                }

                // 4. First <img> in description
                if ((img == null || img.isBlank()) && entry.getDescription() != null) {
                    var doc = Jsoup.parse(entry.getDescription().getValue(), link != null ? link : feedUrl);
                    var imgTag = doc.selectFirst("img[src]");
                    if (imgTag != null) {
                        img = imgTag.absUrl("src");
                    }
                }

                // 5. media:content url attribute via raw foreign markup (Bollywood Hungama etc.)
                if ((img == null || img.isBlank()) && entry.getForeignMarkup() != null) {
                    for (var el : entry.getForeignMarkup()) {
                        if (el == null) continue;
                        String name = el.getName();
                        if (name != null && (name.equalsIgnoreCase("content") || name.equalsIgnoreCase("thumbnail"))) {
                            String urlAttr = el.getAttributeValue("url");
                            if (urlAttr != null && !urlAttr.isBlank()) {
                                img = urlAttr;
                                break;
                            }
                        }
                    }
                }

                // 6. Fallback: scrape og:image from the article page (Italy, Korea, etc.)
                if ((img == null || img.isBlank()) && link != null && link.startsWith("http")) {
                    try {
                        var pageDoc = Jsoup.connect(link)
                                .userAgent("Mozilla/5.0")
                                .timeout(8000)
                                .get();
                        String og = pageDoc.select("meta[property=og:image], meta[name=og:image], meta[property=twitter:image]")
                                .attr("content");
                        if (og != null && !og.isBlank()) {
                            img = og;
                        }
                    } catch (Exception ignored) {}
                }

                // Make image absolute if still relative
                if (img != null && !img.isBlank() && !img.startsWith("http")) {
                    try {
                        URL base = new URL(link != null ? link : feedUrl);
                        img = new URL(base, img).toString();
                    } catch (Exception ignored) {}
                }

                // Force absolute article URL
                String absoluteLink = link;
                if (absoluteLink != null && !absoluteLink.startsWith("http")) {
                    try {
                        URL base = new URL(feedUrl);
                        absoluteLink = new URL(base, absoluteLink).toString();
                    } catch (Exception ignored) {}
                }
                String absoluteKey = FirebaseWriter.normalize(absoluteLink);
                if (seenLinks.contains(absoluteKey)) {
                    continue;
                }
                seenLinks.add(absoluteKey);

                Map<String, Object> art = new LinkedHashMap<>();
                art.put("title", entry.getTitle());
                art.put("link", absoluteLink != null ? absoluteLink : "");
                art.put("author", entry.getAuthor() != null ? entry.getAuthor() : "Staff");
                art.put("imgUrl", img != null ? img : "");
                art.put("dateTime", toUtc(entry.getPublishedDate()));
                art.put("description", description.trim());
                art.put("source", gossip ? "Gossip" : sourceOf(feedUrl));

                rawArticles.add(art);
            }

            if (rawArticles.isEmpty()) {
                log.info("No new articles in {}", feedUrl);
                return Collections.emptyList();
            }

            String articlesJson = objectMapper.writeValueAsString(rawArticles);
            String prompt = gossip
                    ? geminiService.buildGossipPrompt(articlesJson)
                    : geminiService.buildNewsRephrasePrompt(articlesJson);
            String geminiJson = geminiService.generateContent(prompt);

            if (geminiJson == null || geminiJson.isBlank()) {
                log.warn("Gemini returned empty for {}", feedUrl);
                return Collections.emptyList();
            }

            JsonNode root = objectMapper.readTree(geminiJson);
            List<NewsItem> items;
            if (root.isArray()) {
                items = objectMapper.convertValue(root, new TypeReference<List<NewsItem>>() {});
            } else if (root.isObject() && root.has("articles")) {
                items = objectMapper.convertValue(root.get("articles"), new TypeReference<List<NewsItem>>() {});
            } else {
                items = List.of(objectMapper.treeToValue(root, NewsItem.class));
            }

            // Always force the original absolute URL and image (don't trust Gemini to keep them)
            for (int i = 0; i < items.size() && i < rawArticles.size(); i++) {
                String originalUrl = (String) rawArticles.get(i).get("link");
                if (originalUrl != null && !originalUrl.isBlank()) {
                    items.get(i).setUrl(originalUrl);
                }
                String originalImg = (String) rawArticles.get(i).get("imgUrl");
                if (originalImg != null && !originalImg.isBlank()) {
                    items.get(i).setImgUrl(originalImg);
                }
                items.get(i).setSource((String) rawArticles.get(i).get("source"));
                Object originalDate = rawArticles.get(i).get("dateTime");
                if (originalDate != null && !originalDate.toString().isBlank()) {
                    items.get(i).setDateTime(originalDate.toString());
                }
            }

            log.info("Processed {} new articles from {}", items.size(), feedUrl);
            return items;

        } catch (Exception e) {
            log.error("Failed to process feed {}: {}", feedUrl, e.getMessage());
            return Collections.emptyList();
        }
    }

    private String toUtc(Date date) {
        if (date == null) return "";
        return date.toInstant().toString();
    }

    private String sourceOf(String feedUrl) {
        String u = feedUrl == null ? "" : feedUrl.toLowerCase();
        if (u.contains("bollywoodhungama")) return "Bollywood";
        if (u.contains("timesofindia") || u.contains("indiatimes")) return "India";
        if (u.contains("allocine")) return "France";
        if (u.contains("filmstarts")) return "Germany";
        if (u.contains("sensacine")) return "Spain";
        if (u.contains("eiga.com")) return "Japan";
        if (u.contains("ansa.it")) return "Italy";
        if (u.contains("koreanfilm")) return "Korea";
        return "Hollywood";
    }
}
