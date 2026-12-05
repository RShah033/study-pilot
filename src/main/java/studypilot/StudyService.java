package studypilot;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** One method per feature. Each builds a prompt, calls Gemini and turns the JSON reply into objects. */
public class StudyService {
    private static final Gson GSON = new Gson();
    private static final int MAX_CHARS = 60_000;
    private final GeminiClient gemini;

    public StudyService(GeminiClient gemini) {
        this.gemini = gemini;
    }

    // ------------------------------------------------------------------ Analyse on upload: ranking + question bank
    public void analyse(Models.LectureDoc doc, int numQuestions) throws Exception {
        String prompt = """
                You are a study assistant for a university student who missed a lecture or took no notes.
                Read the lecture material below and respond with ONLY a JSON object of this shape:
                {
                  "title": "short lecture title",
                  "examLikelihood": <integer 1-10, how likely this material is to be examined>,
                  "examReason": "one sentence explaining the score (use any exam hints in the material)",
                  "studyMinutes": <integer, realistic minutes for a student to learn this from scratch>,
                  "questions": [
                    {"topic": "short topic label", "difficulty": "easy|medium|hard",
                     "question": "...", "answer": "a correct, concise model answer"}
                  ]
                }
                Produce exactly %d questions with a mix of easy, medium and hard.
                Only use facts that are in the material.

                LECTURE MATERIAL:
                %s
                """.formatted(numQuestions, cut(doc.text));
        Models.Analysis a = askJson(prompt, Models.Analysis.class, "low");

        doc.title = (a.title == null || a.title.isBlank()) ? doc.name : a.title;
        doc.examLikelihood = Math.max(1, Math.min(10, a.examLikelihood));
        doc.examReason = a.examReason == null ? "" : a.examReason;
        doc.studyMinutes = a.studyMinutes <= 0 ? 30 : a.studyMinutes;
        doc.questions = a.questions == null ? new ArrayList<>() : a.questions;
        doc.questions.removeIf(q -> q == null || q.question == null || q.answer == null);
        for (Models.Question q : doc.questions) {
            if (q.topic == null || q.topic.isBlank()) q.topic = doc.title;
            String d = q.difficulty == null ? "medium" : q.difficulty.toLowerCase().trim();
            q.difficulty = (d.equals("easy") || d.equals("hard")) ? d : "medium";
        }
        if (doc.questions.isEmpty()) throw new RuntimeException("Gemini returned no usable questions. Try again.");
    }

    // ------------------------------------------------------------------ Free-text marking + simpler re-explanation
    public Models.Grade grade(Models.Question q, String studentAnswer) throws Exception {
        if (studentAnswer.isBlank()) {
            Models.Grade g = new Models.Grade();
            g.correct = false;
            g.feedback = "No answer given.";
            g.simplerExplanation = q.answer;
            return g;
        }
        String prompt = """
                You are a supportive tutor marking a student's answer.
                Question (%s difficulty): %s
                Model answer: %s
                Student answer: %s

                Respond with ONLY JSON:
                {"correct": true or false (true if the student has the essential idea, even if worded differently),
                 "feedback": "1-2 sentences saying what was right or missing",
                 "simplerExplanation": "if incorrect: re-explain the concept simply with an everyday analogy in 3-4 sentences; if correct: empty string"}
                """.formatted(q.difficulty, q.question, q.answer, studentAnswer);
        Models.Grade g = askJson(prompt, Models.Grade.class, "low");
        if (g.feedback == null) g.feedback = "";
        if (g.simplerExplanation == null || g.simplerExplanation.isBlank()) g.simplerExplanation = q.answer;
        return g;
    }

    // ------------------------------------------------------------------ 1. Summary
    public Models.Summary summarise(String text) throws Exception {
        String prompt = """
                You are a study assistant. Summarise the lecture material below for a student who missed it.
                Respond with ONLY JSON of this shape:
                {
                  "title": "short lecture title",
                  "overview": "3-4 sentence plain-English overview of what the lecture is about",
                  "keyPoints": ["6-10 key points, one sentence each, in lecture order"],
                  "definitions": [{"term": "...", "meaning": "one-sentence definition"}],
                  "takeaway": "the single most important thing to remember",
                  "examTips": "1-2 sentences on what is most likely to be examined (use any hints in the material)"
                }
                Only use facts from the material.

                LECTURE MATERIAL:
                %s
                """.formatted(cut(text));
        Models.Summary s = askJson(prompt, Models.Summary.class, "low");
        if (s.keyPoints == null) s.keyPoints = new ArrayList<>();
        if (s.definitions == null) s.definitions = new ArrayList<>();
        s.keyPoints.removeIf(k -> k == null || k.isBlank());
        s.definitions.removeIf(d -> d == null || d.term == null || d.meaning == null);
        if (s.title == null) s.title = "Lecture summary";
        return s;
    }

