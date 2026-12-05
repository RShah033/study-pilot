package studypilot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Writes everything the student can take away into the ./output folder. */
public class Exporter {
    private final Path dir;

    public Exporter(Path dir) {
        this.dir = dir;
    }

    private Path write(String fileName, String content) throws IOException {
        Files.createDirectories(dir);
        Path p = dir.resolve(fileName);
        Files.writeString(p, content);
        return p.toAbsolutePath();
    }

    public static String slug(String name) {
        String base = name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : name;
        String s = base.replaceAll("[^A-Za-z0-9]+", "-").replaceAll("^-|-$", "");
        return s.isEmpty() ? "lecture" : s.toLowerCase();
    }

    // ------------------------------------------------------------ summary
    public Path summary(String lectureName, Models.Summary s) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(s.title).append("\n\n");
        sb.append("## Overview\n").append(nz(s.overview)).append("\n\n");
        sb.append("## Key points\n");
        for (String k : s.keyPoints) sb.append("- ").append(k).append('\n');
        if (!s.definitions.isEmpty()) {
            sb.append("\n## Key terms\n");
            for (Models.Term t : s.definitions) sb.append("- **").append(t.term).append("**: ").append(t.meaning).append('\n');
        }
        sb.append("\n## Remember this\n").append(nz(s.takeaway)).append("\n");
        sb.append("\n## Exam tips\n").append(nz(s.examTips)).append("\n");
        return write(slug(lectureName) + "-summary.md", sb.toString());
    }

    // ------------------------------------------------------------ explanations
    public Path explanations(String lectureName, List<Models.Explanation> list) throws IOException {
        StringBuilder sb = new StringBuilder("# Concept explanations\n");
        for (Models.Explanation e : list) {
            sb.append("\n## ").append(e.concept).append("\n\n").append(e.explanation).append("\n\n");
            sb.append("**Analogy:** ").append(nz(e.analogy)).append("\n\n");
            sb.append("**Example:** ").append(nz(e.example)).append("\n\n");
            sb.append("**Common mistake:** ").append(nz(e.commonMistake)).append("\n");
        }
        return write(slug(lectureName) + "-explanations.md", sb.toString());
    }

    // ------------------------------------------------------------ exam paper
    public List<Path> exam(String lectureName, Models.ExamPaper p) throws IOException {
        StringBuilder paper = new StringBuilder();
        paper.append("# ").append(p.title).append("\n\n");
        paper.append("**Time allowed:** ").append(p.totalMinutes).append(" minutes  \n");
        paper.append("**Total marks:** ").append(p.totalMarks).append("\n\n");
        paper.append(p.instructions).append("\n\n---\n");
        for (Models.ExamQuestion q : p.questions) {
            paper.append("\n### Question ").append(q.number).append("  [").append(q.marks).append(" marks, about ")
                 .append(q.minutes).append(" min]\n\n").append(q.text).append("\n\n\n");
        }
        paper.append("---\n*End of paper.*\n");

        StringBuilder scheme = new StringBuilder("# Mark scheme: " + p.title + "\n");
        for (Models.ExamQuestion q : p.questions) {
            scheme.append("\n## Question ").append(q.number).append(" (").append(q.marks).append(" marks)\n");
            for (String point : q.markScheme.split(";")) {
                if (!point.isBlank()) scheme.append("- ").append(point.trim()).append('\n');
            }
        }
        List<Path> out = new ArrayList<>();
        out.add(write(slug(lectureName) + "-exam-paper.md", paper.toString()));
        out.add(write(slug(lectureName) + "-exam-markscheme.md", scheme.toString()));
        return out;
    }

    // ------------------------------------------------------------ mind map (4 formats)
    public List<Path> mindmap(String lectureName, Models.MindNode root) throws IOException {
        String base = slug(lectureName) + "-mindmap";
        List<Path> out = new ArrayList<>();
        out.add(write(base + ".html", mindmapHtml(root)));
        out.add(write(base + ".mm", mindmapFreeMind(root)));
        out.add(write(base + ".mmd", mindmapMermaid(root)));
        out.add(write(base + ".md", mindmapOutline(root)));
        return out;
    }

    /** Indented bullet outline: works in Obsidian, Notion, Markmap (markmap.js.org) and any text editor. */
    public static String mindmapOutline(Models.MindNode root) {
        StringBuilder sb = new StringBuilder("# " + root.label + "\n");
        outline(sb, root, 0);
        return sb.toString();
    }

    private static void outline(StringBuilder sb, Models.MindNode n, int depth) {
        for (Models.MindNode c : n.children) {
            sb.append("  ".repeat(depth)).append("- ").append(c.label).append('\n');
            outline(sb, c, depth + 1);
        }
    }

    /** Mermaid mindmap syntax: paste into mermaid.live, GitHub, Obsidian or Notion. */
    public static String mindmapMermaid(Models.MindNode root) {
        StringBuilder sb = new StringBuilder("mindmap\n  root((" + mermaidSafe(root.label) + "))\n");
        mermaid(sb, root, 2);
        return sb.toString();
    }

    private static void mermaid(StringBuilder sb, Models.MindNode n, int depth) {
        for (Models.MindNode c : n.children) {
            sb.append("  ".repeat(depth)).append(mermaidSafe(c.label)).append('\n');
            mermaid(sb, c, depth + 1);
        }
    }

    private static String mermaidSafe(String s) {
        return s.replaceAll("[()\\[\\]{}\"'`<>]", "").replace(":", " -").trim();
    }

    /** FreeMind .mm: opens in FreeMind, Freeplane, XMind, MindManager and imports into MindMeister. */
    public static String mindmapFreeMind(Models.MindNode root) {
        StringBuilder sb = new StringBuilder("<map version=\"1.0.1\">\n");
        freemind(sb, root, 1, true);
        sb.append("</map>\n");
        return sb.toString();
    }

    private static void freemind(StringBuilder sb, Models.MindNode n, int depth, boolean isRoot) {
        String pad = "  ".repeat(depth);
        sb.append(pad).append("<node TEXT=\"").append(esc(n.label)).append('"');
        if (n.children.isEmpty()) {
            sb.append("/>\n");
            return;
        }
        sb.append(">\n");
        for (Models.MindNode c : n.children) freemind(sb, c, depth + 1, false);
        sb.append(pad).append("</node>\n");
    }

    /** Self-contained HTML page (no internet needed): collapsible branches, prints cleanly to PDF. */
    public static String mindmapHtml(Models.MindNode root) {
        StringBuilder sb = new StringBuilder();
        sb.append("""
                <!DOCTYPE html>
                <html lang="en"><head><meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>""").append(esc(root.label)).append("""
                </title>
                <style>
                body{font-family:system-ui,sans-serif;margin:2rem;color:#1f2937;background:#fff}
                h1{text-align:center;background:#2563eb;color:#fff;padding:1rem;border-radius:999px}
                details{margin:.35rem 0 .35rem 1.4rem;padding-left:.8rem;border-left:3px solid #93c5fd}
                summary{cursor:pointer;font-weight:600;padding:.2rem .5rem;background:#eff6ff;border-radius:6px;display:inline-block}
                .leaf{margin:.3rem 0 .3rem 1.4rem;padding:.2rem .6rem;background:#f3f4f6;border-radius:6px;display:table}
                p.hint{text-align:center;color:#6b7280}
                @media print{details{display:block} p.hint{display:none}}
                </style></head><body>
                <h1>""").append(esc(root.label)).append("""
                </h1>
                <p class="hint">Click a branch to collapse or expand it. Use Print to save as PDF.</p>
                """);
        for (Models.MindNode c : root.children) html(sb, c);
        sb.append("</body></html>\n");
        return sb.toString();
    }

    private static void html(StringBuilder sb, Models.MindNode n) {
        if (n.children.isEmpty()) {
            sb.append("<div class=\"leaf\">").append(esc(n.label)).append("</div>\n");
            return;
        }
        sb.append("<details open><summary>").append(esc(n.label)).append("</summary>\n");
        for (Models.MindNode c : n.children) html(sb, c);
        sb.append("</details>\n");
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    // ------------------------------------------------------------ resources
    public Path resources(String lectureName, List<Models.Resource> list) throws IOException {
        StringBuilder sb = new StringBuilder("# Further reading and resources\n");
        sb.append("\n*Titles and authors come from Gemini. Links labelled \"checked\" loaded successfully; ")
          .append("\"search\" links open a search for the title instead of a guessed page.*\n");
        for (Models.Resource r : list) {
            sb.append("\n## ").append(r.title).append("\n");
            sb.append("- **Type:** ").append(nz(r.type)).append(" | **Level:** ").append(nz(r.level)).append('\n');
            if (r.author != null && !r.author.isBlank()) sb.append("- **By:** ").append(r.author).append('\n');
            sb.append("- **Why:** ").append(nz(r.why)).append('\n');
            r.links.forEach((label, url) -> sb.append("- [").append(label).append("](").append(url).append(")\n"));
        }
        return write(slug(lectureName) + "-resources.md", sb.toString());
    }

    // ------------------------------------------------------------ flashcards (Anki / Quizlet CSV)
    public Path flashcards(List<Models.LectureDoc> lectures) throws IOException {
        StringBuilder csv = new StringBuilder("Front,Back\n");
        for (Models.LectureDoc l : lectures) {
            for (Models.Question q : l.questions) csv.append(cell(q.question)).append(',').append(cell(q.answer)).append('\n');
            if (l.summary != null) {
                for (Models.Term t : l.summary.definitions) {
                    csv.append(cell("Define: " + t.term)).append(',').append(cell(t.meaning)).append('\n');
                }
            }
        }
        return write("flashcards.csv", csv.toString());
    }

    private static String cell(String s) {
        return "\"" + s.replace("\"", "\"\"").replace("\n", " ") + "\"";
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
