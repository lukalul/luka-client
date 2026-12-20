package dev.cbui.cosmetics;

import java.awt.image.BufferedImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/**
 * Retained batches for one design. Near: one list per joint, side and frame, so each joint can turn (glow texels in a
 * second list drawn at full brightness). Far: both wings in one list, baked per frame and per 3 degree step of the
 * inner joint's turn with the outer joints resting, made the first time that step is seen; a distant wearer costs one
 * draw (two with glow) instead of one per joint and side. A list keeps one pass at one brightness: lists mixing
 * lightmap values per vertex measured slower on OpenGL, and the Vulkan renderer keeps only shapes in a list.
 */
final class WingMesh {
  static final float STEP = 3;
  /**
   * Degrees each wing is raised outwards from its root, so the pair rises in a V from the upper back instead of
   * hanging level and low. Applied to the root in WingLayer for near wings and baked into the far lists here.
   */
  static final float LIFT = 28;
  /** Farthest the wing roots sit behind the body's centre, in pixels: the membrane lies on the back (body half depth 2). */
  static final float BACK = 2.6f;
  /** Farthest each wing root sits from the spine, in pixels, so the pair starts between the shoulder blades. */
  static final float ROOT = 1.5f;
  /** Degrees taken off the inner joint's sweep, so the wings stay near the plane of the back instead of standing off behind it. */
  static final float SWEEP_CUT = 18;

  /** Where a wing root sits from the spine, in pixels. */
  static float root(WingModel m) { return Math.min(m.root, ROOT); }

  private static final float LIFT_COS = (float) Math.cos(Math.toRadians(LIFT)), LIFT_SIN = (float) Math.sin(Math.toRadians(LIFT));

  final WingModel model;
  /** ((frame*2 + side)*joints + joint)*2 + {shape, glow}. */
  final int[] near;
  /** frame and step -> {shape, glow}; see {@link #far}. */
  private final java.util.Map<Integer, int[]> far = new java.util.HashMap<>();
  final ResourceLocation texture;
  private final int width, height;
  private final BufferedImage image, mask;
  private int side, shift;
  private boolean flat, lit;
  // Baking for far lists: the current joint's turn about Y (cos, sin) and offset, in blocks.
  private float bakeC = 1, bakeS, bakeX, bakeZ, bakeTurn;

  WingMesh(WingModel m, BufferedImage image, BufferedImage mask) {
    model = m;
    this.image = image;
    this.mask = mask;
    width = image.getWidth();
    height = image.getHeight();
    DynamicTexture atlas = new DynamicTexture(image);
    texture = Minecraft.getMinecraft().getTextureManager().getDynamicTextureLocation("luka_wing", atlas);
    int joints = m.joints.length;
    near = new int[m.frames * 2 * joints * 2];
    for (int f = 0; f < m.frames; f++) {
      shift = f * width / m.frames;
      for (side = -1; side <= 1; side += 2) {
        flat = false;
        bake(-1);
        for (int j = 0; j < joints; j++) {
          int at = nearIndex(f, side, j);
          near[at] = begin();
          shapes(j);
          end();
          if (mask != null && glowing(j)) {
            near[at + 1] = begin();
            glows(j);
            end();
          }
        }
      }
    }
  }

  /** Both wings of a distant wearer at this frame with the inner joints turned by about {@code turn} degrees (sides mirrored). */
  int[] far(int frame, float turn) {
    int step = Math.max(-500, Math.min(500, Math.round(turn / STEP)));
    Integer key = frame * 1024 + step + 512;
    int[] lists = far.get(key);
    if (lists != null) return lists;
    if (far.size() >= 160) {
      for (int[] old : far.values()) for (int id : old) if (id != 0) GL11.glDeleteLists(id, 1);
      far.clear();
    }
    lists = new int[2];
    shift = frame * width / model.frames;
    flat = true;
    int joints = model.joints.length;
    boolean glows = false;
    for (int j = 0; j < joints && mask != null; j++) glows |= glowing(j);
    for (int pass = 0; pass < (glows ? 2 : 1); pass++) {
      lists[pass] = begin();
      for (side = -1; side <= 1; side += 2) {
        bakeTurn = -side * step * STEP;
        for (int j = 0; j < joints; j++) {
          bake(j);
          if (pass == 0) shapes(j);
          else glows(j);
        }
      }
      end();
    }
    bake(-1);
    far.put(key, lists);
    return lists;
  }

