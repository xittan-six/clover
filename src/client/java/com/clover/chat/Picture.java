package com.clover.chat;

import com.clover.hud.GifDecoder;
import com.clover.hud.Gifs;
import com.clover.hud.Pictures;
import org.lwjgl.sdl.SDLClipboard;
import org.lwjgl.sdl.SDLStdinc;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gets a picture ready to send: small enough for the server, and with nothing in it but the picture.
 * A photo from a phone can hold the place it was taken, so stills are always written anew.
 */
public final class Picture {
    private Picture() { }

    static final int MOST = 1_400_000;
    /** Longest sides of a still, and of a GIF that has to be made smaller. */
    private static final int STILL = 900;
    private static final int[] GIF_SIDES = {320, 240, 170, 120};
    private static final int GIF_FRAMES = 60, OPEN = 1200;
    private static final long FILE = 40L << 20;

    /** Throws words for the player when it can't be sent. */
    static byte[] ready(byte[] bytes) throws IOException {
        try {
            if (gif(bytes)) return moving(bytes);
            Pictures.Still still = Pictures.still(bytes);
            for (int side = STILL; side >= 100; side = side * 2 / 3) {
                byte[] out = still(still, side);
                if (out.length <= MOST) return out;
            }
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            throw new IOException("That isn't a PNG, JPG or GIF Clover can read");
        }
        throw new IOException("That picture is too big to send");
    }

