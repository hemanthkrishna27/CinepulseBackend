package org.cinepulse.gemini;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class GeminiService {

    private final RestClient restClient;

    private static final String API_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent";

    @Value("${gemini.api.key}")
    private String apiKey;

    public GeminiService(RestClient restClient) {
        this.restClient = restClient;
    }

    public String generateContent(String prompt) {
        try {
            GeminiRequest request = new GeminiRequest(prompt);
            String fullUrl = API_URL + "?key=" + apiKey;

            GeminiResponse response = restClient.post()
                    .uri(fullUrl)
                    .body(request)
                    .retrieve()
                    .body(GeminiResponse.class);

            if (response != null && response.getCandidates() != null && !response.getCandidates().isEmpty()) {
                String text = response.getCandidates().get(0).getContent().getParts().get(0).getText();
                return text.replace("```json", "").replace("```", "").trim();
            }
        } catch (Exception e) {
            System.err.println("Gemini call failed: " + e.getMessage());
        }
        return null;
    }

    public String buildNewsRephrasePrompt(String articlesJson) {
        return """
                You are a professional movie news editor. Rephrase and summarize the following articles into clean JSON.
                IMPORTANT: Always write the output in English only. If the source article is in another language (French, German, Spanish, Japanese, Italian, Korean, Hindi, etc.), translate and summarize it into clear, natural English.

                Rules:
                - Output ONLY valid JSON (array of objects). No markdown, no extra text.
                - Each object must have exactly these fields:
                  "head" (rephrased English title, natural and engaging, not identical to original),
                  "content" (exactly ~60 words English summary of the story; if details are thin, infer carefully from the title/context),
                  "imgUrl" (keep original or empty string),
                  "dateTime" (ISO or original date string),
                  "url" (original link),
                  "author" (original or "Staff")
                - Keep factual accuracy. Do not invent major plot points.
                - Language must always be English for both "head" and "content".

                Articles JSON:
                """ + articlesJson;
    }

    public String buildGossipPrompt(String articlesJson) {
        return """
                You are a celebrity gossip editor. Rephrase the following items into clean JSON.
                Always write in English. Translate if the source is not English.

                Rules:
                - Output ONLY a valid JSON array. No markdown.
                - Each object must have:
                  "head" (short English headline),
                  "content" (about 60 words, the gossip in English),
                  "imgUrl" (keep original or empty string),
                  "dateTime" (original date string),
                  "url" (original link),
                  "author" (original or "Staff")
                - Keep the facts. Do not invent quotes or relationships.

                Articles JSON:
                """ + articlesJson;
    }
}
