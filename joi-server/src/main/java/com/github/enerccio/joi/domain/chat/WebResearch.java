package com.github.enerccio.joi.domain.chat;

import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileSystem;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.enerccio.joi.domain.service.WebToolSettingsService.Pages;
import com.github.enerccio.joi.domain.service.WebToolSettingsService.Search;
import com.github.enerccio.joi.domain.web.WebException;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.service.InferenceService;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * The work of a task that searches the web or reads a page: the stronger model gets the instruction and two functions,
 * {@code search} and {@code read_page} (only the second for a page), and calls them until it writes its answer. The
 * answer is the result. The limits of the options ({@code maxSearches}, {@code maxPages}) are kept here: a call over the
 * limit is answered with the word that it is over, so a model in a loop cannot hammer a paid service.
 * <p>
 * Runs on the thread that calls {@link #run}; it waits for the model and for each function. Everything the model
 * reads comes from the outside: the instruction says so, and nothing a page says reaches anything but this loop.
 */
public final class WebResearch {

    public static final String SEARCH = "search";
    public static final String READ_PAGE = "read_page";
    public static final String DOWNLOAD = "download_file";
    /** How many calls of the file functions a task may make on top of its searches and pages. */
    static final int MAX_FILE_CALLS = 8;
    /** How many times a task may ask to look at an image of the workspace (the rounds of the loop grow by that). */
    static final int MAX_IMAGE_CALLS = 4;
    /** The most of what a search gives back that goes to the model, in characters. */
    static final int SEARCH_TEXT = WebLookup.SEARCH_TEXT;

    /** What the task writes in its transcript, in the order it happens. */
    public interface Transcript extends TaskLoop.Transcript {
    }

    private final ObjectMapper jackson = new ObjectMapper();
    private final InferenceService service;
    private final Search search;
    private final Pages pages;
    private WebLookup lookup;
    private final boolean withSearch;
    private final Executor executor;
    private final BooleanSupplier cancelled;
    private final TaskLoop.Transcript transcript;
    private final AtomicInteger searches = new AtomicInteger();
    private final AtomicInteger read = new AtomicInteger();
    private FunctionSet fileTools;
    private VirtualFileSystem workspace;
    private FunctionSet imageTools;
    private Callable<LLMChatMessage> shownImages;

    /**
     * @param withSearch false for a task that only reads a page: it has {@code read_page} only
     * @param cancelled  asked between the steps: true stops the task
     */
    public WebResearch(InferenceService service, Search search, Pages pages, boolean withSearch, Executor executor,
                       BooleanSupplier cancelled, TaskLoop.Transcript transcript) {
        this.service = service;
        this.search = search;
        this.pages = pages;
        this.withSearch = withSearch;
        this.executor = executor;
        this.cancelled = cancelled;
        this.transcript = transcript;
        this.lookup = new WebLookup(search, pages);
    }

    /** Keeps what the task finds in her store (a search or page fresh there is not fetched again), see {@link WebLookup.Kept}. */
    public WebResearch withKept(WebLookup.Kept kept) {
        this.lookup = new WebLookup(search, pages, kept);
        return this;
    }

    /** Gives the task the file functions of the assistant's workspace: what it writes there stays for her. */
    public WebResearch withFiles(FunctionSet fileTools) {
        this.fileTools = fileTools;
        return this;
    }

    /**
     * Gives the task {@code download_file}: a file at a link (a PDF, a table) downloaded into the workspace, within the filter and the
     * largest download of the page options. Counts as a page read.
     */
    public WebResearch withDownloads(VirtualFileSystem workspace) {
        this.workspace = workspace;
        return this;
    }

    /**
     * Lets a task whose model sees images look at the images of the workspace: {@code view_image}, and the message with the pictures that
     * {@code shown} makes (null when none were asked for) goes after the results of the round.
     */
    public WebResearch withImages(FunctionSet imageTools, Callable<LLMChatMessage> shown) {
        this.imageTools = imageTools;
        this.shownImages = shown;
        return this;
    }

    /** How many searches and pages the task used. */
    public int searches() {
        return searches.get();
    }

    public int pagesRead() {
        return read.get();
    }

    /** Runs the task with its instruction; the answer of the model, which is the result. */
    public String run(AI ai, String instruction) throws Exception {
        int rounds = Math.min(search.config().maxSearches() + search.config().maxPages() + 2 + (fileTools == null ? 0 : MAX_FILE_CALLS)
                + (imageTools == null ? 0 : MAX_IMAGE_CALLS), 30);
        return new TaskLoop(service, executor, cancelled, transcript).run(instruction, functions(), rounds, shownImages);
    }

    // ----------------------------------------------------------------------------------------------------------------

    private FunctionSet functions() {
        List<FunctionDefinition> definitions = new ArrayList<>();
        if (withSearch) {
            ObjectNode schema = jackson.createObjectNode();
            schema.put("type", "object");
            ObjectNode properties = schema.putObject("properties");
            properties.putObject("query").put("type", "string").put("description", "What to search for: a few words, as you would type them.");
            properties.putObject("source").put("type", "string").put("description", "The name of the source to search, one of those listed. Leave it out for the first.");
            schema.putArray("required").add("query");
            definitions.add(FunctionDefinition.dynamic(SEARCH, "Searches the web and gives the best results: title, address and what matched.",
                    schema, (continuation, arguments) -> {
                        String query = text(arguments, "query");
                        if (query == null) {
                            continuation.fail("Give the words to search for");
                            return;
                        }
                        if (searches.incrementAndGet() > search.config().maxSearches()) {
                            continuation.fail("The limit of " + search.config().maxSearches() + " searches is reached. Answer with what you have.");
                            return;
                        }
                        try {
                            continuation.complete(search(query, text(arguments, "source")));
                        } catch (WebException e) {
                            continuation.fail(e.getMessage());
                        }
                    }));
        }
        ObjectNode schema = jackson.createObjectNode();
        schema.put("type", "object");
        schema.putObject("properties").putObject("url").put("type", "string").put("description", "The address of the page, as the search gave it.");
        schema.putArray("required").add("url");
        definitions.add(FunctionDefinition.dynamic(READ_PAGE, "Reads a web page and gives its text.", schema, (continuation, arguments) -> {
            String url = text(arguments, "url");
            if (url == null) {
                continuation.fail("Give the address of the page");
                return;
            }
            if (read.incrementAndGet() > search.config().maxPages()) {
                continuation.fail("The limit of " + search.config().maxPages() + " pages is reached. Answer with what you have.");
                return;
            }
            try {
                continuation.complete(page(url));
            } catch (WebException e) {
                continuation.fail(e.getMessage());
            }
        }));
        if (workspace != null) {
            ObjectNode download = jackson.createObjectNode();
            download.put("type", "object");
            ObjectNode properties = download.putObject("properties");
            properties.putObject("url").put("type", "string").put("description", "The address of the file.");
            properties.putObject("path").put("type", "string").put("description",
                    "Where to keep it in the workspace, for example /papers/study.pdf; /downloads/<its name> when left out.");
            download.putArray("required").add("url");
            definitions.add(FunctionDefinition.dynamic(DOWNLOAD, "Downloads a file (a PDF, a table, a data file) into the workspace, where it "
                    + "stays for the assistant. A PDF is then read with read_file and searched with grep_files as text. Use it when the file "
                    + "itself is wanted or a document is too long to read as a page.", download, (continuation, arguments) -> {
                String url = text(arguments, "url");
                if (url == null) {
                    continuation.fail("Give the address of the file");
                    return;
                }
                if (read.incrementAndGet() > search.config().maxPages()) {
                    continuation.fail("The limit of " + search.config().maxPages() + " pages and files is reached. Answer with what you have.");
                    return;
                }
                try {
                    continuation.complete(lookup.download(url, text(arguments, "path"), workspace));
                } catch (WebException e) {
                    continuation.fail(e.getMessage());
                }
            }));
        }
        FunctionSet own = FunctionSet.bind(definitions, this);
        FunctionSet all = fileTools == null ? own : own.and(fileTools);
        return imageTools == null ? all : all.and(imageTools);
    }

    /** One search: the named source, else the first that gives anything. */
    String search(String query, String sourceName) throws WebException {
        return lookup.search(query, sourceName);
    }

    /** One page. */
    String page(String url) throws WebException {
        return lookup.page(url);
    }

    private static String text(Map<String, Object> arguments, String name) {
        Object value = arguments == null ? null : arguments.get(name);
        return value instanceof String string && !string.isBlank() ? string.strip() : null;
    }
}