  int nearIndex(int frame, int sign, int joint) {
    return ((frame * 2 + (sign > 0 ? 1 : 0)) * model.joints.length + joint) * 2;
  }

  void dispose() {
    for (int id : near) if (id != 0) GL11.glDeleteLists(id, 1);
    for (int[] lists : far.values()) for (int id : lists) if (id != 0) GL11.glDeleteLists(id, 1);
    far.clear();
    Minecraft.getMinecraft().getTextureManager().deleteTexture(texture);
  }

  /** Far lists: each side starts at its root turned by the baked step; each later joint adds its offset and resting turn. */
  private void bake(int joint) {
    if (joint < 0) {
      bakeC = 1; bakeS = 0; bakeX = 0; bakeZ = 0;
      return;
    }
    if (joint == 0) {
      double r = Math.toRadians(bakeTurn);
      bakeC = (float) Math.cos(r); bakeS = (float) Math.sin(r);
      bakeX = side * root(model) / 16; bakeZ = 0;
      return;
    }
    float t = side * model.joints[joint - 1].length / 16;
    bakeX += bakeC * t;
    bakeZ -= bakeS * t;
    double total = Math.atan2(bakeS, bakeC) + Math.toRadians(-side * model.joints[joint].rest);
    bakeC = (float) Math.cos(total);
    bakeS = (float) Math.sin(total);
  }

  private int begin() {
    int id = GL11.glGenLists(1);
    if (id == 0) throw new IllegalStateException("Wing list unavailable");
    GL11.glNewList(id, GL11.GL_COMPILE);
    GL11.glBegin(GL11.GL_QUADS);
    return id;
  }

  private static void end() {
    GL11.glEnd();
    GL11.glEndList();
  }

  private boolean glowing(int joint) {
    for (WingModel.Part p : model.parts) if (p.joint == joint) {
      int w = p.box ? 2*(p.w+p.depth) : p.w;
      int h = p.box ? p.h+p.depth : p.h*p.layers;
      for (int y=0; y<h; y++) for (int x=0; x<w; x++)
        if (opaque(mask, shift+p.u+x, p.v+y)) return true;
    }
    return false;
  }

  private void shapes(int joint) {
    lit = false;
    emit(joint);
  }

  /** The full-bright overlay texels of one joint. */
  private void glows(int joint) {
    lit = true;
    emit(joint);
    lit = false;
  }

  private void emit(int joint) {
    if (model.legacy) {
      float w = model.joints[joint].length, h = model.config.get("height").getAsFloat();
      face(2, 1, 0,0,0,w,h, joint*width/3,0,width/3,height);
      face(2,-1, 0,0,0,w,h, joint*width/3,0,width/3,height);
    }
    boolean panel = false;
    if (flat) for (WingModel.Part p : model.parts) if (p.joint == joint && !p.box) panel = true;
    for (WingModel.Part p : model.parts) if (p.joint == joint) {
      if (panel && p.box) continue;
      if (p.box) box(p);
      else for (int k=0; k<p.layers; k++) slab(p,k);
    }
  }

