package com.github.enerccio.joi.node.fx;

import com.github.enerccio.joi.node.NodeSettings;
import com.github.enerccio.joi.node.renderer.BodyFiles;
import com.github.enerccio.joi.node.renderer.RendererServer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.ZoomEvent;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * Her body in Chromium in a window, from the node's cache, without a server: for development. Shows the newest cached
 * {@code .joim} and {@code .joia}, and loops the animation of uuid {@code JOI_PREVIEW_PLAY} when set; with
 * {@code JOI_PREVIEW_SHOT}, saves the pane's frame there as a PNG after 15 s; with {@code JOI_PREVIEW_INPUT}, a
 * folder, tries the pane's input after 15 s as a user would (a scroll up, a drag to the right, a pinch together),
 * saving a frame before and after each into that folder ({@code 0-before.png}, {@code 1-scrolled.png},
 * {@code 2-dragged.png}, {@code 3-pinched.png}).
 * <p>
 * {@code mvn -o -Pfx compile exec:exec@run -pl joi-node -Dnode.args=preview}
 */
public class RendererPreviewApp extends Application {

    private RendererServer renderer;
    private ChromiumPane pane;

    @Override
    public void start(Stage stage) throws Exception {
        NodeSettings settings = NodeSettings.standard(getParameters().getRaw().toArray(String[]::new));
        renderer = new RendererServer();
        renderer.show(BodyFiles.unpack(newest(settings.cache(), ".joim"), newest(settings.cache(), ".joia"),
                settings.cache().resolve("unpacked")));
        String play = System.getenv("JOI_PREVIEW_PLAY");
        if (play != null) {
            renderer.play(play, true);
        }
        System.out.println(renderer.url());
        Thread.ofPlatform().daemon().start(() -> {
            try {
                var client = Chromium.client(settings.dir());
                Platform.runLater(() -> {
                    pane = new ChromiumPane(client, renderer.url().toString());
                    stage.setScene(new Scene(pane, 600, 800));
                    stage.setTitle("Joi renderer");
                    stage.show();
                    String shot = System.getenv("JOI_PREVIEW_SHOT");
                    if (shot != null) {
                        javafx.animation.PauseTransition later = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(15));
                        later.setOnFinished(e -> pane.saveFrame(Path.of(shot)));
                        later.play();
                    }
                    String input = System.getenv("JOI_PREVIEW_INPUT");
                    if (input != null) {
                        tryInput(Path.of(input));
                    }
                });
            } catch (Exception e) {
                e.printStackTrace();
                Platform.exit();
            }
        });
    }

    /** Plays the steps one after another, a second and a half apart. */
    private void tryInput(Path folder) {
        double x = pane.getWidth() / 2;
        double y = pane.getHeight() / 2;
        List<Runnable> steps = List.of(
                () -> pane.saveFrame(folder.resolve("0-before.png")),
                () -> {
                    for (int i = 0; i < 10; i++) {
                        javafx.event.Event.fireEvent(pane, new ScrollEvent(ScrollEvent.SCROLL, x, y, x, y, false, false, false, false,
                                false, false, 0, 40, 0, 40 * (i + 1), ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                                ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
                    }
                },
                () -> pane.saveFrame(folder.resolve("1-scrolled.png")),
                () -> {
                    mouse(MouseEvent.MOUSE_PRESSED, x, y, true);
                    for (int i = 1; i <= 10; i++) {
                        mouse(MouseEvent.MOUSE_DRAGGED, x + 15 * i, y, true);
                    }
                    mouse(MouseEvent.MOUSE_RELEASED, x + 150, y, false);
                },
                () -> pane.saveFrame(folder.resolve("2-dragged.png")),
                () -> {
                    for (int i = 0; i < 5; i++) {
                        javafx.event.Event.fireEvent(pane, new ZoomEvent(ZoomEvent.ZOOM, x, y, x, y, false, false, false, false,
                                false, false, 0.8, Math.pow(0.8, i + 1), null));
                    }
                },
                () -> pane.saveFrame(folder.resolve("3-pinched.png")));
        javafx.animation.SequentialTransition all = new javafx.animation.SequentialTransition();
        all.getChildren().add(new javafx.animation.PauseTransition(javafx.util.Duration.seconds(15)));
        for (Runnable step : steps) {
            javafx.animation.PauseTransition pause = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(1.5));
            pause.setOnFinished(e -> step.run());
            all.getChildren().add(pause);
        }
        all.play();
    }

    private void mouse(javafx.event.EventType<MouseEvent> type, double x, double y, boolean down) {
        javafx.event.Event.fireEvent(pane, new MouseEvent(type, x, y, x, y, MouseButton.PRIMARY, 1, false, false, false, false,
                down, false, false, false, false, false, null));
    }

    @Override
    public void stop() {
        if (pane != null) {
            pane.close();
        }
        renderer.close();
        Chromium.dispose();
        Runtime.getRuntime().halt(0);
    }

    private static Path newest(Path dir, String extension) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(file -> file.getFileName().toString().endsWith(extension))
                    .max(Comparator.comparing(file -> file.toFile().lastModified())).orElse(null);
        }
    }
}