    static boolean gif(byte[] b) { return b.length > 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F'; }

    /** What came from someone else is looked at before it is unpacked: a small file can claim to be enormous. */
    static void check(byte[] b) throws IOException {
        int w = 0, h = 0;
        if (gif(b) && b.length > 10) {
            w = b[6] & 255 | (b[7] & 255) << 8;
            h = b[8] & 255 | (b[9] & 255) << 8;
        } else if (b.length > 24 && (b[0] & 255) == 0x89) {
            ByteBuffer png = ByteBuffer.wrap(b);
            w = png.getInt(16);
            h = png.getInt(20);
        } else for (int at = 2; at + 9 < b.length && (b[0] & 255) == 0xFF && (b[at] & 255) == 0xFF; ) {
            int kind = b[at + 1] & 255;
            if (kind >= 0xC0 && kind <= 0xCF && kind != 0xC4 && kind != 0xC8 && kind != 0xCC) {
                h = (b[at + 5] & 255) << 8 | b[at + 6] & 255;
                w = (b[at + 7] & 255) << 8 | b[at + 8] & 255;
                break;
            }
            at += 2 + ((b[at + 2] & 255) << 8 | b[at + 3] & 255);
        }
        if (w <= 0 || h <= 0 || w > OPEN || h > OPEN) throw new IOException("a picture of " + w + " by " + h);
    }

    private static int[] fit(int w, int h, int side) {
        float by = Math.min(1, side / (float) Math.max(w, h));
        return new int[]{Math.max(1, Math.round(w * by)), Math.max(1, Math.round(h * by))};
    }

    /** {@link Gifs#shrink} hands the colours back the other way round, for the graphics card. */
    private static BufferedImage image(int[] argb, int w, int h, int tw, int th, boolean clear) {
        int[] px = Gifs.shrink(argb, w, h, tw, th);
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            // A GIF's pixel is either there or not.
            int a = clear ? c & 0xFF000000 : 0;
            px[i] = a | (c & 255) << 16 | c & 0xFF00 | c >> 16 & 255;
        }
        BufferedImage out = new BufferedImage(tw, th, clear ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        out.setRGB(0, 0, tw, th, px, 0, tw);
        return out;
    }

    private static boolean clear(int[] argb) {
        for (int c : argb) if (c >>> 24 < 250) return true;
        return false;
    }

    private static byte[] still(Pictures.Still s, int side) throws IOException {
        int[] size = fit(s.w(), s.h(), side);
        boolean clear = clear(s.argb());
        BufferedImage image = image(s.argb(), s.w(), s.h(), size[0], size[1], clear);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageWriter writer = ImageIO.getImageWritersByFormatName(clear ? "png" : "jpeg").next();
        try (var to = new MemoryCacheImageOutputStream(out)) {
            writer.setOutput(to);
            ImageWriteParam how = writer.getDefaultWriteParam();
            if (!clear) {
                how.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                how.setCompressionQuality(.9f);
            }
            writer.write(null, new IIOImage(image, null, null), how);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    private static byte[] moving(byte[] bytes) throws IOException {
        GifDecoder gif = new GifDecoder(bytes);
        if (bytes.length <= MOST && gif.width <= OPEN && gif.height <= OPEN) return bytes;
        for (int side : GIF_SIDES) {
            byte[] out = moving(new GifDecoder(bytes), side);
            if (out != null) return out;
        }
        throw new IOException("too big");
    }

    /** The GIF at another size, with fewer frames if there were very many; or null when that is still too big. */
    private static byte[] moving(GifDecoder gif, int side) throws IOException {
        int[] size = fit(gif.width, gif.height, side);
        int every = (gif.count() + GIF_FRAMES - 1) / GIF_FRAMES;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        try (var to = new MemoryCacheImageOutputStream(out)) {
            writer.setOutput(to);
            writer.prepareWriteSequence(null);
            for (int i = 0; i < gif.count(); i += every) {
                int delay = 0;
                int[] frame = null;
                for (int j = i; j < Math.min(gif.count(), i + every); j++) {
                    int[] next = gif.next();
                    delay += gif.delay();
                    if (j == i) frame = every == 1 ? next : next.clone();
                }
                boolean clear = clear(frame);
                BufferedImage image = image(frame, gif.width, gif.height, size[0], size[1], clear);
                writer.writeToSequence(new IIOImage(image, null, timing(writer, image, delay, clear, i == 0)), null);
                to.flush();
                if (out.size() > MOST) return null;
            }
            writer.endWriteSequence();
        } finally {
            writer.dispose();
        }
        return out.size() > MOST ? null : out.toByteArray();
    }

    private static IIOMetadata timing(ImageWriter writer, BufferedImage image, int delay, boolean clear, boolean first) throws IOException {
        IIOMetadata data = writer.getDefaultImageMetadata(new ImageTypeSpecifier(image), null);
        String format = data.getNativeMetadataFormatName();
        IIOMetadataNode root = new IIOMetadataNode(format), control = new IIOMetadataNode("GraphicControlExtension");
        control.setAttribute("disposalMethod", clear ? "restoreToBackgroundColor" : "none");
        control.setAttribute("userInputFlag", "FALSE");
        control.setAttribute("transparentColorFlag", "FALSE");
        control.setAttribute("transparentColorIndex", "0");
        control.setAttribute("delayTime", Integer.toString(Math.clamp(delay / 10, 2, 65535)));
        root.appendChild(control);
        if (first) {
            IIOMetadataNode all = new IIOMetadataNode("ApplicationExtensions"), loop = new IIOMetadataNode("ApplicationExtension");
            loop.setAttribute("applicationID", "NETSCAPE");
            loop.setAttribute("authenticationCode", "2.0");
            loop.setUserObject(new byte[]{1, 0, 0});
            all.appendChild(loop);
            root.appendChild(all);
        }
        data.mergeTree(format, root);
        return data;
    }

    // -- where they come from ------------------------------------------------------------

    /** A picture that was copied, or null. The game itself only looks for text. */
    public static byte[] copied() {
        for (String kind : new String[]{"image/gif", "image/png", "image/jpeg", "image/bmp"}) {
            try {
                if (!SDLClipboard.SDL_HasClipboardData(kind)) continue;
                ByteBuffer data = SDLClipboard.SDL_GetClipboardData(kind);
                if (data == null) continue;
                try {
                    byte[] out = new byte[data.remaining()];
                    data.get(0, out);
                    if (out.length > 0) return out;
                } finally {
                    SDLStdinc.SDL_free(data);
                }
            } catch (RuntimeException e) {
                System.err.println("[Clover] clipboard: " + e);
            }
        }
        return null;
    }

    private static final Pattern LINK = Pattern.compile("https://\\S+"),
            FILE_LINK = Pattern.compile("(?i)\\.(?:gif|png|jpe?g)(?:[?#].*)?$"),
            SITES = Pattern.compile("(?i)(?:^|\\.)(?:tenor\\.com|giphy\\.com|imgur\\.com)$"),
            SHOWN = Pattern.compile("(?i)<meta[^>]+(?:property|name)=[\"'](?:og:image|twitter:image)(?::url)?[\"'][^>]*content=[\"']([^\"']+)"),
            SHOWN_BACK = Pattern.compile("(?i)<meta[^>]+content=[\"']([^\"']+)[\"'][^>]*(?:property|name)=[\"'](?:og:image|twitter:image)(?::url)?[\"']");

    /** Whether a message is nothing but a link to a picture. */
    static boolean link(String text) {
        if (!LINK.matcher(text).matches()) return false;
        try {
            URI uri = URI.create(text);
            return uri.getHost() != null && (FILE_LINK.matcher(text).find() || SITES.matcher(uri.getHost().toLowerCase(Locale.ROOT)).find());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * The picture behind a link. Only the sender's game ever opens it: the picture itself is what is
     * sent, so a link can't be used to find out where a friend is.
     */
    static byte[] fetch(HttpClient http, String link) throws IOException, InterruptedException {
        byte[] got = get(http, link);
        if (got.length > 0 && got[0] != '<' && got[0] != '\n' && got[0] != ' ') return got;
        String page = new String(got, java.nio.charset.StandardCharsets.UTF_8);
        for (Pattern p : new Pattern[]{SHOWN, SHOWN_BACK}) {
            Matcher m = p.matcher(page);
            if (m.find() && m.group(1).startsWith("https://")) return get(http, m.group(1).replace("&amp;", "&"));
        }
        throw new IOException("no picture");
    }

    private static byte[] get(HttpClient http, String link) throws IOException, InterruptedException {
        HttpResponse<InputStream> answer = http.send(HttpRequest.newBuilder(URI.create(link)).timeout(Duration.ofSeconds(20))
                .header("User-Agent", "Mozilla/5.0 (compatible; Clover)").build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = answer.body()) {
            if (answer.statusCode() != 200) throw new IOException("answered " + answer.statusCode());
            byte[] out = in.readNBytes((int) FILE + 1);
            if (out.length > FILE) throw new IOException("too big");
            return out;
        }
    }
}
