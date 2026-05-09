package SeWeb_hw2;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * =============================================================================
 * ChatService — The "Generation" Step of the RAG Pipeline
 * =============================================================================
 *
 * RAG (Retrieval-Augmented Generation) Architecture Overview:
 *
 * ┌─────────────┐    ┌──────────────────┐    ┌──────────────────┐    ┌──────────┐
 * │  User asks   │───▶│  VectorStore     │───▶│  ChatService     │───▶│  Answer  │
 * │  a question  │    │  retrieves top-K │    │  generates answer│    │  to user │
 * │              │    │  relevant chunks │    │  from chunks     │    │          │
 * └─────────────┘    └──────────────────┘    └──────────────────┘    └──────────┘
 *
 * This service implements the GENERATION step:
 *   1. Receives the user's question
 *   2. Calls VectorStoreService to retrieve the most relevant text chunks
 *   3. Analyzes the question to determine what information is being asked for
 *   4. Generates an answer using ONLY the retrieved chunks (not model knowledge)
 *
 * IMPORTANT: The chatbot trusts the RDF/vector data as ground truth.
 * If the database says Harry Potter was written by "Gigel", the answer is "Gigel".
 *
 * Current implementation: Rule-based local answer generation (no LLM API needed).
 * To upgrade: Replace generateLocalAnswer() with an LLM API call, passing the
 * retrieved chunks as context in the prompt.
 * =============================================================================
 */
@Service
public class ChatService {

    @Autowired
    private VectorStoreService vectorStoreService;

    /**
     * Processes a user's chat message through the full RAG pipeline.
     *
     * @param request The chat request containing the user's question and context
     * @return A ChatResponse with the answer and the retrieved chunks
     */
    public ChatResponse chat(ChatRequest request) {
        String question = request.getMessage();

        // =====================================================================
        // STEP 1: RETRIEVAL — Get relevant chunks from the vector store
        // =====================================================================
        // We retrieve the top 5 most relevant chunks. In production, this number
        // would be tuned based on the LLM's context window size and the desired
        // precision/recall trade-off.
        List<String> relevantChunks = vectorStoreService.searchRelevantChunks(question, 5);

        // For broad listing questions (e.g., "What books are in the database?"),
        // keyword search may return few/no results because the question uses
        // generic terms. In these cases, retrieve ALL chunks so we can enumerate.
        String qLower = question.toLowerCase();
        boolean isBroadQuery = qLower.contains("database") || qLower.contains("all books")
                || qLower.contains("all users") || qLower.contains("in the system")
                || qLower.contains("available") || (qLower.contains("books") && qLower.contains("list"))
                || qLower.contains("who are") || qLower.contains("what themes")
                || (qLower.contains("what books") && !qLower.contains("author") && !qLower.contains("theme"));
        if (relevantChunks.size() < 2 && isBroadQuery) {
            relevantChunks = vectorStoreService.searchRelevantChunks("book user theme level author", 50);
        }

        // =====================================================================
        // STEP 2: GENERATION — Produce an answer from the retrieved chunks
        // =====================================================================
        // Since no LLM API key is configured, we use a local rule-based approach.
        // In production, we would send the chunks + question to an LLM like:
        //
        //   prompt = "Answer the following question using ONLY the context below.\n"
        //          + "Context:\n" + String.join("\n", relevantChunks) + "\n"
        //          + "Question: " + question + "\n"
        //          + "Answer:";
        //   answer = llmClient.complete(prompt);
        //
        String answer = generateLocalAnswer(question, relevantChunks);

        // =====================================================================
        // STEP 3: BUILD RESPONSE — Include both answer and retrieved chunks
        // =====================================================================
        ChatResponse response = new ChatResponse();
        response.setAnswer(answer);
        response.setRetrievedChunks(relevantChunks);
        return response;
    }

