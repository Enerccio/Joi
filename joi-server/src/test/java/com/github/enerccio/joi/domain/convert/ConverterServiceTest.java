package com.github.enerccio.joi.domain.convert;

import com.github.enerccio.joi.domain.convert.ConverterException.Reason;
import com.github.enerccio.joi.domain.convert.ConverterWorkspace.State;
import com.github.enerccio.joi.protocol.joim.JoimFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The conversions of the page without a login, with a shell script in the place of Blender: an upload becomes a .joim, a failure keeps what is
 * needed to look at it, the limits hold, and nothing is left when an upload is deleted or not used.
 */
class ConverterServiceTest {

    @TempDir
    Path dir;

    private ConverterServiceImpl service;
    private Path root;

    @BeforeEach
    void setUp() throws Exception {
        root = dir.resolve("data/work/converter");
        service = service();
        service.afterPropertiesSet();
    }

    private ConverterServiceImpl service() {
        ConverterServiceImpl made = new ConverterServiceImpl();
        made.setRoot(root);
        made.setPort("8092");
        made.setMaxUploadMb(1);
        return made;
    }

    @AfterEach
    void tearDown() {
        service.destroy();
    }

    /** A Blender that writes a report and a VRM, fails, or hangs. */
    private void blender(String kind) throws Exception {
        Path vrm = dir.resolve("made.vrm");
        Files.write(vrm, glb());
        Path script = dir.resolve("blender-" + kind + ".sh");
        Files.writeString(script, """
                #!/bin/sh
                for last; do :; done
                out=$(sed -E 's/.*"output":"([^"]*)".*/\\1/' "$last")
                report=$(sed -E 's/.*"report":"([^"]*)".*/\\1/' "$last")
                echo "[convert] step import $out"
                case %s in
                  hang) touch '%s'; exec sleep 60;;
                  fail) echo '{"meshes":[{"name":"Body","triangles":100,"shapeKeys":2}],"error":"the FBX has no armature"}' > "$report"; exit 1;;
                esac
                echo '{"meshes":[{"name":"Body","triangles":100,"shapeKeys":2}],"materials":[],"expressions":[],"humanoidMissing":[],"warnings":[],"triangles":100}' > "$report"
                cp '%s' "$out"
                """.formatted(kind, dir.resolve("hangs"), vrm));
        script.toFile().setExecutable(true);
        service.setBlender(script.toString());
    }