  private void box(WingModel.Part p) {
    int u = shift + p.u, v = p.v, w = p.w, h = p.h, d = p.depth;
    float x = p.x, y = p.y, z = p.z;
    face(2, 1, x,y,z+d,w,h,u+2*d+w,v+d,w,h);
    face(2,-1, x,y,z,w,h,u+d,v+d,w,h);
    if (flat) return;
    face(0,-1, x,y,z,d,h,u,v+d,d,h);
    face(0, 1, x+w,y,z,d,h,u+d+w,v+d,d,h);
    face(1,-1, x,y,z,w,d,u+d,v,w,d);
    face(1, 1, x,y+h,z,w,d,u+d+w,v,w,d);
  }

  private static boolean opaque(BufferedImage src, int u, int v) {
    return src.getRGB(u,v) < 0;
  }

  private void slab(WingModel.Part p, int k) {
    int u = shift + p.u, v = p.v + k*p.h;
    float z = p.z + k*p.offset + (flat ? .5f : 0);
    face(2, 1, p.x,p.y,z+(flat?0:1),p.w,p.h,u,v,p.w,p.h);
    face(2,-1, p.x,p.y,z,p.w,p.h,u,v,p.w,p.h);
    if (flat) return;
    for (int j=0; j<p.h; j++) for (int i=0; i<p.w; i++) {
      int a = u+i, b = v+j;
      if (!opaque(image,a,b)) continue;
      float x = p.x+i, y = p.y+j;
      if (i == 0 || !opaque(image,a-1,b)) face(0,-1,x,y,z,1,1,a,b,1,1);
      if (i+1 == p.w || !opaque(image,a+1,b)) face(0,1,x+1,y,z,1,1,a,b,1,1);
      if (j == 0 || !opaque(image,a,b-1)) face(1,-1,x,y,z,1,1,a,b,1,1);
      if (j+1 == p.h || !opaque(image,a,b+1)) face(1,1,x,y+1,z,1,1,a,b,1,1);
    }
  }

  private void face(int axis, int sign, float x, float y, float z, float w, float h, int u, int v, int tw, int th) {
    if (!lit) {
      quad(axis,sign,x,y,z,w,h,u,v,tw,th);
      return;
    }
    // Only marked texels receive the full-bright pass. Bias the overlay toward its normal.
    for (int j=0; j<th; j++) for (int i=0; i<tw; i++) {
      if (!opaque(mask,u+i,v+j) || !opaque(image,u+i,v+j)) continue;
      float offset = .02f * sign;
      quad(axis,sign, x+(axis==0?offset:i), y+(axis==1?offset:j), z+(axis==2?offset:axis==0?i:j),
          1,1,u+i,v+j,1,1);
    }
  }

  private void quad(int axis, int sign, float x, float y, float z, float w, float h, int u, int v, int tw, int th) {
    float nx = axis==0 ? sign*side : 0, nz = axis==2 ? sign : 0;
    // far lists: the same raise about the root as WingLayer gives near wings (turned by -side*LIFT about Z)
    float ls = flat ? -side*LIFT_SIN : 0, lc = flat ? LIFT_COS : 1, root = side*root(model)/16;
    float ox = bakeC*nx + bakeS*nz, oy = axis==1 ? sign : 0;
    GL11.glNormal3f(ox*lc - oy*ls, ox*ls + oy*lc, -bakeS*nx + bakeC*nz);
    boolean reverse = side*sign != (axis==2 ? 1 : -1);
    for (int i=0; i<4; i++) {
      int k = reverse ? 3-i : i;
      boolean right = k==1 || k==2, down = k>=2;
      float a = right ? w : 0, b = down ? h : 0;
      GL11.glTexCoord2f((u+(right?tw-.005f:.005f))/width, (v+(down?th-.005f:.005f))/height);
      float px = side*(x+(axis==0?0:a))/16, pz = (z+(axis==2?0:axis==0?a:b))/16;
      float vx = bakeC*px + bakeS*pz + bakeX - root, vy = (y+(axis==1?0:b))/16;
      GL11.glVertex3f(root + vx*lc - vy*ls, vx*ls + vy*lc, -bakeS*px + bakeC*pz + bakeZ);
    }
  }
}
