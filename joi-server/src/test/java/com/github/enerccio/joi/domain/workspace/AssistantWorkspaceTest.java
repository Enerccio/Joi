package com.github.enerccio.joi.domain.workspace;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.JoiAppSettingsService;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.JoiWorkspaceService;
import com.github.enerccio.joi.domain.settings.AssistantAppSettings;
import com.github.enerccio.joi.ui.settings.AppSettingsPanel;
import com.github.enerccio.joi.ui.settings.WorkspaceLimitFields;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileSystem;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualPath;
import com.github.enerccio.llm.commons.domain.service.agent.WorkspaceLimits;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import com.vaadin.flow.component.UI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The workspace of an assistant: her own files, the administrator's limits, the file functions of her turns and her tasks. */
class AssistantWorkspaceTest extends PlatformTestBase {

    @Autowired
    private JoiWorkspaceService workspaceService;
    @Autowired
    private JoiAppSettingsService appSettings;
    @Autowired
    private JoiService joiService;
    @Autowired
    private com.github.enerccio.llm.commons.Configuration configuration;

    private Joi mira;
    private UI ui;

    @BeforeEach
    void setUp() throws Exception {
        ui = new UI();
        UI.setCurrent(ui);
        loginAdmin();
        appSettings.savePart(AssistantAppSettings.DEFAULT);
        mira = joiService.create("Mira");
    }

    @AfterEach
    void tearDown() throws Exception {
        loginAdmin();
        appSettings.savePart(AssistantAppSettings.DEFAULT);
        UI.setCurrent(null);
        ui = null;
    }

    private static void write(VirtualFileSystem files, String path, String text) {
        files.writeText(files.parse(path), text, false);
    }

    private static String call(FunctionSet tools, String function, String arguments) throws Exception {
        return tools.call(function, arguments, Runnable::run, () -> false).get(10, TimeUnit.SECONDS);
    }

    @Test
    void eachAssistantHasAWorkspaceOfHerOwn() throws Exception {
        Joi noor = joiService.create("Noor");
        write(workspaceService.open(mira), "/notes.md", "Mira's notes");

        VirtualFileSystem hers = workspaceService.open(mira);
        assertThat(hers.readText(hers.parse("/notes.md"))).isEqualTo("Mira's notes");
        assertThat(workspaceService.open(noor).list(VirtualPath.ROOT)).isEmpty();
    }

    @Test
    void theFileFunctionsAreTheAgentsWithoutTheOnesForCommandResults() throws Exception {
        List<String> names = workspaceService.fileTools(mira, JoiWorkspaceService.Access.ALL).getDefinitions().stream().map(FunctionDefinition::getName).toList();
        assertThat(names).contains("list_files", "read_file", "write_file", "append_file", "replace_in_file", "grep_files", "move_file",
                "copy_file", "unzip_file", "merge_files", "delete_file").doesNotContain("list_command_results", "save_command_result");
    }

    @Test
    void theFunctionsWorkOnHerWorkspace() throws Exception {
        FunctionSet tools = workspaceService.fileTools(mira, JoiWorkspaceService.Access.ALL);
        call(tools, "write_file", "{\"path\":\"/plans/trip.md\",\"content\":\"Go to the sea.\"}");
        assertThat(call(tools, "read_file", "{\"path\":\"/plans/trip.md\"}")).contains("Go to the sea.");
        assertThat(call(tools, "list_files", "{\"recursive\":true}")).contains("trip.md");
        VirtualFileSystem files = workspaceService.open(mira);
        assertThat(files.readText(files.parse("/plans/trip.md"))).isEqualTo("Go to the sea.");
        call(tools, "delete_file", "{\"path\":\"/plans\",\"recursive\":true}");
        assertThat(workspaceService.open(mira).list(VirtualPath.ROOT)).isEmpty();
    }

