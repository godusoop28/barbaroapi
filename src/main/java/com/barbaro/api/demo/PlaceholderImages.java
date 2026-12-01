package com.barbaro.api.demo;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** Imágenes ilustrativas propias (generadas) para el perfil de demostración. No son fotografías reales. */
final class PlaceholderImages {
    private PlaceholderImages() {}

    static byte[] product(String title, String code, int variant) {
        int w = 900, h = 675;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Color[] bgs = {new Color(0xF5F2ED), new Color(0xEFE8DF), new Color(0xF2EEE8), new Color(0xE9E1D6)};
        Color[] tones = {new Color(0x9B846D), new Color(0x7A5F4B), new Color(0xB8A48D), new Color(0x5E4A3E)};
        g.setColor(bgs[Math.abs(variant) % bgs.length]);
        g.fillRect(0, 0, w, h);
        Color tone = tones[Math.abs(variant) % tones.length];
        // Silueta abstracta de mueble
        g.setColor(new Color(0, 0, 0, 18));
        g.fill(new Ellipse2D.Double(170, 470, 560, 40));
        g.setColor(tone);
        switch (Math.abs(variant) % 4) {
            case 0 -> { // sofá
                g.fill(new RoundRectangle2D.Double(180, 300, 540, 140, 40, 40));
                g.fill(new RoundRectangle2D.Double(160, 250, 80, 190, 30, 30));
                g.fill(new RoundRectangle2D.Double(660, 250, 80, 190, 30, 30));
                g.setColor(tone.darker());
                g.fillRect(210, 440, 16, 40);
                g.fillRect(674, 440, 16, 40);
            }
            case 1 -> { // mesa
                g.fill(new Ellipse2D.Double(220, 260, 460, 90));
                g.setColor(tone.darker());
                g.fillRect(430, 320, 40, 160);
                g.fill(new Ellipse2D.Double(360, 465, 180, 26));
            }
            case 2 -> { // sillón
                g.fill(new RoundRectangle2D.Double(300, 220, 300, 230, 70, 70));
                g.setColor(tone.darker());
                g.fillRect(330, 450, 14, 36);
                g.fillRect(556, 450, 14, 36);
            }
            default -> { // espejo / cuadro
                g.setStroke(new BasicStroke(18f));
                g.draw(new Ellipse2D.Double(310, 150, 280, 320));
            }
        }
        g.setColor(new Color(0x40, 0x26, 0x22));
        g.setFont(new Font(Font.SERIF, Font.PLAIN, 44));
        FontMetrics fm = g.getFontMetrics();
        g.drawString(title, (w - fm.stringWidth(title)) / 2, 90);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 20));
        fm = g.getFontMetrics();
        g.setColor(new Color(0x77, 0x73, 0x6D));
        g.drawString(code, (w - fm.stringWidth(code)) / 2, 125);
        String note = "Imagen ilustrativa · demostración";
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 16));
        fm = g.getFontMetrics();
        g.drawString(note, (w - fm.stringWidth(note)) / 2, h - 30);
        g.dispose();
        return png(img);
    }

    static byte[] swatch(Color color) {
        BufferedImage img = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, 200, 200);
        g.setColor(new Color(255, 255, 255, 40));
        for (int i = 0; i < 200; i += 6) g.drawLine(i, 0, i, 200);
        g.dispose();
        return png(img);
    }

    private static byte[] png(BufferedImage img) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
