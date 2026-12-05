package studypilot;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Minimal client for the Gemini generateContent REST endpoint (Gemini 3.5 Flash-Lite). */
public class GeminiClient {
    public static final String DEFAULT_MODEL = "gemini-3.5-flash-lite";
    private static final String BASE = "https://generativelanguage.googleapis.com/v1beta/models/";

    private final String apiKey;
    private final String model;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20)).build();

    public GeminiClient(String apiKey, String model) {
        this.apiKey = apiKey;
        this.model = model;
    }

    public String model() {
        return model;
    }

    /**
     * @param json     true = ask Gemini for raw JSON output
     * @param thinking thinking level ("low", "medium", "high") or null for the model default
     */
    public String generate(String prompt, boolean json, String thinking) throws Exception {
        HttpResponse<String> response = send(buildBody(prompt, json, thinking));

        // If this model rejects the thinking setting, retry once with the model default.
        if (response.statusCode() == 400 && thinking != null) {
            response = send(buildBody(prompt, json, null));
        }
        if (response.statusCode() != 200) {
            throw new RuntimeException("Gemini API error " + response.statusCode() + ": " + response.body());
        }
        return extractText(response.body());
    }

    private JsonObject buildBody(String prompt, boolean json, String thinking) {
        JsonObject part = new JsonObject();
        part.addProperty("text", prompt);
        JsonArray parts = new JsonArray();
        parts.add(part);
        JsonObject content = new JsonObject();
        content.addProperty("role", "user");   // last item must be a user turn for Gemini 3.5
        content.add("parts", parts);
        JsonArray contents = new JsonArray();
        contents.add(content);

        JsonObject body = new JsonObject();
        body.add("contents", contents);

        JsonObject cfg = new JsonObject();
        if (json) cfg.addProperty("responseMimeType", "application/json");
        if (thinking != null) {
            JsonObject t = new JsonObject();
            t.addProperty("thinkingLevel", thinking);
            cfg.add("thinkingConfig", t);
        }
        if (!cfg.isEmpty()) body.add("generationConfig", cfg);
        return body;
    }

    private HttpResponse<String> send(JsonObject body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(BASE + model + ":generateContent"))
                .timeout(Duration.ofSeconds(120))
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();

        HttpResponse<String> response = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
            int code = response.statusCode();
            if (code == 429 || code >= 500) {      // rate limited / overloaded: back off and retry
                Thread.sleep(2000L * attempt);
                continue;
            }
            break;
        }
        return response;
    }

    private static String extractText(String responseBody) {
        JsonObject root = JsonParser.parseString(responseBody).getAsJsonObject();
        JsonArray candidates = root.getAsJsonArray("candidates");
        if (candidates == null || candidates.isEmpty()) {
            throw new RuntimeException("Gemini returned no candidates (the content may have been blocked).");
        }
        JsonObject content = candidates.get(0).getAsJsonObject().getAsJsonObject("content");
        if (content == null || !content.has("parts")) {
            throw new RuntimeException("Gemini returned an empty reply. Try again.");
        }
        StringBuilder sb = new StringBuilder();
        for (JsonElement p : content.getAsJsonArray("parts")) {
            JsonObject po = p.getAsJsonObject();
            // skip any "thought" parts; keep only the answer text
            boolean thought = po.has("thought") && po.get("thought").getAsBoolean();
            if (!thought && po.has("text")) sb.append(po.get("text").getAsString());
        }
        return sb.toString();
    }
}