    @Test
    void theLimitsAreTheAdministratorsAndHoldForTheFunctions() throws Exception {
        assertThat(workspaceService.limits()).isEqualTo(WorkspaceLimits.DEFAULT);
        appSettings.savePart(AssistantAppSettings.DEFAULT.withWorkspaceLimits(new WorkspaceLimits(16, 64, 2)));
        assertThat(workspaceService.limits().maxFileBytes()).isEqualTo(16);

        FunctionSet tools = workspaceService.fileTools(mira, JoiWorkspaceService.Access.ALL);
        call(tools, "write_file", "{\"path\":\"/small.txt\",\"content\":\"tiny\"}");
        // a file over the limit, and a third file over the number, are refused with a reason
        assertThatThrownBy(() -> call(tools, "write_file", "{\"path\":\"/big.txt\",\"content\":\"" + "x".repeat(40) + "\"}"))
                .hasStackTraceContaining("limit of a file");
        call(tools, "write_file", "{\"path\":\"/second.txt\",\"content\":\"tiny\"}");
        assertThatThrownBy(() -> call(tools, "write_file", "{\"path\":\"/third.txt\",\"content\":\"tiny\"}")).isNotNull();
        assertThat(workspaceService.open(mira).list(VirtualPath.ROOT)).hasSize(2);
    }

    @Test
    void whatTheAdministratorLeftOutIsTheDefault() {
        assertThat(AssistantAppSettings.DEFAULT.workspaceLimits()).isEqualTo(WorkspaceLimits.DEFAULT);
        WorkspaceLimits partly = new AssistantAppSettings(0, 0, 7, 0, 0, 0).workspaceLimits();
        assertThat(partly.maxFiles()).isEqualTo(7);
        assertThat(partly.maxFileBytes()).isEqualTo(WorkspaceLimits.DEFAULT.maxFileBytes());
    }

