// SPDX-License-Identifier: GPL-3.0-only
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import javax.imageio.ImageIO;

/** Artwork is produced locally. No logo, captured image or recorded audio is read. */
class Artwork {
    static Path root;
    static void png(BufferedImage image, String name) throws IOException {
        Path p = root.resolve(name + ".png");
        Files.createDirectories(p.getParent());
        if (!ImageIO.write(image, "png", p.toFile())) throw new IOException(name);
    }
    static Graphics2D canvas(BufferedImage image) {
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        return g;
    }
    static void home(boolean kia) throws IOException {
        var img = new BufferedImage(192,192,BufferedImage.TYPE_INT_ARGB);
        var g = canvas(img);
        g.setPaint(new GradientPaint(0,0,new Color(0x123752),192,192,new Color(0x091525)));
        g.fillRoundRect(0,0,192,192,48,48);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(12,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        g.drawPolyline(new int[]{42,96,150},new int[]{90,43,90},3);
        g.drawPolyline(new int[]{56,56,136,136},new int[]{88,141,141,88},4);
        g.setColor(new Color(kia ? 0x5eebce : 0x84baff));
        g.fillRoundRect(84,100,24,47,9,9);
        g.dispose();
        png(img,"res/raw/ic_car_home");
        if (!kia) png(img,"res/raw/placeholder_icon");
    }
    static void theme(String name, int tint, int index) throws IOException {
        var img = new BufferedImage(384,324,BufferedImage.TYPE_INT_RGB);
        var g = canvas(img);
        var accent = new Color(tint);
        g.setPaint(new GradientPaint(0,0,accent.darker().darker(),0,300,new Color(0x081220)));
        g.fillRect(0,0,384,324);
        g.setColor(accent);
        g.setStroke(new BasicStroke(5,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        for(int cx : new int[]{103,281}) {
            g.drawArc(cx-76,86,152,152,-36,252);
            for(int j=0;j<13;j++) {
                double a = Math.toRadians(216-j*21);
                double x = Math.cos(a), y = -Math.sin(a);
                g.drawLine(cx+(int)(61*x),162+(int)(61*y),cx+(int)(66*x),162+(int)(66*y));
            }
            g.setColor(Color.WHITE);
            g.drawLine(cx,162,cx-32+index*30,121);
            g.fillOval(cx-6,156,12,12);
            g.setColor(accent);
        }
        for(int j=0;j<=index;j++) g.fillRoundRect(182-index*14+j*28,263,20,6,6,6);
        g.dispose();
        png(img,"assets/kia/cluster-theme/"+name);
        png(img,"res/drawable-nodpi/set_bg_split_img_cluster_usm_"+name);
    }
    public static void main(String[] args) throws IOException {
        root = Path.of(args[0]);
        boolean kia = args[2].equals("kiaplay");
        if (args[1].equals("common")) { home(kia); return; }
        if (kia) {
            theme("neo",0x70e6cd,0);
            theme("connected",0x6db8ff,1);
            theme("galactic",0xcb97fa,2);
        }
        Files.createDirectories(root.resolve("assets"));
        try(var out = new BufferedOutputStream(Files.newOutputStream(root.resolve("assets/navigation_test.pcm")))) {
            for(int i=0;i<44100;i++) {
                double envelope = Math.min(1,Math.min(i,44099-i)/2205.0);
                int sample = (int)(3200*envelope*Math.sin(2*Math.PI*440*i/44100));
                out.write(sample); out.write(sample>>8);
            }
        }
    }
}
