package com.github.enerccio.joi.domain.service.impl;

import com.github.enerccio.joi.domain.documents.PdfDocuments;
import com.github.enerccio.joi.domain.service.WebToolSettingsService;
import com.github.enerccio.joi.domain.web.PageConfig;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.JoiAppSettingsService;
import com.github.enerccio.joi.domain.settings.AssistantAppSettings;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.JoiWorkspaceService;
import com.github.enerccio.joi.domain.service.JoiWorkspaceService.Access;
import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.service.InferenceServices;
import com.github.enerccio.llm.commons.domain.service.agent.AgentFileTools;
import com.github.enerccio.llm.commons.domain.service.agent.AgentFileToolsImpl;
import com.github.enerccio.llm.commons.domain.service.agent.ImageFiles;
import com.github.enerccio.llm.commons.domain.service.agent.ImageTools;
import com.github.enerccio.llm.commons.domain.service.agent.ImageToolsImpl;
import com.github.enerccio.llm.commons.domain.service.agent.ShownImages;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileException;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileSystem;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualPath;
import com.github.enerccio.llm.commons.domain.service.agent.WorkspaceLimits;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;
import com.github.enerccio.llm.commons.domain.service.inference.LLMRole;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/**
 * {@link JoiWorkspaceService}: {@code <data>/joi-workspaces/<uuid of the assistant>}, the limits from the administrator's settings, the
 * private marks in {@code <uuid>.private.json} next to it ({@link PrivateFiles}).
 */
public class JoiWorkspaceServiceImpl implements JoiWorkspaceService {

    /** The folder of the workspaces in the data folder. */
    public static final String FOLDER = "joi-workspaces";
    /** The folder of the texts of her documents (PDFs), one folder per assistant, in the data folder. */
    public static final String DOCUMENTS = "joi-documents";

    /** The file functions that need the results of commands, which an assistant has none of. */
    private static final Set<String> NOT_OFFERED = Set.of("list_command_results", "save_command_result");

    @Autowired
    private Configuration configuration;

    @Autowired
    private JoiAppSettingsService appSettingsService;

    @Autowired
    private JoiService joiService;

    @Autowired
    private InferenceServices inferenceServices;

    @Autowired
    private WebToolSettingsService webToolSettings;

    /** One lock for each workspace: her turn and her tasks change the same files. */
    private final ConcurrentMap<String, Lock> locks = new ConcurrentHashMap<>();
    /** The private marks of each workspace, shared by its views. */
    private final ConcurrentMap<String, PrivateFiles> marks = new ConcurrentHashMap<>();

    /** The assistant as stored, when she is the current user's. */
    private Joi stored(Joi joi) throws Exception {
        Joi stored = joi == null || joi.getUuid() == null ? null : joiService.findForUser(joi.getUuid());
        if (stored == null) {
            throw new IllegalArgumentException("The assistant does not exist");
        }
        return stored;
    }

    private PrivateFiles marks(Joi stored) {
        return marks.computeIfAbsent(stored.getUuid(), uuid -> new PrivateFiles(
                configuration.getDataFolder().toPath().resolve(FOLDER).resolve(uuid + ".private.json")));
    }

    @Override
    @CommonTxReadOnly
    public VirtualFileSystem open(Joi joi) throws Exception {
        return open(joi, Access.ALL);
    }

    @Override
    @CommonTxReadOnly
    public VirtualFileSystem open(Joi joi, Access access) throws Exception {
        Joi stored = stored(joi);
        Path folder = configuration.getDataFolder().toPath().resolve(FOLDER).resolve(stored.getUuid());
        PrivateFiles privateFiles = marks(stored);
        // her PDFs read as text, kept in a cache outside the workspace; how much of the text is kept is an option of the page reader
        PdfDocuments documents = new PdfDocuments(configuration.getDataFolder().toPath().resolve(DOCUMENTS).resolve(stored.getUuid()),
                () -> documentMaxChars(stored));
        VirtualFileSystem files = VirtualFileSystem.ofWorkspace(folder, limits(), locks.computeIfAbsent(stored.getUuid(), uuid -> new ReentrantLock()))
                .listening(privateFiles.listener(access == Access.PRIVATE_TURN)).listening(documents.listener()).withDocuments(documents);
        // the view asks for each path and each folder above it
        return access == Access.PUBLIC ? files.hiding(privateFiles::isMarked) : files;
    }

