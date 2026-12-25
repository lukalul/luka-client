package dev.cbui.mixin;

import dev.cbui.feature.borders.BlockBorders;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Block Borders: a bordered face of a whole block in the world is drawn as up to nine pieces, each through the game's own
 * method with narrower bounds. Smooth lighting is spread over the pieces. The Vulkan renderer builds chunks through this too.
 */
@Mixin(RenderBlocks.class)
public abstract class BlockBordersRenderBlocksMixin {
  @Shadow public IBlockAccess blockAccess;
  @Shadow public IIcon overrideBlockTexture;
  @Shadow public boolean enableAO;
  @Shadow public double renderMinX, renderMaxX, renderMinY, renderMaxY, renderMinZ, renderMaxZ;
  @Shadow public float colorRedTopLeft, colorRedBottomLeft, colorRedBottomRight, colorRedTopRight;
  @Shadow public float colorGreenTopLeft, colorGreenBottomLeft, colorGreenBottomRight, colorGreenTopRight;
  @Shadow public float colorBlueTopLeft, colorBlueBottomLeft, colorBlueBottomRight, colorBlueTopRight;
  @Shadow public int brightnessTopLeft, brightnessBottomLeft, brightnessBottomRight, brightnessTopRight;

  @Shadow public abstract void renderFaceYNeg(Block block, double x, double y, double z, IIcon icon);
  @Shadow public abstract void renderFaceYPos(Block block, double x, double y, double z, IIcon icon);
  @Shadow public abstract void renderFaceZNeg(Block block, double x, double y, double z, IIcon icon);
  @Shadow public abstract void renderFaceZPos(Block block, double x, double y, double z, IIcon icon);
  @Shadow public abstract void renderFaceXNeg(Block block, double x, double y, double z, IIcon icon);
  @Shadow public abstract void renderFaceXPos(Block block, double x, double y, double z, IIcon icon);

  @Unique private boolean cbui$inWorld, cbui$splitting;
  @Unique private int cbui$x, cbui$y, cbui$z;
  @Unique private BlockBorders.Face cbui$face;
  /** Red, green and blue of the four corners in the game's order: top left, bottom left, bottom right, top right. */
  @Unique private final float[] cbui$colours = new float[12];
  @Unique private final int[] cbui$lights = new int[4];
  /** For each of the four corners of a piece, the share each corner of the face has in it. */
  @Unique private final float[] cbui$shares = new float[16];

  /** By side, for the game's four corners: 1 when it is the right one, 2 when it is the upper one. */
  @Unique private static final int[][] CBUI$CORNERS = {{2, 0, 1, 3}, {1, 3, 2, 0}, {3, 2, 0, 1}, {2, 0, 1, 3}, {3, 2, 0, 1}, {0, 1, 3, 2}};

  @Inject(method = "renderStandardBlock", at = @At("HEAD"), require = 0)
  private void cbui$begin(Block block, int x, int y, int z, CallbackInfoReturnable<Boolean> cir) {
    cbui$inWorld = BlockBorders.on() && blockAccess != null && overrideBlockTexture == null;
    cbui$x = x;
    cbui$y = y;
    cbui$z = z;
  }

  @Inject(method = "renderStandardBlock", at = @At("RETURN"), require = 0)
  private void cbui$end(Block block, int x, int y, int z, CallbackInfoReturnable<Boolean> cir) {
    cbui$inWorld = false;
  }

