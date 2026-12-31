package dev.architectvillager.client;

import dev.architectvillager.ModPayloads;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Background thread only: validate, shrink to 768 px and re-encode as JPEG (also strips metadata). */
final class ImageLoader {
    static byte[] load(Path file) throws IOException {
        if (!Files.isRegularFile(file)) throw new IOException("That is not a file.");
        if (Files.size(file) > 15_000_000) throw new IOException("Image is over 15 MB.");
        try (ImageInputStream in = ImageIO.createImageInputStream(file.toFile())) {
            var readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new IOException("Use a PNG, JPG, GIF or BMP image.");
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                // Check dimensions before decoding, to avoid running out of memory.
                long w = reader.getWidth(0), h = reader.getHeight(0);
                if (w * h > 40_000_000L) throw new IOException("Image dimensions are too large.");
                return encode(reader.read(0));
            } finally {
                reader.dispose();
            }
        }
    }

    private static byte[] encode(BufferedImage source) throws IOException {
        double scale = Math.min(1.0, 768.0 / Math.max(source.getWidth(), source.getHeight()));
        BufferedImage small = new BufferedImage(Math.max(1, (int) (source.getWidth() * scale)),
                Math.max(1, (int) (source.getHeight() * scale)), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = small.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(source, 0, 0, small.getWidth(), small.getHeight(), Color.WHITE, null);
        g.dispose();
        source.flush();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(small, "jpg", out);
        small.flush();
        if (out.size() > ModPayloads.CHUNK * ModPayloads.MAX_CHUNKS) throw new IOException("Image is too detailed.");
        return out.toByteArray();
    }
}
