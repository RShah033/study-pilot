# StudyPilot (Java + Google Gemini 3.5 Flash-Lite)

A command-line study assistant for students with a backlog of lectures. Upload slides or notes and Gemini
turns them into a complete study pack. Every feature is a Gemini call; without Gemini the program does not operate.

## The 12 features - designed in the order a student would need them
The features are given, as well as their purpose for the system:

1. PDF slide upload - Reads PDF slides, `.txt` or `.md`; drag a file into the terminal to paste its path.
2. Lectures ranked by exam likelihood - Gemini scores each lecture 1-10 (using exam hints in the material) and estimates catch-up time, so you know what to study first
3. Lecture summary - Overview, key points, key terms, takeaway, exam tips 
4.  Explain concepts - Lists the lecture's main concepts; you pick which (`e.g. 1,3,5` or `all`) and each is explained with an analogy, worked example and common mistake
5.  Mind maps | Exports `.html` (browser, prints to PDF), `.mm` (FreeMind/XMind/MindMeister), `.mmd` (Mermaid), `.md` (outline) |
6. Practice question bank | Created on upload: questions of mixed difficulty with model answers |
7. Adaptive quiz | Difficulty goes up when you are right and down when you are wrong |
8. Free-text marking + simpler re-explanation - Gemini marks your own-words answers; a wrong answer gets an everyday-analogy explanation 
9. Weak-topic tracking - Results are saved in `data/`, so the quiz asks about your weakest topics first, even after restarting 
10. Timed exam-style paper -  You enter your minutes; the paper's question times are checked and rescaled to fit; paper and mark scheme exported 
11. Flashcard export - `output/flashcards.csv` (Front,Back) for Anki or Quizlet. Option 11 switches between saved lectures.
12. Books and resources - Books, courses and sites; links are kept only if they load, otherwise safe search links are given 

As can be seen, additional functionalities have been added to the lecture backlog program. 
These were inspired from my personal experiences as a student, with regards to what I would find useful when having exams.


## Requirements
- Java 17+ and Maven 3.8+
- A free Gemini API key: https://aistudio.google.com/apikey

## Run
1. `cd study-pilot-full`
2. Set your key (keep the quotes):
   - macOS/Linux: `export GEMINI_API_KEY="your-key"`
   - Windows PowerShell: `$env:GEMINI_API_KEY="your-key"`
3. `mvn -q compile exec:java`
4. Choose `1` and enter `samples/sample_lecture.txt`, then try the other options.

Exports go to `output/`; saved lectures and quiz progress go to `data/` (delete it to reset).

## Code layout
- `Main.java`: menu and user interaction
- `StudyService.java`: all Gemini prompts, JSON parsing and repair, exam time-fitting, link checking
- `GeminiClient.java`: REST call to the Gemini API (retries on rate limits)
- `Exporter.java`: Markdown, HTML, FreeMind, Mermaid and CSV output
- `Store.java`: saves lectures and weak-topic progress between sessions
- `Models.java`: data classes

## Video
- StudyPilot_Brunel_Genesis (1) (1).pdf contains my explanation of the code.
- It consists of how it works, and skills learnt from the project.