  @Inject(method = "renderFaceYNeg", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$borderYNeg(Block block, double x, double y, double z, IIcon icon, CallbackInfo ci) {
    if (cbui$border(block, x, y, z, 0)) ci.cancel();
  }

  @Inject(method = "renderFaceYPos", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$borderYPos(Block block, double x, double y, double z, IIcon icon, CallbackInfo ci) {
    if (cbui$border(block, x, y, z, 1)) ci.cancel();
  }

  @Inject(method = "renderFaceZNeg", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$borderZNeg(Block block, double x, double y, double z, IIcon icon, CallbackInfo ci) {
    if (cbui$border(block, x, y, z, 2)) ci.cancel();
  }

  @Inject(method = "renderFaceZPos", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$borderZPos(Block block, double x, double y, double z, IIcon icon, CallbackInfo ci) {
    if (cbui$border(block, x, y, z, 3)) ci.cancel();
  }

  @Inject(method = "renderFaceXNeg", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$borderXNeg(Block block, double x, double y, double z, IIcon icon, CallbackInfo ci) {
    if (cbui$border(block, x, y, z, 4)) ci.cancel();
  }

  @Inject(method = "renderFaceXPos", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$borderXPos(Block block, double x, double y, double z, IIcon icon, CallbackInfo ci) {
    if (cbui$border(block, x, y, z, 5)) ci.cancel();
  }

  @Unique
  private boolean cbui$border(Block block, double x, double y, double z, int side) {
    if (!cbui$inWorld || cbui$splitting) return false;
    if (renderMinX > 0 || renderMinY > 0 || renderMinZ > 0 || renderMaxX < 1 || renderMaxY < 1 || renderMaxZ < 1) return false;
    if (cbui$face == null) cbui$face = new BlockBorders.Face();
    BlockBorders.Face face = cbui$face;
    if (!face.take(blockAccess, block, cbui$x, cbui$y, cbui$z, side)) return false;
    cbui$colours[0] = colorRedTopLeft; cbui$colours[1] = colorRedBottomLeft; cbui$colours[2] = colorRedBottomRight; cbui$colours[3] = colorRedTopRight;
    cbui$colours[4] = colorGreenTopLeft; cbui$colours[5] = colorGreenBottomLeft; cbui$colours[6] = colorGreenBottomRight; cbui$colours[7] = colorGreenTopRight;
    cbui$colours[8] = colorBlueTopLeft; cbui$colours[9] = colorBlueBottomLeft; cbui$colours[10] = colorBlueBottomRight; cbui$colours[11] = colorBlueTopRight;
    cbui$lights[0] = brightnessTopLeft; cbui$lights[1] = brightnessBottomLeft; cbui$lights[2] = brightnessBottomRight; cbui$lights[3] = brightnessTopRight;
    cbui$splitting = true;
    try {
      for (int j = 0; j < 3; j++) for (int i = 0; i < 3; i++) {
        if (face.empty(i, j)) continue;
        cbui$bounds(face.rightAxis(), face.rightBack(), face.columns[i], face.columns[i + 1]);
        cbui$bounds(face.upAxis(), face.upBack(), face.rows[j], face.rows[j + 1]);
        if (enableAO) cbui$light(CBUI$CORNERS[side], face.columns[i], face.columns[i + 1], face.rows[j], face.rows[j + 1]);
        cbui$piece(block, x, y, z, side, face.icon(i, j));
      }
    } finally {
      cbui$splitting = false;
      renderMinX = renderMinY = renderMinZ = 0;
      renderMaxX = renderMaxY = renderMaxZ = 1;
      colorRedTopLeft = cbui$colours[0]; colorRedBottomLeft = cbui$colours[1]; colorRedBottomRight = cbui$colours[2]; colorRedTopRight = cbui$colours[3];
      colorGreenTopLeft = cbui$colours[4]; colorGreenBottomLeft = cbui$colours[5]; colorGreenBottomRight = cbui$colours[6]; colorGreenTopRight = cbui$colours[7];
      colorBlueTopLeft = cbui$colours[8]; colorBlueBottomLeft = cbui$colours[9]; colorBlueBottomRight = cbui$colours[10]; colorBlueTopRight = cbui$colours[11];
      brightnessTopLeft = cbui$lights[0]; brightnessBottomLeft = cbui$lights[1]; brightnessBottomRight = cbui$lights[2]; brightnessTopRight = cbui$lights[3];
    }
    return true;
  }

  @Unique
  private void cbui$bounds(int axis, boolean back, float from, float to) {
    double min = back ? 1 - to : from, max = back ? 1 - from : to;
    if (axis == 0) { renderMinX = min; renderMaxX = max; }
    else if (axis == 1) { renderMinY = min; renderMaxY = max; }
    else { renderMinZ = min; renderMaxZ = max; }
  }

  @Unique
  private void cbui$light(int[] corners, float left, float right, float bottom, float top) {
    for (int k = 0; k < 4; k++) {
      float r = (corners[k] & 1) != 0 ? right : left, u = (corners[k] & 2) != 0 ? top : bottom;
      for (int c = 0; c < 4; c++) cbui$shares[k * 4 + c] = ((corners[c] & 1) != 0 ? r : 1 - r) * ((corners[c] & 2) != 0 ? u : 1 - u);
    }
    colorRedTopLeft = cbui$mix(0, 0); colorRedBottomLeft = cbui$mix(0, 1); colorRedBottomRight = cbui$mix(0, 2); colorRedTopRight = cbui$mix(0, 3);
    colorGreenTopLeft = cbui$mix(4, 0); colorGreenBottomLeft = cbui$mix(4, 1); colorGreenBottomRight = cbui$mix(4, 2); colorGreenTopRight = cbui$mix(4, 3);
    colorBlueTopLeft = cbui$mix(8, 0); colorBlueBottomLeft = cbui$mix(8, 1); colorBlueBottomRight = cbui$mix(8, 2); colorBlueTopRight = cbui$mix(8, 3);
    brightnessTopLeft = cbui$glow(0); brightnessBottomLeft = cbui$glow(1); brightnessBottomRight = cbui$glow(2); brightnessTopRight = cbui$glow(3);
  }

  @Unique
  private float cbui$mix(int part, int corner) {
    float sum = 0;
    for (int c = 0; c < 4; c++) sum += cbui$colours[part + c] * cbui$shares[corner * 4 + c];
    return sum;
  }

  @Unique
  private int cbui$glow(int corner) {
    float low = 0.5f, high = 0.5f;
    for (int c = 0; c < 4; c++) {
      low += (cbui$lights[c] & 0xFFFF) * cbui$shares[corner * 4 + c];
      high += (cbui$lights[c] >>> 16) * cbui$shares[corner * 4 + c];
    }
    return (int) low | (int) high << 16;
  }

  @Unique
  private void cbui$piece(Block block, double x, double y, double z, int side, IIcon icon) {
    switch (side) {
      case 0: renderFaceYNeg(block, x, y, z, icon); break;
      case 1: renderFaceYPos(block, x, y, z, icon); break;
      case 2: renderFaceZNeg(block, x, y, z, icon); break;
      case 3: renderFaceZPos(block, x, y, z, icon); break;
      case 4: renderFaceXNeg(block, x, y, z, icon); break;
      default: renderFaceXPos(block, x, y, z, icon); break;
    }
  }
}
