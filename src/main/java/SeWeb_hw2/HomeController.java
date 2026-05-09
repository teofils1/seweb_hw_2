package SeWeb_hw2;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping; // ADDED
import org.springframework.web.bind.annotation.PathVariable; // ADDED
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * Basic Web Controller to serve HTML pages using Thymeleaf and interact with RdfService.
 */
@Controller
public class HomeController {

    @Autowired
    private RdfService rdfService;

    /**
     * Shows a home page.
     * Maps to HTTP GET /
     */
    @GetMapping("/")
    public String home() {
        // Also print all triples to console when hitting the home page, for homework demonstration
        rdfService.printAllTriples();
        return "index"; // Looks for src/main/resources/templates/index.html
    }

    /**
     * Shows books. If a username is provided, filters to show recommendations.
     * Maps to HTTP GET /books
     */
    @GetMapping("/books")
    public String books(@RequestParam(required = false) String username, Model model) {
        List<Map<String, String>> booksList;

        if (username != null && !username.isEmpty()) {
            // Get recommendations specifically for the user (Alice or Bob)
            booksList = rdfService.getRecommendedBooksForUser(username);
            model.addAttribute("username", username); // Used in template to show who we are recommending for
        } else {
            // Getting all books from the RDF dataset
            booksList = rdfService.getAllBooks();
        }

        // Pass the list to the Thymeleaf template
        model.addAttribute("books", booksList);
        
        return "books"; // Looks for src/main/resources/templates/books.html
    }

    /**
     * Show the Add Book form.
     */
    @GetMapping("/books/add")
    public String showAddBookForm() {
        return "add-book"; // Looks for src/main/resources/templates/add-book.html
    }

    /**
     * Handle the Add Book submission.
     */
    @PostMapping("/books/add")
    public String handleAddBook(
            @RequestParam String title,
            @RequestParam(required = false) String author,
            @RequestParam(required = false) String themes,
            @RequestParam(required = false) String readingLevel) {
        
        rdfService.addBook(title, author, themes, readingLevel);
        return "redirect:/books/" + title; // Redirect to see details of added book
    }

    /**
     * Show single Book details page.
     */
    @GetMapping("/books/{title}")
    public String showBookDetails(@PathVariable String title, Model model) {
        List<Map<String, String>> results = rdfService.getBookByTitle(title);
        if (results != null && !results.isEmpty()) {
            model.addAttribute("book", results.get(0));
            return "book-details";
        }
        return "redirect:/books"; // Fallback to list if book not found
    }

    /**
     * Show the Edit Book form.
     */
    @GetMapping("/books/{title}/edit")
    public String showEditBookForm(@PathVariable String title, Model model) {
        List<Map<String, String>> results = rdfService.getBookByTitle(title);
        if (results != null && !results.isEmpty()) {
            model.addAttribute("book", results.get(0));
            return "edit-book";
        }
        return "redirect:/books"; 
    }

    /**
     * Handle the Edit Book configuration.
     * We don't change the title (it acts as identifier here). Instead, update the rest.
     */
    @PostMapping("/books/{title}/edit")
    public String handleEditBook(
            @PathVariable String title,
            @RequestParam(required = false) String author,
            @RequestParam(required = false) String themes,
            @RequestParam(required = false) String readingLevel) {
        
        rdfService.updateBook(title, author, themes, readingLevel);
        return "redirect:/books/" + title;
    }
}