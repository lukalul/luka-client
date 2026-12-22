package dev.hcfopt;

import net.minecraft.client.renderer.Tessellator;

/**
 * The faces of a body part go into its display list as one draw. The game makes a draw of its own out of every face, so a
 * player in armor was over a hundred draws. Only on the render thread, while ModelRenderer compiles a part.
 */
public final class BodyParts {
    public static boolean enabled = !"false".equalsIgnoreCase(System.getProperty("luka.bodyparts"));

    private static boolean compiling, open;

    private BodyParts() { }

    public static void begin() {
        compiling = enabled;
        open = false;
    }

    public static void end() {
        close();
        compiling = false;
    }

    /** Ends the joined draw, before something that draws in its own way. */
    public static void close() {
        if (open) {
            open = false;
            Tessellator.instance.draw();
        }
    }

    public static void startQuad(Tessellator tessellator) {
        if (!compiling || tessellator != Tessellator.instance) {
            tessellator.startDrawingQuads();
        } else if (!open) {
            tessellator.startDrawingQuads();
            open = true;
        }
    }

    public static int endQuad(Tessellator tessellator) {
        return open && tessellator == Tessellator.instance ? 0 : tessellator.draw();
    }
}