    // ------------------------------------------------------------------ 2. Concepts to explain
    public List<Models.Concept> concepts(String text) throws Exception {
        String prompt = """
                List the 8-12 most important concepts a student must understand from this lecture material.
                Respond with ONLY JSON: {"concepts": [{"name": "concept name", "oneLine": "very short hint of what it is"}]}

                LECTURE MATERIAL:
                %s
                """.formatted(cut(text));
        List<Models.Concept> list = askJson(prompt, Models.ConceptList.class, "low").concepts;
        if (list == null) list = new ArrayList<>();
        list.removeIf(c -> c == null || c.name == null || c.name.isBlank());
        if (list.isEmpty()) throw new RuntimeException("Gemini found no concepts. Try again.");
        return list;
    }

    public List<Models.Explanation> explain(String text, List<String> conceptNames) throws Exception {
        String prompt = """
                You are a patient tutor. Explain each of these concepts to a student meeting them for the first time:
                %s

                For EACH concept give: a plain-English explanation (3-5 sentences), one everyday analogy,
                one short worked example, and one common mistake students make.
                Base everything on the lecture material below; add outside knowledge only to clarify.
                Respond with ONLY JSON:
                {"explanations": [{"concept": "...", "explanation": "...", "analogy": "...", "example": "...", "commonMistake": "..."}]}

                LECTURE MATERIAL:
                %s
                """.formatted(String.join("; ", conceptNames), cut(text));
        List<Models.Explanation> list = askJson(prompt, Models.ExplanationList.class, "medium").explanations;
        if (list == null) list = new ArrayList<>();
        list.removeIf(e -> e == null || e.concept == null || e.explanation == null);
        return list;
    }

    // ------------------------------------------------------------------ 3. Timed exam paper
    public Models.ExamPaper examPaper(String text, int minutes) throws Exception {
        int low = (int) Math.ceil(minutes * 0.85);
        String feedback = "";
        Models.ExamPaper paper = null;

        for (int attempt = 0; attempt < 3; attempt++) {
            String prompt = """
                    You are a university examiner. Write an exam-style paper on the lecture material below
                    that a well-prepared student can finish in exactly %d minutes (no extra reading time).

                    Rules:
                    - About 1 mark per minute. Order questions from easier to harder.
                    - Mix question types (short answer, explain/discuss, and calculation or problem solving where relevant).
                    - Give every question a realistic time in whole minutes.
                    - The minutes of ALL questions added together MUST be between %d and %d.
                    - Only test content that is in the material.
                    - "markScheme" is ONE string describing what a full-mark answer contains, points separated by semicolons.
                    %s

                    Respond with ONLY JSON:
                    {"title": "...", "instructions": "...", "totalMarks": 0, "totalMinutes": %d,
                     "questions": [{"number": 1, "type": "short answer", "text": "...", "marks": 4, "minutes": 4, "markScheme": "..."}]}

                    LECTURE MATERIAL:
                    %s
                    """.formatted(minutes, low, minutes, feedback, minutes, cut(text));
            paper = askJson(prompt, Models.ExamPaper.class, "medium");
            tidyExam(paper);
            int sum = totalMinutes(paper);
            if (sum <= minutes && sum >= low) break;
            feedback = "IMPORTANT: your last attempt had question times adding up to " + sum
                    + " minutes. They must add up to between " + low + " and " + minutes + ".";
        }
        fitToTime(paper, minutes);   // guarantees the limit even if Gemini keeps getting the sums wrong
        return paper;
    }

    private static void tidyExam(Models.ExamPaper p) {
        if (p.questions == null) p.questions = new ArrayList<>();
        p.questions.removeIf(q -> q == null || q.text == null || q.text.isBlank());
        if (p.questions.isEmpty()) throw new RuntimeException("Gemini returned an empty paper. Try again.");
        int n = 1;
        for (Models.ExamQuestion q : p.questions) {
            q.number = n++;
            if (q.type == null) q.type = "short answer";
            if (q.markScheme == null) q.markScheme = "";
            q.marks = Math.max(1, q.marks);
            q.minutes = Math.max(0, q.minutes);
        }
        if (p.title == null) p.title = "Practice exam paper";
        if (p.instructions == null) p.instructions = "Answer all questions.";
    }

    private static int totalMinutes(Models.ExamPaper p) {
        return p.questions.stream().mapToInt(q -> q.minutes).sum();
    }

    /** Rescales question times so the paper always fits inside the limit the student asked for. */
    private static void fitToTime(Models.ExamPaper p, int limit) {
        int sum = totalMinutes(p);
        if (sum == 0) {
            int each = Math.max(1, limit / p.questions.size());
            for (Models.ExamQuestion q : p.questions) q.minutes = each;
        } else if (sum > limit || sum < limit * 0.85) {
            double factor = (limit * 0.95) / sum;
            for (Models.ExamQuestion q : p.questions) q.minutes = Math.max(1, (int) Math.round(q.minutes * factor));
        }
        while (totalMinutes(p) > limit) {
            Models.ExamQuestion biggest = p.questions.get(0);
            for (Models.ExamQuestion q : p.questions) if (q.minutes > biggest.minutes) biggest = q;
            if (biggest.minutes <= 1) break;
            biggest.minutes--;
        }
        p.totalMinutes = totalMinutes(p);
        p.totalMarks = p.questions.stream().mapToInt(q -> q.marks).sum();
    }

