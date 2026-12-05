package studypilot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Plain data classes that Gemini's JSON replies are parsed into (via Gson). */
public class Models {

    /** A lecture the student loaded, plus everything generated for it (saved between sessions). */
    public static class LectureDoc {
        public String name;
        public String text;
        // set when the lecture is added (analysis)
        public String title;
        public int examLikelihood;      // 1..10
        public String examReason;
        public int studyMinutes;
        public List<Question> questions = new ArrayList<>();
        // filled on demand
        public Summary summary;
        public List<Concept> concepts;
    }

    /** What Gemini returns when a lecture is first analysed. */
    public static class Analysis {
        public String title;
        public int examLikelihood;
        public String examReason;
        public int studyMinutes;
        public List<Question> questions = new ArrayList<>();
    }

    // ---- Quiz ----
    public static class Question {
        public String topic;
        public String difficulty;   // easy | medium | hard
        public String question;
        public String answer;
    }

    public static class Grade {
        public boolean correct;
        public String feedback;
        public String simplerExplanation;
    }

    public static class TopicStat {
        public int attempts;
        public int wrong;

        /** Smoothed so one slip does not read as 100% weak; untested topics sit at 0.5. */
        public double weakness() {
            return (wrong + 0.5) / (attempts + 1.0);
        }
    }

    // ---- Requirement 1: summary ----
    public static class Term {
        public String term;
        public String meaning;
    }

    public static class Summary {
        public String title;
        public String overview;
        public List<String> keyPoints = new ArrayList<>();
        public List<Term> definitions = new ArrayList<>();
        public String takeaway;
        public String examTips;
    }

    // ---- Requirement 2: concept explanations ----
    public static class Concept {
        public String name;
        public String oneLine;
    }

    public static class ConceptList {
        public List<Concept> concepts = new ArrayList<>();
    }

    public static class Explanation {
        public String concept;
        public String explanation;
        public String analogy;
        public String example;
        public String commonMistake;
    }

    public static class ExplanationList {
        public List<Explanation> explanations = new ArrayList<>();
    }

    // ---- Requirement 3: timed exam paper ----
    public static class ExamQuestion {
        public int number;
        public String type;
        public String text;
        public int marks;
        public int minutes;
        public String markScheme;
    }

    public static class ExamPaper {
        public String title;
        public String instructions;
        public int totalMarks;
        public int totalMinutes;
        public List<ExamQuestion> questions = new ArrayList<>();
    }

    // ---- Requirement 4: mind map ----
    public static class MindNode {
        public String label;
        public List<MindNode> children = new ArrayList<>();
    }

    // ---- Requirement 5: further resources ----
    public static class Resource {
        public String type;      // book | website | course | video | paper
        public String title;
        public String author;
        public String level;     // beginner | intermediate | advanced
        public String why;
        public String url;       // only kept if it was checked and works
        public Map<String, String> links = new LinkedHashMap<>();   // label -> URL, built by our code
    }

    public static class ResourceList {
        public List<Resource> resources = new ArrayList<>();
    }
}
