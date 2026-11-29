package dev.fastsearch.android;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import javax.imageio.ImageIO;

/** Host adapter for the actual production angle and text gates. Does not model Android rendering. */
public final class OcrDeskewCheck {
    public static void main(String[] args) throws Exception {
        if (args[0].equals("select")) {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
                for (String line; (line = r.readLine()) != null;) {
                    String[] fields = line.split("\t", -1);
                    System.out.println(OcrDeskew.preferRetry(decode(fields[0]), Integer.parseInt(fields[1]),
                            decode(fields[2]), Integer.parseInt(fields[3])));
                }
            }
            return;
        }
        for (int j = 1; j < args.length; j++) {
            BufferedImage source = ImageIO.read(new File(args[j]));
            double scale = Math.min(1, (double) OcrDeskew.SIDE / Math.max(source.getWidth(), source.getHeight()));
            int w = (int) Math.round(source.getWidth() * scale), h = (int) Math.round(source.getHeight() * scale);
            BufferedImage sample = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = sample.createGraphics();
            try {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, w, h);
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(source, 0, 0, w, h, null);
            } finally { g.dispose(); }
            int[] argb = sample.getRGB(0, 0, w, h, null, 0, w);
            long[] timings = new long[7];
            float angle = 0;
            for (int i = 0; i < timings.length; i++) {
                int[] scratch = argb.clone();
                long t = System.nanoTime();
                angle = OcrDeskew.estimate(scratch, w, h);
                timings[i] = System.nanoTime() - t;
            }
            Arrays.sort(timings);
            System.out.printf(java.util.Locale.ROOT, "%.2f\t%.3f%n", angle, timings[3] / 1e6);
        }
    }

    private static String decode(String s) {
        return new String(Base64.getDecoder().decode(s), StandardCharsets.UTF_8);
    }
}
