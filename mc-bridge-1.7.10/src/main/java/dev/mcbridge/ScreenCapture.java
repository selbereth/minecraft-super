package dev.mcbridge;

import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.IntBuffer;
import java.util.Base64;
import java.util.Map;

/**
 * A picture of the game's own last drawn frame (not the desktop or other windows), returned as a JPEG.
 * Nothing is written to disk. Called from the HTTP thread; only the capture runs on the render thread.
 */
final class ScreenCapture {
    private static final int DEFAULT_WIDTH = 1280;
    private static final int MIN_WIDTH = 320;
    private static final int MAX_WIDTH = 1920;

    private ScreenCapture() {}

    static JsonObject take(Map<String, String> q) throws Exception {
        int maxWidth = DEFAULT_WIDTH;
        if (q.get("width") != null) {
            try {
                maxWidth = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, Integer.parseInt(q.get("width").trim())));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("width must be an integer");
            }
        }
        return encode(BridgeServer.onGameThread(ScreenCapture::capture), maxWidth);
    }

    /** The last drawn frame, read the way the game's own screenshot key does. Game thread only. */
    private static BufferedImage capture() {
        Minecraft mc = Minecraft.getMinecraft();
        boolean offscreen = OpenGlHelper.isFramebufferEnabled();
        Framebuffer buffer = mc.getFramebuffer();
        int width = offscreen ? buffer.framebufferTextureWidth : mc.displayWidth;
        int height = offscreen ? buffer.framebufferTextureHeight : mc.displayHeight;
        IntBuffer pixels = BufferUtils.createIntBuffer(width * height);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        if (offscreen) {
            int bound = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, buffer.framebufferTexture);
            GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, pixels);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, bound);
        } else {
            GL11.glReadPixels(0, 0, width, height, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, pixels);
        }
        int[] data = new int[width * height];
        pixels.get(data);

        // The picture is the used part of the texture, stored bottom row first.
        int shownWidth = offscreen ? buffer.framebufferWidth : width;
        int shownHeight = offscreen ? buffer.framebufferHeight : height;
        BufferedImage image = new BufferedImage(shownWidth, shownHeight, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < shownHeight; y++) {
            image.setRGB(0, shownHeight - 1 - y, shownWidth, 1, data, y * width, width);
        }
        return image;
    }

    private static JsonObject encode(BufferedImage full, int maxWidth) throws IOException {
        BufferedImage out = full;
        if (full.getWidth() > maxWidth) {
            int height = Math.max(1, full.getHeight() * maxWidth / full.getWidth());
            out = new BufferedImage(maxWidth, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(full, 0, 0, maxWidth, height, null);
            g.dispose();
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        if (!ImageIO.write(out, "jpg", bytes)) throw new IOException("no JPEG writer available");

        JsonObject o = new JsonObject();
        o.addProperty("width", out.getWidth());
        o.addProperty("height", out.getHeight());
        o.addProperty("window_width", full.getWidth());
        o.addProperty("window_height", full.getHeight());
        o.addProperty("image_mime", "image/jpeg");
        o.addProperty("image_base64", Base64.getEncoder().encodeToString(bytes.toByteArray()));
        return o;
    }
}
