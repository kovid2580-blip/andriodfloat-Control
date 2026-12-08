package com.floatcontrol.desktop.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;

import javax.imageio.ImageIO;

/**
 * Generates FloatControl application icons in-memory and writes PNG-compressed Windows .ico files.
 */
public final class AppIcon {

    private AppIcon() {
    }

    public static BufferedImage renderIcon(int size, Color statusDotColor) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        float pad = size * 0.06f;
        float bodySize = size - pad * 2f;
        g.setColor(ThemePalette.BG_SURFACE);
        g.fill(new RoundRectangle2D.Float(pad, pad, bodySize, bodySize, size * 0.28f, size * 0.28f));

        g.setColor(ThemePalette.BORDER_SUBTLE);
        g.setStroke(new BasicStroke(Math.max(1f, size * 0.04f)));
        g.draw(new RoundRectangle2D.Float(pad, pad, bodySize, bodySize, size * 0.28f, size * 0.28f));

        float pillW = size * 0.62f;
        float pillH = size * 0.34f;
        float pillX = (size - pillW) * 0.5f;
        float pillY = (size - pillH) * 0.5f;
        g.setColor(ThemePalette.ACCENT_PRIMARY);
        g.fill(new RoundRectangle2D.Float(pillX, pillY, pillW, pillH, pillH, pillH));

        float dotR = Math.max(2f, size * 0.09f);
        g.setColor(ThemePalette.TEXT_PRIMARY);
        g.fillOval(Math.round(pillX + pillW * 0.22f - dotR), Math.round(size * 0.5f - dotR),
                Math.round(dotR * 2f), Math.round(dotR * 2f));
        g.fillOval(Math.round(pillX + pillW * 0.78f - dotR), Math.round(size * 0.5f - dotR),
                Math.round(dotR * 2f), Math.round(dotR * 2f));

        if (statusDotColor != null) {
            float badgeD = Math.max(4f, size * 0.24f);
            g.setColor(statusDotColor);
            g.fillOval(Math.round(size - badgeD - pad), Math.round(pad), Math.round(badgeD), Math.round(badgeD));
        }

        g.dispose();
        return img;
    }

    public static List<Image> createWindowIcons() {
        return Arrays.asList(
                renderIcon(16, null),
                renderIcon(32, null),
                renderIcon(64, null),
                renderIcon(128, null)
        );
    }

    public static void writeWindowsIco(File outFile) throws IOException {
        File parent = outFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Unable to create icon directory: " + parent);
        }
        int[] sizes = {16, 32, 48, 64, 128, 256};
        byte[][] pngBlobs = new byte[sizes.length][];
        for (int i = 0; i < sizes.length; i++) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(renderIcon(sizes[i], null), "png", baos);
            pngBlobs[i] = baos.toByteArray();
        }

        int headerSize = 6 + sizes.length * 16;
        int offset = headerSize;
        ByteBuffer dir = ByteBuffer.allocate(headerSize).order(ByteOrder.LITTLE_ENDIAN);
        dir.putShort((short) 0); // reserved
        dir.putShort((short) 1); // type ICO
        dir.putShort((short) sizes.length);

        for (int i = 0; i < sizes.length; i++) {
            int s = sizes[i];
            dir.put((byte) (s >= 256 ? 0 : s));
            dir.put((byte) (s >= 256 ? 0 : s));
            dir.put((byte) 0); // palette
            dir.put((byte) 0); // reserved
            dir.putShort((short) 1); // color planes
            dir.putShort((short) 32); // bits per pixel
            dir.putInt(pngBlobs[i].length);
            dir.putInt(offset);
            offset += pngBlobs[i].length;
        }

        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            fos.write(dir.array());
            for (byte[] blob : pngBlobs) {
                fos.write(blob);
            }
        }
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 1) {
            throw new IllegalArgumentException("Expected output .ico file path");
        }
        writeWindowsIco(new File(args[0]));
    }
}