    @Override
    @CommonTxReadOnly
    public FunctionSet fileTools(Joi joi, Access access) throws Exception {
        AgentFileToolsImpl tools = new AgentFileToolsImpl(open(joi, access));
        FunctionSet all = inferenceServices.getFunctionRegistry().bind(AgentFileTools.class, tools);
        // the same functions as an agent's, without the two for the results of commands
        List<FunctionDefinition> offered = all.getDefinitions().stream().filter(definition -> !NOT_OFFERED.contains(definition.getName())).toList();
        return FunctionSet.bind(offered, tools);
    }

    @Override
    @CommonTxReadOnly
    public FunctionSet imageTools(Joi joi, Access access, ShownImages shown) throws Exception {
        return inferenceServices.getFunctionRegistry().bind(ImageTools.class, new ImageToolsImpl(open(joi, access), shown));
    }

    @Override
    @CommonTxReadOnly
    public LLMChatMessage shownImages(Joi joi, Access access, ShownImages shown) throws Exception {
        List<VirtualPath> looked = shown.take();
        if (looked.isEmpty()) {
            return null;
        }
        VirtualFileSystem files = open(joi, access);
        StringBuilder text = new StringBuilder(looked.size() == 1 ? "The image you asked to look at: " : "The images you asked to look at, in this order: ");
        LLMChatMessage message = LLMChatMessage.of(LLMRole.USER, "");
        for (int i = 0; i < looked.size(); i++) {
            VirtualPath path = looked.get(i);
            text.append(i == 0 ? "" : ", ").append(path);
            try {
                ImageFiles.Prepared image = files.readImage(path);
                message.addAttachment(image.toAttachment(path.toString()));
            } catch (VirtualFileException e) {
                // it was there when she asked and is gone or no image now: she is told, not the turn failed
                text.append(" (cannot be shown: ").append(e.getMessage()).append(')');
            }
        }
        message.setContent(text.toString());
        return message;
    }

    @Override
    @CommonTxReadOnly
    public WorkspaceLimits limits() throws Exception {
        return appSettingsService.part(AssistantAppSettings.class, AssistantAppSettings.DEFAULT).workspaceLimits();
    }

    @Override
    @CommonTxReadOnly
    public void clear(Joi joi) throws Exception {
        // the listener takes the marks away with the files
        open(joi).clearWorkspace();
        marks(stored(joi)).clear();
    }

    @Override
    @CommonTxReadOnly
    public boolean isPrivate(Joi joi, VirtualPath path) throws Exception {
        return marks(stored(joi)).isPrivate(path);
    }

    @Override
    @CommonTxReadOnly
    public boolean isMarkedPrivate(Joi joi, VirtualPath path) throws Exception {
        return marks(stored(joi)).isMarked(path);
    }

    @Override
    @CommonTxReadOnly
    public void setPrivate(Joi joi, VirtualPath path, boolean on) throws Exception {
        VirtualFileSystem files = open(joi);
        if (on && files.stat(path) == null) {
            throw new IllegalArgumentException("There is nothing at " + path);
        }
        marks(stored(joi)).mark(path, on);
    }

    @Override
    @CommonTxReadOnly
    public List<VirtualPath> privatePaths(Joi joi) throws Exception {
        return marks(stored(joi)).marks();
    }

    /** How much of a document's text is kept: the option of the page reader in force for her, the default when it can't be read. */
    private long documentMaxChars(Joi joi) {
        try {
            return webToolSettings.pages(joi).config().documentMaxChars();
        } catch (Exception e) {
            return PageConfig.DOCUMENT_MAX_CHARS;
        }
    }
}