    /**
     * ==========================================================================
     * Local Rule-Based Answer Generation (No LLM Required)
     * ==========================================================================
     *
     * This method analyzes the user's question to determine what type of
     * information is being asked for, then extracts the answer from the
     * retrieved chunks.
     *
     * Supported question patterns:
     *   - "Who wrote X?" / "What is the author of X?"
     *   - "What themes does X have?" / "What genre is X?"
     *   - "What reading level is X?" / "Is X suitable for beginners?"
     *   - "What book has author X and theme Y?"
     *   - "Show me beginner/intermediate/advanced books"
     *   - "Which books are [theme]?"
     *   - "Which users might like X?"
     *   - "What books are in the database?"
     *   - General fallback: summarize retrieved chunks
     *
     * In production, this entire method would be replaced by a single LLM call.
     */
    private String generateLocalAnswer(String question, List<String> chunks) {
        if (chunks.isEmpty()) {
            return "I don't have enough information in the knowledge base to answer that question. " +
                   "Try asking about the books or users in the system.";
        }

        String q = question.toLowerCase().trim();

        // ----- Pattern: "Who wrote X?" or "What is the author of X?" -----
        if (q.contains("who wrote") || q.contains("author of") || q.contains("written by")
                || (q.contains("author") && q.contains("who"))) {
            for (String chunk : chunks) {
                if (chunk.contains("written by")) {
                    // Extract the author name from "X is a book written by AUTHOR."
                    String after = chunk.substring(chunk.indexOf("written by") + 10);
                    String author = after.split("\\.")[0].trim();
                    String bookTitle = chunk.split(" is a book")[0].trim();
                    return bookTitle + " was written by " + author + ".";
                }
            }
        }

        // ----- Pattern: "What book has author X and theme Y?" -----
        // NOTE: This MUST be checked before the simple "theme" pattern below,
        // because the compound query contains "theme" but needs different handling.
        if ((q.contains("what book") || q.contains("which book")) 
                && (q.contains("author") || q.contains("written")) 
                && q.contains("theme")) {
            // Extract the author name and theme from the question text
            String queryAuthor = extractAfterKeyword(q, "author");
            String queryTheme = extractAfterKeyword(q, "theme");

            List<String> matchingBooks = new ArrayList<>();
            for (String chunk : chunks) {
                if (chunk.contains("is a book written by") && chunk.contains("It has themes")) {
                    String chunkLower = chunk.toLowerCase();
                    boolean authorMatch = queryAuthor.isEmpty() || chunkLower.contains(queryAuthor);
                    boolean themeMatch = queryTheme.isEmpty() || chunkLower.contains(queryTheme);
                    if (authorMatch && themeMatch) {
                        matchingBooks.add(chunk.split(" is a book")[0].trim());
                    }
                }
            }
            if (!matchingBooks.isEmpty()) {
                return String.join(", ", matchingBooks) + ".";
            }
        }

        // ----- Pattern: "What themes does X have?" -----
        if (q.contains("theme") || q.contains("genre")) {
            for (String chunk : chunks) {
                if (chunk.contains("It has themes")) {
                    String after = chunk.substring(chunk.indexOf("It has themes") + 13);
                    String themes = after.split("\\.")[0].trim();
                    String bookTitle = chunk.split(" is a book")[0].trim();
                    return bookTitle + " has themes: " + themes + ".";
                }
            }
        }

        // ----- Pattern: "What reading level is X?" -----
        if (q.contains("reading level") || q.contains("suitable for") || q.contains("difficulty")) {
            for (String chunk : chunks) {
                if (chunk.contains("suitable for")) {
                    String after = chunk.substring(chunk.indexOf("suitable for") + 12);
                    String level = after.split(" readers")[0].trim();
                    String bookTitle = chunk.split(" is a book")[0].trim();
                    return bookTitle + " is suitable for " + level + " readers.";
                }
            }
        }

        // ----- Pattern: "Show me beginner/intermediate/advanced books" -----
        if (q.contains("beginner") || q.contains("intermediate") || q.contains("advanced")) {
            String targetLevel = "";
            if (q.contains("beginner")) targetLevel = "Beginner";
            else if (q.contains("intermediate")) targetLevel = "Intermediate";
            else if (q.contains("advanced")) targetLevel = "Advanced";

            List<String> matchingBooks = new ArrayList<>();
            for (String chunk : chunks) {
                if (chunk.toLowerCase().contains(targetLevel.toLowerCase()) && chunk.contains("is a book")) {
                    matchingBooks.add(chunk.split(" is a book")[0].trim());
                }
            }
            if (!matchingBooks.isEmpty()) {
                return targetLevel + " books: " + String.join(", ", matchingBooks) + ".";
            }
        }

        // ----- Pattern: "Which books are [theme]?" -----
        if ((q.contains("which books") || q.contains("what books") || q.contains("list books") 
                || q.contains("show") || q.contains("find"))
                && !q.contains("database")) {
            List<String> matchingBooks = new ArrayList<>();
            for (String chunk : chunks) {
                if (chunk.contains("is a book")) {
                    matchingBooks.add(chunk.split(" is a book")[0].trim());
                }
            }
            if (!matchingBooks.isEmpty()) {
                return "Here are the matching books: " + String.join(", ", matchingBooks) + ".";
            }
        }

        // ----- Pattern: "Which users might like X?" -----
        if (q.contains("user") && (q.contains("like") || q.contains("enjoy") || q.contains("recommend"))) {
            // Find the book chunk to get its themes, then match against user chunks
            String bookThemes = "";
            String bookLevel = "";
            String bookTitle = "";
            for (String chunk : chunks) {
                if (chunk.contains("is a book")) {
                    bookTitle = chunk.split(" is a book")[0].trim();
                    if (chunk.contains("It has themes")) {
                        String after = chunk.substring(chunk.indexOf("It has themes") + 13);
                        bookThemes = after.split("\\.")[0].trim().toLowerCase();
                    }
                    if (chunk.contains("suitable for")) {
                        String after = chunk.substring(chunk.indexOf("suitable for") + 12);
                        bookLevel = after.split(" readers")[0].trim().toLowerCase();
                    }
                    break;
                }
            }

            List<String> matchingUsers = new ArrayList<>();
            for (String chunk : chunks) {
                if (chunk.contains("is a user")) {
                    String userName = chunk.split(" is a user")[0].trim();
                    String chunkLower = chunk.toLowerCase();
                    // Check if user's preferences overlap with the book
                    if ((!bookThemes.isEmpty() && containsAnyWord(chunkLower, bookThemes))
                        || (!bookLevel.isEmpty() && chunkLower.contains(bookLevel))) {
                        matchingUsers.add(userName);
                    }
                }
            }

            if (!matchingUsers.isEmpty()) {
                return "Users who might like " + bookTitle + ": " + String.join(", ", matchingUsers) + ".";
            } else if (!bookTitle.isEmpty()) {
                return "I couldn't find any users whose preferences match " + bookTitle + " based on the current data.";
            }
        }

        // ----- Pattern: "What books are in the database?" -----
        if (q.contains("books") && (q.contains("database") || q.contains("system") || q.contains("available") || q.contains("all"))) {
            List<String> allBooks = new ArrayList<>();
            for (String chunk : chunks) {
                if (chunk.contains("is a book")) {
                    allBooks.add(chunk.split(" is a book")[0].trim());
                }
            }
            if (!allBooks.isEmpty()) {
                return "The books in the database are: " + String.join(", ", allBooks) + ".";
            }
        }

        // ----- Pattern: "Who are the users?" -----
        if (q.contains("user") && (q.contains("who") || q.contains("list") || q.contains("all"))) {
            List<String> allUsers = new ArrayList<>();
            for (String chunk : chunks) {
                if (chunk.contains("is a user")) {
                    allUsers.add(chunk.split(" is a user")[0].trim());
                }
            }
            if (!allUsers.isEmpty()) {
                return "The users in the system are: " + String.join(", ", allUsers) + ".";
            }
        }

        // ----- Pattern: "What themes are available?" -----
        if (q.contains("theme") && (q.contains("available") || q.contains("all") || q.contains("list") || q.contains("what"))) {
            Set<String> allThemes = new LinkedHashSet<>();
            for (String chunk : chunks) {
                if (chunk.contains("It has themes")) {
                    String after = chunk.substring(chunk.indexOf("It has themes") + 13);
                    String themes = after.split("\\.")[0].trim();
                    for (String t : themes.split(" and |, ")) {
                        allThemes.add(t.trim());
                    }
                }
            }
            if (!allThemes.isEmpty()) {
                return "Available themes: " + String.join(", ", allThemes) + ".";
            }
        }

        // ----- Fallback: Summarize the top retrieved chunks -----
        StringBuilder sb = new StringBuilder("Based on the knowledge base, here is what I found:\n");
        for (int i = 0; i < Math.min(chunks.size(), 3); i++) {
            sb.append("• ").append(chunks.get(i)).append("\n");
        }
        return sb.toString().trim();
    }

    /**
     * Checks if any word from the 'words' string appears in the 'text'.
     */
    private boolean containsAnyWord(String text, String words) {
        for (String word : words.split("\\s+")) {
            if (word.length() > 2 && text.contains(word.toLowerCase())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Extracts the meaningful value after a keyword in a question.
     * E.g., for question "what book has the author Frank Herbert and the theme Science Fiction?"
     * extractAfterKeyword(q, "author") returns "frank herbert"
     * extractAfterKeyword(q, "theme")  returns "science fiction"
     */
    private String extractAfterKeyword(String question, String keyword) {
        int idx = question.indexOf(keyword);
        if (idx < 0) return "";
        String after = question.substring(idx + keyword.length()).trim();
        // Remove common filler words at the start
        for (String filler : new String[]{"is", "the", "of", "named", "called", "being"}) {
            if (after.startsWith(filler + " ")) {
                after = after.substring(filler.length()).trim();
            }
        }
        // Take everything up to "and", "?", ".", or end of string
        String[] parts = after.split("\\band\\b|\\?|\\.");
        return parts[0].trim();
    }
}