    @Test
    void anotherUsersAssistantHasNoWorkspaceForMe() throws Exception {
        Joi mine = mira;
        loginAs(createUser());
        assertThatThrownBy(() -> workspaceService.open(mine)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theAdministratorSetsTheLimitsInTheAppSettings() throws Exception {
        AppSettingsPanel panel = new AppSettingsPanel();
        panel.create();
        WorkspaceLimitFields limitFields = (WorkspaceLimitFields) panel.getAdded().getFirst();
        assertThat(limitFields.getMaxFiles().getValue()).isEqualTo(WorkspaceLimits.DEFAULT.maxFiles());
        limitFields.getMaxFiles().setValue(12);
        limitFields.getMaxFileKb().setValue(8);
        panel.save();

        WorkspaceLimits limits = workspaceService.limits();
        assertThat(limits.maxFiles()).isEqualTo(12);
        assertThat(limits.maxFileBytes()).isEqualTo(8 * 1024);
        assertThat(limits.maxTotalBytes()).isEqualTo(WorkspaceLimits.DEFAULT.maxTotalBytes());
    }
    // ---------------------------------------------------------------------------------------------------------------
    // private files
    // ---------------------------------------------------------------------------------------------------------------

    private static VirtualPath path(String text) {
        return VirtualPath.parse(text);
    }

    @Test
    void aModelOutsideAPrivateTurnDoesNotSeeHerPrivateFiles() throws Exception {
        VirtualFileSystem all = workspaceService.open(mira);
        write(all, "/notes/shopping.md", "milk");
        write(all, "/notes/diagnosis.md", "the secret diagnosis");
        write(all, "/diary/day1.md", "dear diary, the secret");
        workspaceService.setPrivate(mira, path("/notes/diagnosis.md"), true);
        workspaceService.setPrivate(mira, path("/diary"), true);

        FunctionSet tools = workspaceService.fileTools(mira, JoiWorkspaceService.Access.PUBLIC);
        assertThat(call(tools, "list_files", "{\"recursive\":true}")).contains("shopping.md").doesNotContain("diagnosis").doesNotContain("diary");
        assertThat(call(tools, "grep_files", "{\"pattern\":\"secret\"}")).doesNotContain("diagnosis").doesNotContain("diary");
        assertThatThrownBy(() -> call(tools, "read_file", "{\"path\":\"/notes/diagnosis.md\"}")).hasStackTraceContaining("no file");
        assertThatThrownBy(() -> call(tools, "read_file", "{\"path\":\"/diary/day1.md\"}")).isNotNull();
        // nor through a copy of its text, nor over it
        assertThatThrownBy(() -> call(tools, "write_file", "{\"path\":\"/leak.md\",\"content\":\"@file:/notes/diagnosis.md\"}")).isNotNull();
        assertThatThrownBy(() -> call(tools, "write_file", "{\"path\":\"/notes/diagnosis.md\",\"content\":\"gone\"}")).isNotNull();
        assertThatThrownBy(() -> call(tools, "delete_file", "{\"path\":\"/notes\",\"recursive\":true}")).isNotNull();
        assertThatThrownBy(() -> call(tools, "copy_file", "{\"from\":\"/notes\",\"to\":\"/copy\"}")).isNotNull();
        assertThat(all.stat(path("/leak.md"))).isNull();
        assertThat(all.readText(path("/notes/diagnosis.md"))).isEqualTo("the secret diagnosis");

        // a private model in privacy mode sees everything
        FunctionSet own = workspaceService.fileTools(mira, JoiWorkspaceService.Access.PRIVATE_TURN);
        assertThat(call(own, "read_file", "{\"path\":\"/notes/diagnosis.md\"}")).contains("the secret diagnosis");
        assertThat(call(own, "list_files", "{\"recursive\":true}")).contains("diagnosis.md").contains("day1.md");
    }

    @Test
    void theAccessOfAModel() {
        com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible external = new com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible();
        com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible local = new com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible();
        com.github.enerccio.joi.domain.components.PrivateModel.set(local, true);

        assertThat(JoiWorkspaceService.Access.of(external, false)).isEqualTo(JoiWorkspaceService.Access.PUBLIC);
        assertThat(JoiWorkspaceService.Access.of(external, true)).isEqualTo(JoiWorkspaceService.Access.PUBLIC);
        assertThat(JoiWorkspaceService.Access.of(null, false)).isEqualTo(JoiWorkspaceService.Access.PUBLIC);
        assertThat(JoiWorkspaceService.Access.of(local, false)).as("a private model outside privacy mode").isEqualTo(JoiWorkspaceService.Access.PUBLIC);
        assertThat(JoiWorkspaceService.Access.of(local, true)).isEqualTo(JoiWorkspaceService.Access.PRIVATE_TURN);
    }

    @Test
    void theMarksFollowTheFiles() throws Exception {
        VirtualFileSystem all = workspaceService.open(mira);
        write(all, "/a.md", "a");
        write(all, "/vault/b.md", "b");
        workspaceService.setPrivate(mira, path("/a.md"), true);
        workspaceService.setPrivate(mira, path("/vault"), true);

        FunctionSet own = workspaceService.fileTools(mira, JoiWorkspaceService.Access.ALL);
        call(own, "move_file", "{\"from\":\"/a.md\",\"to\":\"/moved/A.md\"}");
        call(own, "copy_file", "{\"from\":\"/moved/A.md\",\"to\":\"/copy.md\"}");
        // private through its folder: the copy outside it is private too
        call(own, "copy_file", "{\"from\":\"/vault/b.md\",\"to\":\"/b-copy.md\"}");
        call(own, "write_file", "{\"path\":\"/plain.md\",\"content\":\"plain\"}");

        assertThat(workspaceService.isPrivate(mira, path("/a.md"))).isFalse();
        assertThat(workspaceService.isPrivate(mira, path("/moved/a.md"))).as("one name in any case").isTrue();
        assertThat(workspaceService.isPrivate(mira, path("/copy.md"))).isTrue();
        assertThat(workspaceService.isPrivate(mira, path("/b-copy.md"))).isTrue();
        assertThat(workspaceService.isPrivate(mira, path("/vault/b.md"))).isTrue();
        assertThat(workspaceService.isMarkedPrivate(mira, path("/vault/b.md"))).as("through its folder").isFalse();
        assertThat(workspaceService.isPrivate(mira, path("/plain.md"))).isFalse();

        // a delete takes the mark away: a new file of that name is not private
        call(own, "delete_file", "{\"path\":\"/copy.md\"}");
        write(all, "/copy.md", "new");
        assertThat(workspaceService.isPrivate(mira, path("/copy.md"))).isFalse();

        // the marks are kept on the disk, outside the workspace
        assertThat(workspaceService.privatePaths(mira)).extracting(VirtualPath::toString).containsExactlyInAnyOrder("/b-copy.md", "/moved/a.md", "/vault");
        assertThat(all.list(VirtualPath.ROOT)).extracting(e -> e.path().getName()).doesNotContain(mira.getUuid() + ".private.json");

        workspaceService.clear(mira);
        assertThat(workspaceService.privatePaths(mira)).isEmpty();
    }

    @Test
    void whatSheWritesInPrivacyModeIsPrivate() throws Exception {
        FunctionSet turn = workspaceService.fileTools(mira, JoiWorkspaceService.Access.PRIVATE_TURN);
        call(turn, "write_file", "{\"path\":\"/health/notes.md\",\"content\":\"private words\"}");

        assertThat(workspaceService.isPrivate(mira, path("/health/notes.md"))).isTrue();
        assertThat(workspaceService.open(mira, JoiWorkspaceService.Access.PUBLIC).stat(path("/health/notes.md"))).isNull();
    }

    @Test
    void onlyWhatIsThereIsMarked() {
        assertThatThrownBy(() -> workspaceService.setPrivate(mira, path("/nothing.md"), true)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void herPdfsAreReadAsTextOnceAndTheTextGoesWithTheFile() throws Exception {
        Joi joi = joiService.create("Pia");
        var files = workspaceService.open(joi);
        java.nio.file.Path source = java.nio.file.Files.write(java.nio.file.Files.createTempFile("doc", ".pdf"),
                com.github.enerccio.joi.domain.web.FakeWebSupport.pdf("First page", "The dragon sleeps"));
        files.writeFile(files.parse("/docs/tale.pdf"), source, 1_000_000);
        java.nio.file.Files.delete(source);

        String text = files.readText(files.parse("/docs/tale.pdf"));
        assertThat(text).startsWith("--- page 1 of 2 ---").contains("The dragon sleeps");
        java.nio.file.Path cache = configuration.getDataFolder().toPath().resolve("joi-documents").resolve(joi.getUuid()).resolve("docs").resolve("tale.pdf");
        java.nio.file.Path kept;
        try (var list = java.nio.file.Files.list(cache)) {
            kept = list.filter(p -> p.toString().endsWith(".txt")).findFirst().orElseThrow();
        }
        java.nio.file.attribute.FileTime made = java.nio.file.Files.getLastModifiedTime(kept);
        Thread.sleep(20);
        // read again: the kept text, not converted again
        assertThat(workspaceService.open(joi).readText(files.parse("/docs/tale.pdf"))).isEqualTo(text);
        assertThat(java.nio.file.Files.getLastModifiedTime(kept)).isEqualTo(made);
        // her file functions read and search it
        var tools = new com.github.enerccio.llm.commons.domain.service.agent.AgentFileToolsImpl(workspaceService.open(joi));
        String[] found = new String[1];
        tools.grepFiles(new com.github.enerccio.llm.commons.domain.service.function.FunctionContinuation<>() {
            @Override
            public void complete(String result) {
                found[0] = result;
            }

            @Override
            public void fail(String message) {
                found[0] = "FAILED " + message;
            }

            @Override
            public void fail(Throwable error) {
                found[0] = "FAILED " + error;
            }

            @Override
            public boolean isCancelled() {
                return false;
            }
        }, "dragon", "/", false, false, null);
        assertThat(found[0]).contains("/docs/tale.pdf").contains("The dragon sleeps");
        // the file deleted: its text too
        files.delete(files.parse("/docs/tale.pdf"), false);
        assertThat(cache).doesNotExist();
    }
}
