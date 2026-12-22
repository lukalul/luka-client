package dev.cbui.render;

import dev.cbui.mixin.TextureObjectsAccessor;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/**
 * Random mob skins of resource packs with Argentum's entity instancing. The mod that picks a skin per mob changes the
 * texture while it is bound; instancing asks for the texture by name and never binds it, so it got the plain one (or none
 * at all, and then switched its texture arrays off). Here a mob texture the pack has variants of is bound once the usual
 * way, and instancing gets the name of what was really bound. Textures without variants cost one map lookup.
 */
public final class MobVariants {
  private static final String[] SUFFIXES = {"2.png", ".properties"};
  private static final Map<ResourceLocation, Boolean> HAS = new HashMap<ResourceLocation, Boolean>();
  private static final Map<Integer, ResourceLocation> BY_ID = new HashMap<Integer, ResourceLocation>();
  private static final Map<Entity, ResourceLocation[]> KEPT = new java.util.IdentityHashMap<Entity, ResourceLocation[]>();
  /** The mob being drawn, null between mobs. */
  public static Entity current;
  private static long keptSince;
  private static boolean listening, failed, binding;

  private MobVariants() { }

  public static ResourceLocation resolve(ResourceLocation asked) {
    if (failed || binding || asked == null) return asked; // binding: our own bind below comes back through here
    try {
      Boolean has = HAS.get(asked);
      if (has == null) HAS.put(asked, has = look(asked));
      return !has ? asked : current == null ? bound(asked) : kept(current, asked);
    } catch (Throwable error) {
      failed = true;
      dev.cbui.Cbui.reportOnce("random mob skins with instancing", error);
      return asked;
    }
  }

  /** The answer for a mob is kept for a second: rules may look at its height or biome, but asking every frame cost 1.4 µs a mob. */
  private static ResourceLocation kept(Entity mob, ResourceLocation asked) {
    long now = System.nanoTime();
    if (now - keptSince > 1_000_000_000L) {
      keptSince = now;
      KEPT.clear();
    }
    ResourceLocation[] kept = KEPT.get(mob);
    if (kept != null && kept[0].equals(asked)) return kept[1];
    ResourceLocation real = bound(asked);
    KEPT.put(mob, new ResourceLocation[] {asked, real});
    return real;
  }

  private static ResourceLocation bound(ResourceLocation asked) {
    TextureManager manager = Minecraft.getMinecraft().getTextureManager();
    int before = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
    binding = true;
    try {
      manager.bindTexture(asked);
    } finally {
      binding = false;
    }
    int id = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
    net.minecraft.client.renderer.GlStateManager.bindTexture(before);
    Map<ResourceLocation, ITextureObject> all = ((TextureObjectsAccessor) manager).cbui$textures();
    ResourceLocation known = BY_ID.get(id);
    if (known != null) {
      ITextureObject still = all.get(known);
      if (still != null && still.getGlTextureId() == id) return known;
    }
    for (Map.Entry<ResourceLocation, ITextureObject> e : all.entrySet())
      if (e.getValue() != null && e.getValue().getGlTextureId() == id) {
        BY_ID.put(id, e.getKey());
        return e.getKey();
      }
    return asked;
  }

  private static boolean look(ResourceLocation asked) {
    IResourceManager resources = Minecraft.getMinecraft().getResourceManager();
    if (!listening) {
      listening = true;
      if (resources instanceof IReloadableResourceManager)
        ((IReloadableResourceManager) resources).registerReloadListener(r -> { HAS.clear(); BY_ID.clear(); KEPT.clear(); });
    }
    String path = asked.getResourcePath();
    if (!path.startsWith("textures/entity/") || !path.endsWith(".png")) return false;
    String name = path.substring("textures/entity/".length(), path.length() - 4);
    for (String suffix : SUFFIXES)
      if (exists(resources, asked, "mcpatcher/mob/" + name + suffix) || exists(resources, asked, "optifine/mob/" + name + suffix)
          || exists(resources, asked, "optifine/random/entity/" + name + suffix)) return true;
    return false;
  }

  private static boolean exists(IResourceManager resources, ResourceLocation asked, String path) {
    try (java.io.InputStream in = resources.getResource(new ResourceLocation(asked.getResourceDomain(), path)).getInputStream()) {
      return in != null;
    } catch (java.io.IOException none) {
      return false;
    }
  }
}
