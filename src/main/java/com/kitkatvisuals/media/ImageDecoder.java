package com.kitkatvisuals.media;

import org.w3c.dom.Node;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** PNG, JPG, BMP и GIF в кадры PNG. Чистая Java без Minecraft. Большие картинки уменьшаются, длинные гифки обрезаются. */
public final class ImageDecoder {
    public static final int MAX_SIDE = 256;
    public static final int MAX_FRAMES = 100;
    private static final long MAX_FILE = 20L * 1024 * 1024;

    public record Frame(byte[] png, int delayMs) {}

    public record Decoded(int width, int height, List<Frame> frames) {}

    private ImageDecoder() {}

    public static boolean supported(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".gif") || n.endsWith(".bmp");
    }

    public static Decoded decode(File file) throws IOException {
        if (file.length() > MAX_FILE) throw new IOException("Файл больше 20 МБ");
        try (ImageInputStream in = ImageIO.createImageInputStream(file)) {
            if (in == null) throw new IOException("Не удалось открыть файл");
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new IOException("Неизвестный формат картинки");
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                boolean gif = "gif".equalsIgnoreCase(reader.getFormatName());
                int count = gif ? Math.min(MAX_FRAMES, reader.getNumImages(true)) : 1;
                int cw = reader.getWidth(0);
                int ch = reader.getHeight(0);
                if (gif && reader.getStreamMetadata() != null) {      // размер холста гифки может быть больше первого кадра
                    Node root = reader.getStreamMetadata().getAsTree(reader.getStreamMetadata().getNativeMetadataFormatName());
                    Node screen = child(root, "LogicalScreenDescriptor");
                    cw = Math.max(cw, attr(screen, "logicalScreenWidth", cw));
                    ch = Math.max(ch, attr(screen, "logicalScreenHeight", ch));
                }
                if (cw <= 0 || ch <= 0 || (long) cw * ch > 40_000_000L) throw new IOException("Слишком большое разрешение");
                double k = Math.min(1.0, MAX_SIDE / (double) Math.max(cw, ch));
                int w = Math.max(1, (int) Math.round(cw * k));
                int h = Math.max(1, (int) Math.round(ch * k));

                BufferedImage canvas = new BufferedImage(cw, ch, BufferedImage.TYPE_INT_ARGB);
                List<Frame> frames = new ArrayList<>();
                for (int i = 0; i < count; i++) {
                    BufferedImage part = reader.read(i);
                    int left = 0, top = 0, delay = 100;
                    String disposal = "none";
                    if (gif) {
                        var meta = reader.getImageMetadata(i);
                        Node root = meta.getAsTree(meta.getNativeMetadataFormatName());
                        Node desc = child(root, "ImageDescriptor");
                        Node ctl = child(root, "GraphicControlExtension");
                        left = attr(desc, "imageLeftPosition", 0);
                        top = attr(desc, "imageTopPosition", 0);
                        delay = attr(ctl, "delayTime", 10) * 10;
                        if (delay < 20) delay = 100;                  // как в браузерах
                        disposal = text(ctl, "disposalMethod", "none");
                    }
                    BufferedImage backup = disposal.equals("restoreToPrevious") ? copy(canvas) : null;
                    Graphics2D g = canvas.createGraphics();
                    g.drawImage(part, left, top, null);
                    g.dispose();
                    frames.add(new Frame(png(scale(canvas, w, h)), delay));
                    if (disposal.equals("restoreToBackgroundColor")) {
                        Graphics2D c = canvas.createGraphics();
                        c.setComposite(java.awt.AlphaComposite.Clear);
                        c.fillRect(left, top, part.getWidth(), part.getHeight());
                        c.dispose();
                    } else if (backup != null) {
                        canvas = backup;
                    }
                }
                return new Decoded(w, h, frames);
            } finally {
                reader.dispose();
            }
        }
    }

    private static BufferedImage copy(BufferedImage src) {
        return scale(src, src.getWidth(), src.getHeight());
    }

    private static BufferedImage scale(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    private static byte[] png(BufferedImage img) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static Node child(Node root, String name) {
        for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeName().equals(name)) return n;
        }
        return null;
    }

    private static String text(Node n, String attr, String def) {
        if (n == null || n.getAttributes().getNamedItem(attr) == null) return def;
        return n.getAttributes().getNamedItem(attr).getNodeValue();
    }

    private static int attr(Node n, String attr, int def) {
        try {
            return Integer.parseInt(text(n, attr, Integer.toString(def)));
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
