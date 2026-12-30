package org.cinepulse.firebase;

import org.cinepulse.config.SchedulerLock;
import org.cinepulse.instagram.InstagramService;
import org.cinepulse.rss.NewsService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class FirebaseSchedulers {

    private final NewsService newsService;
    private final FirebaseWriter firebaseWriter;
    private final InstagramService instagramService;

    @Value("${news.feeds}")
    private String newsFeedsRaw;

    @Value("${gossip.feeds}")
    private String gossipFeedsRaw;

    private final Set<String> seenArticles = ConcurrentHashMap.newKeySet();
    private final Set<String> seenGossip = ConcurrentHashMap.newKeySet();

    public FirebaseSchedulers(NewsService newsService, FirebaseWriter firebaseWriter, InstagramService instagramService) {
        this.newsService = newsService;
        this.firebaseWriter = firebaseWriter;
        this.instagramService = instagramService;
    }

    private List<String> feeds(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        return Arrays.stream(raw.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    @Scheduled(initialDelay = 10_000, fixedRate = 30 * 60 * 1000L)
    public void pushNews() {
        runSafely("News", () -> {
            var existing = firebaseWriter.loadExistingNewsUrls();
            seenArticles.addAll(existing);
            System.out.println("Skipping " + existing.size() + " articles already in Firebase");
            for (String feed : feeds(newsFeedsRaw)) {
                var items = newsService.fetchAndProcessFeed(feed, seenArticles);
                if (!items.isEmpty()) {
                    items.forEach(item -> {
                        if (item.getUrl() != null) seenArticles.add(FirebaseWriter.normalize(item.getUrl()));
                    });
                    firebaseWriter.writeNews(items);
                    instagramService.postAll(items);
                }
            }
        });
    }

    @Scheduled(initialDelay = 25_000, fixedRate = 30 * 60 * 1000L)
    public void pushGossip() {
        runSafely("Gossip", () -> {
            var existing = firebaseWriter.loadExistingGossipUrls();
            seenGossip.addAll(existing);
            System.out.println("Skipping " + existing.size() + " gossip items already in Firebase");
            for (String feed : feeds(gossipFeedsRaw)) {
                var items = newsService.fetchAndProcessGossip(feed, seenGossip);
                if (!items.isEmpty()) {
                    items.forEach(item -> {
                        if (item.getUrl() != null) seenGossip.add(FirebaseWriter.normalize(item.getUrl()));
                    });
                    firebaseWriter.writeGossip(items);
                }
            }
        });
    }

    @Scheduled(initialDelay = 60_000, fixedRate = 6 * 60 * 60 * 1000L)
    public void cleanupOldNews() {
        runSafely("Cleanup", () -> {
            int news = firebaseWriter.deleteOlderThanDays("news/data", 4);
            int gossip = firebaseWriter.deleteOlderThanDays("gossip/data", 4);
            System.out.println("Removed " + news + " news and " + gossip + " gossip older than 4 days");
        });
    }

    private void runSafely(String name, Runnable task) {
        if (SchedulerLock.LOCK.tryLock()) {
            try {
                System.out.println("▶ " + name);
                task.run();
            } finally {
                SchedulerLock.LOCK.unlock();
            }
        } else {
            System.out.println("Skipped " + name + " (lock held)");
        }
    }
}