    /** The smallest binary glTF that is a VRM. */
    private static byte[] glb() throws IOException {
        String json = "{\"asset\":{\"version\":\"2.0\"},\"nodes\":[{\"name\":\"Hips\"}],\"extensionsUsed\":[\"VRMC_vrm\"],"
                + "\"extensions\":{\"VRMC_vrm\":{\"specVersion\":\"1.0\",\"humanoid\":{\"humanBones\":{\"hips\":{\"node\":0}}}}}}";
        byte[] text = (json + " ".repeat((4 - json.length() % 4) % 4)).getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0x676C5446);
        out.writeInt(Integer.reverseBytes(2));
        out.writeInt(Integer.reverseBytes(20 + text.length));
        out.writeInt(Integer.reverseBytes(text.length));
        out.writeInt(0x4A534F4E);
        out.write(text);
        return bytes.toByteArray();
    }

    private ConverterWorkspace upload() throws Exception {
        return service.upload("Mira.fbx", new ByteArrayInputStream(new byte[64]));
    }

    private static void await(BooleanSupplier condition) throws Exception {
        for (int i = 0; i < 1000 && !condition.getAsBoolean(); i++) {
            Thread.sleep(10);
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }

    private List<Path> folders() throws IOException {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> all = Files.list(root)) {
            return all.toList();
        }
    }

    @Test
    void anUploadBecomesAJoimWithWhatWasChosen() throws Exception {
        blender("ok");
        ConverterWorkspace workspace = upload();
        assertThat(service.find(workspace.getId())).isSameAs(workspace);
        assertThat(workspace.getState()).isEqualTo(State.NEW);
        service.convert(workspace);
        await(() -> !workspace.getState().busy());
        assertThat(workspace.getError()).isNull();
        assertThat(workspace.getState()).isEqualTo(State.DONE);

        workspace.getModel().setRemovedToggles(List.of("mesh:Body"));
        File joim = workspace.writeJoim();
        File vrm = dir.resolve("read.vrm").toFile();
        JoimFile.Contents contents = JoimFile.read(joim, vrm, bytes -> {
        });
        assertThat(contents.meta().getAsJsonObject("model").get("name").getAsString()).isEqualTo("Mira");
        assertThat(contents.meta().getAsJsonObject("model").getAsJsonArray("removedToggles").toString()).contains("mesh:Body");
        assertThat(vrm).hasSameBinaryContentAs(workspace.getVrm());
        // written anew each time, the one before does not stay
        assertThat(workspace.writeJoim()).isNotEqualTo(joim);
        assertThat(joim).doesNotExist();
        // the unpacked files are gone
        assertThat(workspace.getFolder().resolve("work")).doesNotExist();
    }

    @Test
    void aFailureKeepsWhatIsNeededToLookAtItAndNothingOfTheAvatar() throws Exception {
        blender("fail");
        ConverterWorkspace workspace = upload();
        workspace.getModel().setDropShapeKeys(List.of("Fangs"));
        service.convert(workspace);
        await(() -> workspace.getState() == State.FAILED);
        assertThat(workspace.getError()).isEqualTo("the FBX has no armature");
        try (ZipFile zip = new ZipFile(service.writeReport(workspace))) {
            assertThat(zip.stream().map(ZipEntry::getName))
                    .containsExactlyInAnyOrder("about.json", "log.txt", "report.json", "settings.json", "materials.json", "files.txt");
            assertThat(new String(zip.getInputStream(zip.getEntry("settings.json")).readAllBytes(), StandardCharsets.UTF_8)).contains("Fangs");
            assertThat(new String(zip.getInputStream(zip.getEntry("log.txt")).readAllBytes(), StandardCharsets.UTF_8))
                    .contains("[convert] step import").contains("FAILED: the FBX has no armature");
            // where the server keeps its files is nobody's business
            for (ZipEntry entry : zip.stream().toList()) {
                assertThat(new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8)).doesNotContain(root.toString());
            }
            assertThat(new String(zip.getInputStream(zip.getEntry("files.txt")).readAllBytes(), StandardCharsets.UTF_8)).contains("Mira.fbx");
        }
        // it can be converted again
        blender("ok");
        service.convert(workspace);
        await(() -> workspace.getState() == State.DONE);
    }

    @Test
    void whatIsNotUsedIsDeletedAndAFailureLaterThanTheRest() throws Exception {
        ConverterWorkspace idle = upload();
        blender("fail");
        ConverterWorkspace failed = upload();
        service.convert(failed);
        await(() -> failed.getState() == State.FAILED);

        service.sweep(Instant.now().plus(Duration.ofMinutes(20)));
        assertThat(service.find(idle.getId())).isNotNull();
        service.sweep(Instant.now().plus(Duration.ofMinutes(40)));
        assertThat(service.find(idle.getId())).isNull();
        assertThat(idle.isDeleted()).isTrue();
        assertThat(folders()).containsExactly(failed.getFolder());
        service.sweep(Instant.now().plus(Duration.ofHours(25)));
        assertThat(folders()).isEmpty();
    }

    @Test
    void deletingEndsAConversionThatRunsAndTheNextOneStarts() throws Exception {
        blender("hang");
        ConverterWorkspace running = upload();
        ConverterWorkspace waiting = upload();
        service.convert(running);
        await(() -> Files.exists(dir.resolve("hangs")));
        blender("ok");
        service.convert(waiting);
        assertThat(waiting.getState()).isEqualTo(State.WAITING);
        assertThat(service.ahead(waiting)).isEqualTo(1);
        // a running conversion is in use
        service.sweep(Instant.now().plus(Duration.ofDays(2)));
        assertThat(running.isDeleted()).isFalse();

        service.delete(running);
        await(() -> waiting.getState() == State.DONE);
        assertThat(folders()).containsExactly(waiting.getFolder());
    }

    @Test
    void theLimitsHoldAndARefusedUploadLeavesNothing() throws Exception {
        assertThatThrownBy(() -> service.upload("Mira.fbx", new ByteArrayInputStream(new byte[1024 * 1024 + 1])))
                .isInstanceOfSatisfying(ConverterException.class, e -> assertThat(e.reason()).isEqualTo(Reason.TOO_LARGE));
        assertThatThrownBy(() -> service.upload("Mira.txt", new ByteArrayInputStream(new byte[8])))
                .isInstanceOfSatisfying(ConverterException.class, e -> assertThat(e.reason()).isEqualTo(Reason.NOT_A_MODEL));
        assertThatThrownBy(() -> service.upload("Mira.unitypackage", new ByteArrayInputStream(new byte[8])))
                .isInstanceOfSatisfying(ConverterException.class, e -> assertThat(e.reason()).isEqualTo(Reason.UNREADABLE));
        assertThat(folders()).isEmpty();

        service.setMaxUploads(1);
        ConverterWorkspace first = upload();
        assertThatThrownBy(this::upload).isInstanceOfSatisfying(ConverterException.class, e -> assertThat(e.reason()).isEqualTo(Reason.FULL));
        // one that nobody used for long makes room
        first.setLastActivity(Instant.now().minus(Duration.ofHours(1)));
        ConverterWorkspace second = upload();
        assertThat(folders()).containsExactly(second.getFolder());
    }

    @Test
    void anUploadThatIsHugeUnpackedFails() throws Exception {
        blender("ok");
        service.setMaxUnpackedMb(1);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("Mira.fbx"));
            zip.write(new byte[8 * 1024 * 1024]);
        }
        ConverterWorkspace workspace = service.upload("Mira.zip", new ByteArrayInputStream(bytes.toByteArray()));
        service.convert(workspace);
        await(() -> workspace.getState() == State.FAILED);
        assertThat(workspace.getError()).contains("too large unpacked");
    }

    @Test
    void aVrmNeedsNoConversion() throws Exception {
        ConverterWorkspace workspace = service.upload("Mira.vrm", new ByteArrayInputStream(glb()));
        assertThat(workspace.getState()).isEqualTo(State.DONE);
        assertThat(JoimFile.read(workspace.writeJoim(), dir.resolve("read.vrm").toFile(), bytes -> {
        }).hasModel()).isTrue();
    }

    @Test
    void aStartDeletesWhatAnotherServerLeft() throws Exception {
        Files.createDirectories(root.resolve("old"));
        ConverterServiceImpl next = service();
        next.setPort("");
        next.afterPropertiesSet();
        assertThat(next.getPort()).isZero();
        assertThat(folders()).isEmpty();
    }
}
