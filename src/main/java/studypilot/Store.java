package studypilot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Saves lectures and weak-topic progress as JSON in ./data so they survive between sessions. */
public class Store {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path dir = Path.of("data");
    private final Path lecturesFile = dir.resolve("lectures.json");
    private final Path progressFile = dir.resolve("progress.json");

    public List<Models.LectureDoc> lectures = new ArrayList<>();
    public Map<String, Models.TopicStat> progress = new LinkedHashMap<>();

    public Store() {
        try {
            Files.createDirectories(dir);
            if (Files.exists(lecturesFile)) {
                List<Models.LectureDoc> saved = GSON.fromJson(Files.readString(lecturesFile),
                        new TypeToken<List<Models.LectureDoc>>() {}.getType());
                if (saved != null) lectures = saved;
            }
            if (Files.exists(progressFile)) {
                Map<String, Models.TopicStat> saved = GSON.fromJson(Files.readString(progressFile),
                        new TypeToken<LinkedHashMap<String, Models.TopicStat>>() {}.getType());
                if (saved != null) progress = saved;
            }
        } catch (Exception e) {
            System.out.println("Could not read saved data (starting fresh): " + e.getMessage());
        }
    }

    public void save() {
        try {
            Files.writeString(lecturesFile, GSON.toJson(lectures));
            Files.writeString(progressFile, GSON.toJson(progress));
        } catch (IOException e) {
            System.out.println("Could not save data: " + e.getMessage());
        }
    }

    public void record(String topic, boolean correct) {
        Models.TopicStat s = progress.computeIfAbsent(topic.toLowerCase(), k -> new Models.TopicStat());
        s.attempts++;
        if (!correct) s.wrong++;
        save();
    }

    public double weakness(String topic) {
        Models.TopicStat s = progress.get(topic.toLowerCase());
        return s == null ? 0.5 : s.weakness();
    }
}
