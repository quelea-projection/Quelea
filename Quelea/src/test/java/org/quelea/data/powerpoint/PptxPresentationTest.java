package org.quelea.data.powerpoint;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.apache.poi.sl.usermodel.PictureData;
import org.apache.poi.sl.usermodel.ShapeType;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quelea.testutil.FxTestSupport;

@DisplayName("PowerPoint previews")
public class PptxPresentationTest {
    @TempDir Path directory;

    @Test
    public void rendersLibreOfficeExportWithImageUpright() throws Exception {
        FxTestSupport.assumeAvailable();
        Path file = directory.resolve("libreoffice.pptx");
        try (var input = getClass().getResourceAsStream("libreoffice-orientation.pptx")) {
            Assertions.assertNotNull(input);
            Files.copy(input, file);
        }
        var pixels = new PPTXPresentation(file.toString()).getSlide(0).getImage().getPixelReader();
        var top = pixels.getColor(200, 350);
        var bottom = pixels.getColor(200, 650);
        Assertions.assertTrue(top.getRed() > 0.8 && top.getBlue() < 0.2, "Image top should be red");
        Assertions.assertTrue(bottom.getBlue() > 0.8 && bottom.getRed() < 0.2, "Image bottom should be blue");
    }

    @Test
    public void respectsImageFlipFlags() throws Exception {
        FxTestSupport.assumeAvailable();
        BufferedImage image = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        graphics.setColor(Color.RED);
        graphics.fillRect(0, 0, 50, 50);
        graphics.setColor(Color.GREEN);
        graphics.fillRect(50, 0, 50, 50);
        graphics.setColor(Color.BLUE);
        graphics.fillRect(0, 50, 50, 50);
        graphics.setColor(Color.YELLOW);
        graphics.fillRect(50, 50, 50, 50);
        graphics.dispose();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        Path file = directory.resolve("flips.pptx");
        try (XMLSlideShow slideshow = new XMLSlideShow()) {
            slideshow.setPageSize(new Dimension(960, 540));
            var data = slideshow.addPicture(png.toByteArray(), PictureData.PictureType.PNG);
            for (int i = 0; i < 4; i++) {
                var picture = slideshow.createSlide().createPicture(data);
                picture.setAnchor(new Rectangle2D.Double(100, 100, 200, 200));
                picture.setFlipHorizontal((i & 1) != 0);
                picture.setFlipVertical((i & 2) != 0);
            }
            try (var output = Files.newOutputStream(file)) {
                slideshow.write(output);
            }
        }
        var presentation = new PPTXPresentation(file.toString());
        Color[] expected = {Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW};
        for (int i = 0; i < expected.length; i++) {
            var actual = presentation.getSlide(i).getImage().getPixelReader().getColor(250, 250);
            Assertions.assertEquals(expected[i].getRed() / 255.0, actual.getRed(), 0.02, "red channel, slide " + i);
            Assertions.assertEquals(expected[i].getGreen() / 255.0, actual.getGreen(), 0.02, "green channel, slide " + i);
            Assertions.assertEquals(expected[i].getBlue() / 255.0, actual.getBlue(), 0.02, "blue channel, slide " + i);
        }
    }

    @Test
    public void rendersBothSlidesOfARealPresentation() throws Exception {
        FxTestSupport.assumeAvailable();
        Path file = directory.resolve("slides.pptx");
        try (XMLSlideShow presentation = new XMLSlideShow()) {
            presentation.createSlide();
            presentation.createSlide();
            try (var out = Files.newOutputStream(file)) {
                presentation.write(out);
            }
        }
        Presentation presentation = new PresentationFactory().getPresentation(file.toFile());
        Assertions.assertEquals(2, presentation.getSlides().length);
        Assertions.assertEquals(1080, presentation.getSlide(0).getImage().getHeight());
        Assertions.assertEquals(1080, presentation.getSlide(1).getImage().getHeight());
    }

    @Test
    public void previewOfNative1080HeightDoesNotReuseScaleFromPreviousPresentation() throws Exception {
        FxTestSupport.assumeAvailable();
        Path smaller = createPresentation("small.pptx", 960, 540);
        Path nativeSize = createPresentation("native.pptx", 1920, 1080);
        new PPTXPresentation(smaller.toString());
        var image = new PPTXPresentation(nativeSize.toString()).getSlide(0).getImage();
        var inside = image.getPixelReader().getColor((int) (image.getWidth() * 0.1), 100);
        var outside = image.getPixelReader().getColor((int) (image.getWidth() * 0.4), 100);
        Assertions.assertTrue(inside.getRed() > 0.8 && inside.getGreen() < 0.2, "The rectangle should be red");
        Assertions.assertFalse(outside.getRed() > 0.8 && outside.getGreen() < 0.2, "The rectangle must not extend beyond its original width");
    }

    @Test
    public void renderingMultipleSlidesDoesNotChangePageSize() throws Exception {
        FxTestSupport.assumeAvailable();
        try (XMLSlideShow slideshow = new XMLSlideShow()) {
            slideshow.setPageSize(new Dimension(960, 540));
            for (int i = 0; i < 2; i++) {
                var shape = slideshow.createSlide().createAutoShape();
                shape.setShapeType(ShapeType.RECT);
                shape.setAnchor(new Rectangle2D.Double(0, 0, 240, 135));
                shape.setFillColor(Color.RED);
            }
            for (var slide : slideshow.getSlides()) {
                var image = new PresentationSlide(slide, 1).getImage();
                Assertions.assertEquals(1920, image.getWidth());
                var inside = image.getPixelReader().getColor(400, 100);
                var outside = image.getPixelReader().getColor(800, 100);
                Assertions.assertTrue(inside.getRed() > 0.8 && inside.getGreen() < 0.2);
                Assertions.assertFalse(outside.getRed() > 0.8 && outside.getGreen() < 0.2);
                Assertions.assertEquals(new Dimension(960, 540), slideshow.getPageSize());
            }
        }
    }

    private Path createPresentation(String name, int width, int height) throws Exception {
        Path file = directory.resolve(name);
        try (XMLSlideShow slideshow = new XMLSlideShow()) {
            slideshow.setPageSize(new Dimension(width, height));
            var shape = slideshow.createSlide().createAutoShape();
            shape.setShapeType(ShapeType.RECT);
            shape.setAnchor(new Rectangle2D.Double(0, 0, width / 4.0, height / 4.0));
            shape.setFillColor(Color.RED);
            try (var out = Files.newOutputStream(file)) {
                slideshow.write(out);
            }
        }
        return file;
    }
}
