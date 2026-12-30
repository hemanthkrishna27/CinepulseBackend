package org.cinepulse.rss;

public class NewsItem {
    private String id;
    private String head;
    private String content;
    private String author;
    private String imgUrl;
    private String dateTime;
    private String url;
    private String source;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getHead() { return head; }
    public void setHead(String head) { this.head = head; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getAuthor() { return author; }
    public void setAuthor(String author) { this.author = author; }
    public String getImgUrl() { return imgUrl; }
    public void setImgUrl(String imgUrl) { this.imgUrl = imgUrl; }
    public String getDateTime() { return dateTime; }
    public void setDateTime(String dateTime) { this.dateTime = dateTime; }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
}