    // ------------------------------------------------------------------ 4. Mind map
    public Models.MindNode mindmap(String text) throws Exception {
        String prompt = """
                Create a mind map of this lecture material for a student to revise from.
                Respond with ONLY a JSON tree: {"label": "central topic", "children": [{"label": "...", "children": [...]}]}
                Rules: 4-7 main branches; at most 3 levels below the centre; every label is 1-6 words;
                labels are plain text with no brackets, quotes or colons; group related ideas under one branch.

                LECTURE MATERIAL:
                %s
                """.formatted(cut(text));
        Models.MindNode root = askJson(prompt, Models.MindNode.class, "low");
        tidyMind(root, 0);
        if (root.children.isEmpty()) throw new RuntimeException("Gemini returned an empty mind map. Try again.");
        return root;
    }

    private static void tidyMind(Models.MindNode n, int depth) {
        if (n.label == null || n.label.isBlank()) n.label = "...";
        if (n.children == null || depth >= 4) n.children = new ArrayList<>();
        n.children.removeIf(c -> c == null);
        for (Models.MindNode c : n.children) tidyMind(c, depth + 1);
    }

    // ------------------------------------------------------------------ 5. Further resources
    public List<Models.Resource> resources(String text) throws Exception {
        String prompt = """
                Recommend 6-8 resources for a student who wants to study the topic of this lecture further.
                Include at least 3 well-known books or textbooks, plus free online options (course, video series, article).
                Rules:
                - Only recommend resources you are confident really exist. Give real titles and authors.
                - "url": include ONLY if you are certain of the exact address of a major, stable site; otherwise use "".
                  Never guess or invent a URL.
                - "type" is one of: book, course, video, website, paper. "level" is: beginner, intermediate or advanced.
                - "why": one sentence on how it helps with THIS lecture's content.
                Respond with ONLY JSON:
                {"resources": [{"type": "book", "title": "...", "author": "...", "level": "beginner", "why": "...", "url": ""}]}

                LECTURE MATERIAL:
                %s
                """.formatted(cut(text));
        List<Models.Resource> list = askJson(prompt, Models.ResourceList.class, "low").resources;
        if (list == null) list = new ArrayList<>();
        list.removeIf(r -> r == null || r.title == null || r.title.isBlank());
        for (Models.Resource r : list) buildLinks(r);
        return list;
    }

    /** Never trust a model-written link: keep it only if it loads, and always add safe search links. */
    private void buildLinks(Models.Resource r) {
        String type = r.type == null ? "" : r.type.toLowerCase();
        String query = enc(r.title + (r.author == null || r.author.isBlank() ? "" : " " + r.author));

        if (reachable(r.url)) {
            r.links.put("Direct link (checked)", r.url);
        } else {
            r.url = null;
        }
        if (type.contains("book")) {
            r.links.put("Find in Open Library", "https://openlibrary.org/search?q=" + query);
            r.links.put("Search Google Books", "https://www.google.com/search?tbm=bks&q=" + query);
        } else if (type.contains("paper")) {
            r.links.put("Search Google Scholar", "https://scholar.google.com/scholar?q=" + query);
        } else if (r.url == null) {
            r.links.put("Search the web", "https://www.google.com/search?q=" + query);
        }
    }

    private static boolean reachable(String url) {
        if (url == null || !url.startsWith("http")) return false;
        try {
            HttpClient client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(5)).build();
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("User-Agent", "Mozilla/5.0 StudyPilot")
                    .GET().build();
            int code = client.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
            return code >= 200 && code < 400;
        } catch (Exception e) {
            return false;
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ helpers
    private static String cut(String text) {
        return text.length() > MAX_CHARS ? text.substring(0, MAX_CHARS) : text;
    }

    /** Asks for JSON and parses it; Flash-Lite occasionally returns malformed JSON, so retry once. */
    private <T> T askJson(String prompt, Class<T> type, String thinking) throws Exception {
        JsonSyntaxException last = null;
        for (int i = 0; i < 2; i++) {
            try {
                T result = GSON.fromJson(clean(gemini.generate(prompt, true, thinking)), type);
                if (result != null) return result;
            } catch (JsonSyntaxException e) {
                last = e;
            }
        }
        throw new RuntimeException("Gemini did not return valid JSON twice. Try again. "
                + (last == null ? "" : last.getMessage()));
    }

    /** Strips markdown fences in case the model wraps its JSON. */
    private static String clean(String raw) {
        String s = raw.trim();
        if (s.startsWith("```")) {
            s = s.replaceFirst("^```[a-zA-Z]*", "");
            int end = s.lastIndexOf("```");
            if (end >= 0) s = s.substring(0, end);
        }
        return s.trim();
    }
}
