package studypilot;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Scanner;
import java.util.Set;

public class Main {
    private static final String[] LEVELS = {"easy", "medium", "hard"};

    private final Scanner in = new Scanner(System.in);
    private final Store store = new Store();
    private final StudyService study;
    private final Exporter exporter = new Exporter(Path.of("output"));
    private final List<Models.LectureDoc> lectures = store.lectures;
    private Models.LectureDoc current = lectures.isEmpty() ? null : lectures.get(lectures.size() - 1);

    public Main(StudyService study) {
        this.study = study;
    }

    public static void main(String[] args) {
        String key = System.getenv("GEMINI_API_KEY");
        if (key == null || key.isBlank()) {
            System.out.println("Set the GEMINI_API_KEY environment variable first (see README).");
            return;
        }
        String model = System.getenv().getOrDefault("GEMINI_MODEL", GeminiClient.DEFAULT_MODEL);
        new Main(new StudyService(new GeminiClient(key, model))).run();
    }

    private void run() {
        System.out.println("=== StudyPilot: turn a pile of lectures into a study plan ===");
        while (true) {
            System.out.println("\nCurrent lecture: " + (current == null ? "(none loaded)" : current.title)
                    + "   |   Lectures saved: " + lectures.size());
            System.out.println("""
                    1) Upload a lecture (PDF slides, .txt or .md)
                    2) Rank lectures by how likely they are to be examined
                    3) Summarise the lecture
                    4) Explain concepts I'm unsure about
                    5) Make a mind map (HTML, FreeMind, Mermaid, Markdown)
                    6) Adaptive quiz (free-text answers, weak topics first)
                    7) Weak-topic report
                    8) Build an exam-style paper for the time I have
                    9) Export flashcards (CSV for Anki / Quizlet)
                    10) Books and resources for further study
                    11) Switch lecture
                    0) Quit""");
            String choice = ask("> ");
            try {
                switch (choice) {
                    case "1" -> upload();
                    case "2" -> { if (anyLectures()) rank(); }
                    case "3" -> { if (ready()) summarise(); }
                    case "4" -> { if (ready()) explain(); }
                    case "5" -> { if (ready()) mindmap(); }
                    case "6" -> { if (anyLectures()) quiz(); }
                    case "7" -> weakTopics();
                    case "8" -> { if (ready()) exam(); }
                    case "9" -> { if (anyLectures()) flashcards(); }
                    case "10" -> { if (ready()) resources(); }
                    case "11" -> switchLecture();
                    case "0" -> { return; }
                    default -> System.out.println("Pick a number from the menu.");
                }
            } catch (Exception e) {
                System.out.println("Something went wrong: " + e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------ 1. upload (PDF or text)
    private void upload() throws Exception {
        String raw = ask("Path to lecture file (you can drag the file into this window): ");
        String path = raw.replace("\"", "").replace("'", "").replace("\\ ", " ").trim();
        if (path.startsWith("~")) path = System.getProperty("user.home") + path.substring(1);
        File f = new File(path);
        if (!f.exists() || f.isDirectory()) {
            System.out.println("File not found.");
            return;
        }
        String text = readFile(f);
        if (text.isBlank()) {
            System.out.println("No text could be read (scanned PDFs need OCR first).");
            return;
        }
        Models.LectureDoc doc = new Models.LectureDoc();
        doc.name = f.getName();
        doc.text = text;
        int n = askInt("How many practice questions? (default 10): ", 10);
        System.out.println("Analysing with Gemini...");
        study.analyse(doc, Math.max(3, Math.min(n, 30)));

        lectures.removeIf(l -> l.name.equals(doc.name));
        lectures.add(doc);
        current = doc;
        store.save();
        System.out.printf("Added: %s%nExam likelihood %d/10 (%s)%nEstimated catch-up time: %d min | %d practice questions ready%n",
                doc.title, doc.examLikelihood, doc.examReason, doc.studyMinutes, doc.questions.size());
    }

    private static String readFile(File f) throws IOException {
        if (f.getName().toLowerCase().endsWith(".pdf")) {
            try (PDDocument doc = Loader.loadPDF(f)) {
                return new PDFTextStripper().getText(doc);
            }
        }
        return Files.readString(f.toPath());
    }

    // ------------------------------------------------------------ 2. rank by exam likelihood
    private void rank() {
        List<Models.LectureDoc> sorted = new ArrayList<>(lectures);
        sorted.sort(Comparator.comparingInt((Models.LectureDoc l) -> l.examLikelihood).reversed());
        System.out.println("\nStudy these in this order (most likely to be examined first):");
        int i = 1, total = 0;
        for (Models.LectureDoc l : sorted) {
            System.out.printf("%d. [%d/10] %s (~%d min)%n   %s%n", i++, l.examLikelihood, l.title, l.studyMinutes, l.examReason);
            total += l.studyMinutes;
        }
        System.out.println("\nTotal catch-up time: about " + total + " minutes.");
    }

    // ------------------------------------------------------------ 3. summary
    private void summarise() throws Exception {
        if (current.summary == null) {
            System.out.println("Summarising with Gemini...");
            current.summary = study.summarise(current.text);
            store.save();
        }
        Models.Summary s = current.summary;
        System.out.println("\n=== " + s.title + " ===");
        System.out.println(s.overview);
        System.out.println("\nKey points:");
        for (String k : s.keyPoints) System.out.println(" * " + k);
        if (!s.definitions.isEmpty()) {
            System.out.println("\nKey terms:");
            for (Models.Term t : s.definitions) System.out.println(" - " + t.term + ": " + t.meaning);
        }
        System.out.println("\nRemember: " + s.takeaway);
        System.out.println("Exam tips: " + s.examTips);
        System.out.println("\nSaved to " + exporter.summary(current.name, s));
    }

    // ------------------------------------------------------------ 4. explain concepts
    private void explain() throws Exception {
        if (current.concepts == null) {
            System.out.println("Finding the main concepts...");
            current.concepts = study.concepts(current.text);
            store.save();
        }
        List<Models.Explanation> all = new ArrayList<>();
        while (true) {
            System.out.println("\nConcepts in this lecture:");
            for (int i = 0; i < current.concepts.size(); i++) {
                Models.Concept c = current.concepts.get(i);
                System.out.printf("%2d) %s%s%n", i + 1, c.name, c.oneLine == null ? "" : "  -  " + c.oneLine);
            }
            String input = ask("Which ones should I explain? (e.g. 1,3,5 or all; blank to stop): ");
            if (input.isBlank()) break;

            List<String> chosen = parseSelection(input, current.concepts);
            if (chosen.isEmpty()) {
                System.out.println("I didn't understand that selection.");
                continue;
            }
            System.out.println("Explaining " + chosen.size() + " concept(s)...");
            List<Models.Explanation> result = study.explain(current.text, chosen);
            for (Models.Explanation e : result) {
                System.out.println("\n--- " + e.concept + " ---");
                System.out.println(e.explanation);
                System.out.println("Analogy: " + e.analogy);
                System.out.println("Example: " + e.example);
                System.out.println("Common mistake: " + e.commonMistake);
            }
            all.addAll(result);
            if (!ask("\nExplain more concepts? (y/n): ").toLowerCase().startsWith("y")) break;
        }
        if (!all.isEmpty()) System.out.println("\nSaved to " + exporter.explanations(current.name, all));
    }

    private static List<String> parseSelection(String input, List<Models.Concept> concepts) {
        Set<Integer> picks = new LinkedHashSet<>();
        if (input.trim().equalsIgnoreCase("all")) {
            for (int i = 1; i <= concepts.size(); i++) picks.add(i);
        } else {
            for (String part : input.split("[,\\s]+")) {
                try {
                    int n = Integer.parseInt(part);
                    if (n >= 1 && n <= concepts.size()) picks.add(n);
                } catch (NumberFormatException ignored) { }
            }
        }
        List<String> names = new ArrayList<>();
        for (int n : picks) names.add(concepts.get(n - 1).name);
        return names;
    }

    // ------------------------------------------------------------ 5. mind map
    private void mindmap() throws Exception {
        System.out.println("Building mind map...");
        Models.MindNode root = study.mindmap(current.text);
        System.out.println("\n" + Exporter.mindmapOutline(root));
        System.out.println("Exported (open the .html in your browser):");
        for (Path p : exporter.mindmap(current.name, root)) System.out.println("  " + p);
    }

    // ------------------------------------------------------------ 6. adaptive quiz + free-text marking
    private void quiz() throws Exception {
        List<Models.Question> pool = new ArrayList<>();
        for (Models.LectureDoc l : lectures) pool.addAll(l.questions);
        if (pool.isEmpty()) {
            System.out.println("No questions yet. Upload a lecture first.");
            return;
        }
        int total = Math.max(1, Math.min(askInt("How many questions? (default 5): ", 5), pool.size()));
        int level = 1;   // start on medium
        int score = 0;

        for (int i = 1; i <= total; i++) {
            Models.Question q = nextQuestion(pool, LEVELS[level]);
            pool.remove(q);
            System.out.printf("%nQ%d [%s | %s]%n%s%n", i, q.difficulty, q.topic, q.question);
            String answer = ask("Your answer (blank to skip): ");
            System.out.println("Marking...");
            Models.Grade g = study.grade(q, answer);
            store.record(q.topic, g.correct);
            if (g.correct) {
                score++;
                level = Math.min(2, level + 1);
                System.out.println("Correct! " + g.feedback);
            } else {
                level = Math.max(0, level - 1);
                System.out.println("Not quite. " + g.feedback);
                System.out.println("Simpler explanation: " + g.simplerExplanation);
                System.out.println("Model answer: " + q.answer);
            }
        }
        System.out.printf("%nScore: %d/%d. See option 7 for what to revise next.%n", score, total);
    }

    /** Prefers the current difficulty and, within it, the student's weakest topic (ties are random). */
    private Models.Question nextQuestion(List<Models.Question> pool, String difficulty) {
        List<Models.Question> shuffled = new ArrayList<>(pool);
        Collections.shuffle(shuffled);
        return shuffled.stream()
                .sorted(Comparator
                        .comparing((Models.Question q) -> !q.difficulty.equalsIgnoreCase(difficulty))
                        .thenComparingDouble(q -> -store.weakness(q.topic)))
                .findFirst().orElseThrow();
    }

    // ------------------------------------------------------------ 7. weak-topic tracking
    private void weakTopics() {
        if (store.progress.isEmpty()) {
            System.out.println("No quiz results yet. Try option 6 first.");
            return;
        }
        System.out.println("\nWeakest topics first (saved between sessions):");
        store.progress.entrySet().stream()
                .sorted((a, b) -> Double.compare(b.getValue().weakness(), a.getValue().weakness()))
                .forEach(e -> System.out.printf(" %-35s %d wrong of %d attempts%n",
                        e.getKey(), e.getValue().wrong, e.getValue().attempts));
        System.out.println("\nThe quiz asks about these first. Use option 4 to get the top ones explained.");
    }

    // ------------------------------------------------------------ 8. timed exam paper
    private void exam() throws Exception {
        int minutes = askInt("How many minutes do you have? (10-240): ", 0);
        if (minutes < 10 || minutes > 240) {
            System.out.println("Please enter a number between 10 and 240.");
            return;
        }
        System.out.println("Designing a " + minutes + "-minute paper...");
        Models.ExamPaper p = study.examPaper(current.text, minutes);

        System.out.printf("%n=== %s ===%nTime: %d minutes | Marks: %d%n%s%n", p.title, p.totalMinutes, p.totalMarks, p.instructions);
        for (Models.ExamQuestion q : p.questions) {
            System.out.printf("%nQ%d [%d marks, ~%d min] (%s)%n%s%n", q.number, q.marks, q.minutes, q.type, q.text);
        }
        List<Path> files = exporter.exam(current.name, p);
        System.out.println("\nPaper and mark scheme saved:");
        files.forEach(path -> System.out.println("  " + path));
    }

    // ------------------------------------------------------------ 9. flashcards
    private void flashcards() throws IOException {
        System.out.println("Saved " + exporter.flashcards(lectures) + "\n(import into Anki or Quizlet: Front,Back columns)");
    }

    // ------------------------------------------------------------ 10. resources
    private void resources() throws Exception {
        System.out.println("Finding resources and checking links (takes a few seconds)...");
        List<Models.Resource> list = study.resources(current.text);
        for (Models.Resource r : list) {
            System.out.printf("%n[%s | %s] %s%s%n   %s%n", r.type, r.level, r.title,
                    r.author == null || r.author.isBlank() ? "" : " by " + r.author, r.why);
            r.links.forEach((label, url) -> System.out.println("   " + label + ": " + url));
        }
        System.out.println("\nSaved to " + exporter.resources(current.name, list));
    }

    // ------------------------------------------------------------ helpers
    private void switchLecture() {
        if (!anyLectures()) return;
        for (int i = 0; i < lectures.size(); i++) System.out.printf("%d) %s%n", i + 1, lectures.get(i).title);
        int n = askInt("Which one? ", 0);
        if (n >= 1 && n <= lectures.size()) current = lectures.get(n - 1);
    }

    private boolean anyLectures() {
        if (lectures.isEmpty()) {
            System.out.println("Upload a lecture first (option 1). Try samples/sample_lecture.txt.");
            return false;
        }
        return true;
    }

    private boolean ready() {
        if (!anyLectures()) return false;
        if (current == null) current = lectures.get(0);
        return true;
    }

    private String ask(String prompt) {
        System.out.print(prompt);
        return in.hasNextLine() ? in.nextLine().trim() : "0";
    }

    private int askInt(String prompt, int fallback) {
        try {
            return Integer.parseInt(ask(prompt));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
