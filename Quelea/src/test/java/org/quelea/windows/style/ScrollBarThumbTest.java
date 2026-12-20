package org.quelea.windows.style;

import java.nio.file.Files;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ListView;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.quelea.services.utils.QueleaProperties;
import static org.junit.jupiter.api.Assertions.*;

class ScrollBarThumbTest {
    @BeforeAll
    static void setUp() throws Exception {
        QueleaProperties.init(Files.createTempDirectory("quelea-scrollbar-test").toString());
        try {
            CompletableFuture<Void> started = new CompletableFuture<>();
            Platform.startup(() -> started.complete(null));
            started.get(15, TimeUnit.SECONDS);
        } catch (IllegalStateException alreadyStarted) {
            // Another test started JavaFX.
        } catch (UnsupportedOperationException unavailable) {
            Assumptions.abort("JavaFX is unavailable: " + unavailable);
        }
        Platform.setImplicitExit(false);
    }

    @Test
    void virtualizedListKeepsItsVerticalThumbGrabbable() throws Exception {
        onFx(() -> {
            ListView<String> list = new ListView<>();
            for (int i = 0; i < 500; i++) list.getItems().add("Item " + i);
            StackPane root = new StackPane(list);
            Scene scene = new Scene(root, 400, 400);
            StyleManager.apply(scene);
            root.applyCss();
            root.resize(400, 400);
            root.layout();
            ScrollBar bar = list.lookupAll(".scroll-bar").stream()
                    .filter(ScrollBar.class::isInstance).map(ScrollBar.class::cast)
                    .filter(b -> b.getOrientation() == Orientation.VERTICAL).findFirst().orElseThrow();
            assertTrue(bar.lookup(".thumb").getLayoutBounds().getHeight() >= 40);
            assertTrue(bar.getWidth() <= 16);
            return null;
        });
    }

    @Test
    void largeContentKeepsBothThumbsGrabbableAndScrollable() throws Exception {
        onFx(() -> {
            Pane content = new Pane();
            content.setPrefSize(20000, 20000);
            ScrollPane pane = new ScrollPane(content);
            StackPane root = new StackPane(pane);
            Scene scene = new Scene(root, 400, 400);
            StyleManager.apply(scene);
            root.applyCss();
            root.resize(400, 400);
            root.layout();

            for (Orientation orientation : Orientation.values()) {
                ScrollBar bar = pane.lookupAll(".scroll-bar").stream()
                        .filter(ScrollBar.class::isInstance).map(ScrollBar.class::cast)
                        .filter(b -> b.getOrientation() == orientation).findFirst().orElseThrow();
                Node thumb = bar.lookup(".thumb");
                double length = orientation == Orientation.VERTICAL
                        ? thumb.getLayoutBounds().getHeight() : thumb.getLayoutBounds().getWidth();
                double breadth = orientation == Orientation.VERTICAL ? bar.getWidth() : bar.getHeight();
                assertTrue(length >= 40, orientation + " thumb length: " + length);
                assertTrue(breadth <= 16, orientation + " bar breadth: " + breadth);

                double start = orientation == Orientation.VERTICAL ? thumb.getBoundsInParent().getMinY() : thumb.getBoundsInParent().getMinX();
                bar.setValue(bar.getMax());
                root.layout();
                double end = orientation == Orientation.VERTICAL ? thumb.getBoundsInParent().getMinY() : thumb.getBoundsInParent().getMinX();
                assertTrue(end > start, orientation + " thumb should move across its track");
            }
            return null;
        });
    }

    private static <T> T onFx(Supplier<T> action) throws Exception {
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try { result.complete(action.get()); }
            catch (Throwable ex) { result.completeExceptionally(ex); }
        });
        return result.get(15, TimeUnit.SECONDS);
    }
}
