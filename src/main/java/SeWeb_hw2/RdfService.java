package SeWeb_hw2;

import jakarta.annotation.PostConstruct;
import org.apache.jena.query.*;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Service to manage the interactions with the Apache Jena RDF Model.
 * This handles loading the data and running SPARQL queries.
 */
@Service
public class RdfService {

    // The in-memory graph (model) storing our triples.
    private Model model;
    
    // The namespace defined in the RDF file.
    private static final String NAMESPACE = "http://example.org/book-recommendation#";

    /**
     * Initializes the service by creating an empty model and loading our RDF data.
     */
    @PostConstruct
    public void init() {
        // Create an empty default model
        model = ModelFactory.createDefaultModel();
        
        // Load the books.rdf file from the classpath resources folder
        InputStream in = getClass().getResourceAsStream("/data/books.rdf");
        if (in != null) {
            // Read the data in RDF/XML format
            model.read(in, null, "RDF/XML");
            System.out.println("Data successfully loaded into Jena model.");
        } else {
            System.err.println("Could not find the books.rdf file.");
        }
    }

    /**
     * Prints all the loaded triples to the console. Useful for debugging.
     */
    public void printAllTriples() {
        System.out.println("--- All triples in the RDF model ---");
        // We write in TURTLE format because it's easier to read in the console
        model.write(System.out, "TURTLE");
    }

    /**
     * Helper method to execute a SELECT SPARQL query and parse the ResultSet 
     * into a List of Maps for easier consumption in the frontend (Thymeleaf).
     */
    private List<Map<String, String>> executeSelectQuery(String queryString) {
        List<Map<String, String>> resultsList = new ArrayList<>();
        
        // QueryExecution is a resource that needs to be closed, hence try-with-resources
        try (QueryExecution qexec = QueryExecutionFactory.create(queryString, model)) {
            ResultSet results = qexec.execSelect();
            
            // Loop through each row of results
            while (results.hasNext()) {
                QuerySolution soln = results.nextSolution();
                Map<String, String> row = new HashMap<>();
                
                // Put every mapped variable into our Hashmap
                soln.varNames().forEachRemaining(varName -> {
                    if (soln.get(varName) != null) {
                        // Using .toString() handles Literal strings
                        row.put(varName, soln.get(varName).toString()); 
                    }
                });
                resultsList.add(row);
            }
        }
        return resultsList;
    }

    /**
     * Retrieves all books defined in the model.
     */
    public List<Map<String, String>> getAllBooks() {
        // SPARQL Query to retrieve all books
        // GROUP_CONCAT is used in case a book has multiple themes (e.g., Science Fiction, Fantasy)
        String queryString = 
            "PREFIX ex: <" + NAMESPACE + "> " +
            "SELECT ?title (GROUP_CONCAT(?theme; separator=', ') AS ?themes) ?author ?readingLevel " +
            "WHERE { " +
            "   ?book a ex:Book . " +
            "   ?book ex:title ?title . " +
            "   OPTIONAL { ?book ex:theme ?theme } . " +
            "   OPTIONAL { ?book ex:author ?author } . " +
            "   OPTIONAL { ?book ex:suitableReadingLevel ?readingLevel } . " +
            "} GROUP BY ?title ?author ?readingLevel";
            
        return executeSelectQuery(queryString);
    }

    /**
     * Retrieves a specific book by its exact title.
     */
    public List<Map<String, String>> getBookByTitle(String title) {
        String queryString = 
            "PREFIX ex: <" + NAMESPACE + "> " +
            "SELECT ?title (GROUP_CONCAT(?theme; separator=', ') AS ?themes) ?author ?readingLevel " +
            "WHERE { " +
            "   ?book a ex:Book . " +
            "   ?book ex:title ?title . " +
            "   FILTER (str(?title) = \"" + title + "\") " + // Filter by title
            "   OPTIONAL { ?book ex:theme ?theme } . " +
            "   OPTIONAL { ?book ex:author ?author } . " +
            "   OPTIONAL { ?book ex:suitableReadingLevel ?readingLevel } . " +
            "} GROUP BY ?title ?author ?readingLevel";
            
        return executeSelectQuery(queryString);
    }

    /**
     * Recommends books for a given username based on reading level and preferred theme.
     */
    public List<Map<String, String>> getRecommendedBooksForUser(String username) {
        // Use a subquery to find matching books, then fetch all details including all themes
        String queryString = 
            "PREFIX ex: <" + NAMESPACE + "> " +
            "SELECT ?title (GROUP_CONCAT(?theme; separator=', ') AS ?themes) ?author ?readingLevel " +
            "WHERE { " +
            "   { " +
            "       SELECT DISTINCT ?book " +
            "       WHERE { " +
            "           ?user a ex:User . " +
            "           FILTER (str(?user) = \"http://example.org/book-recommendation#" + username + "\") " +
            "           ?user ex:preferredTheme ?userTheme . " +
            "           ?user ex:readingLevel ?userLevel . " +
            "           " +
            "           ?book a ex:Book . " +
            "           ?book ex:theme ?userTheme . " +
            "           ?book ex:suitableReadingLevel ?userLevel . " +
            "       } " +
            "   } " +
            "   ?book ex:title ?title . " +
            "   OPTIONAL { ?book ex:theme ?theme } . " +
            "   OPTIONAL { ?book ex:author ?author } . " +
            "   OPTIONAL { ?book ex:suitableReadingLevel ?readingLevel } . " +
            "} GROUP BY ?title ?author ?readingLevel";
            
        return executeSelectQuery(queryString);
    }
}