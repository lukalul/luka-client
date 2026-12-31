package dev.subframe;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.util.UUID;

/**
 * The viewer's free camera: the view leaves the recorded player and flies on its own (W A S D, jump key up, sneak key down, sprint key faster,
 * wheel for speed). While it is on, a right click on a player shows the world through that player's eyes; another right click,
 * a movement key or F goes back to flying. Tab frees the mouse for the timeline.
 */
public final class Freecam {
    private static final Minecraft mc = Minecraft.getMinecraft();

    private static boolean on;
    /** The player whose eyes are the camera, or null while flying. */
    private static EntityLivingBase pov;
    private static EntityOtherPlayerMP camera;
    private static double x, y, z;
    private static float yaw, pitch;
    /** The free camera's own view angle; 0: the game's. */
    private static float fov;
    /** The entity the free camera keeps looking at; -1: none. */
    private static int aim = -1;
    private static double speed = 10.0; // blocks per second
    private static long lastNs;
    private static int savedView;
    private static boolean cursor;
    /** The pointer is free but holds the world: moving it turns the view. */
    private static boolean look;
    private static int moveLogs;

    private Freecam() {}

    static boolean on() {
        return on;
    }

    /** True while the camera is not the recorded player's own view (the first-person hand is not drawn then). */
    public static boolean detached() {
        return on && pov != mc.thePlayer;
    }

    /** True when the mouse is free to click the timeline (otherwise it steers the camera). */
    static boolean cursorFree() {
        return !on || cursor;
    }

    /** The pointer was let go because another screen opened: Tab takes it back to steer. */
    static void freeCursor() {
        if (on) {
            cursor = true;
        }
    }

    static String describe() {
        if (!on) {
            return "";
        }
        if (pov == null && (aim >= 0 || fov > 0)) {
            Entity e = aim < 0 || mc.theWorld == null ? null : mc.theWorld.getEntityByID(aim);
            String s = (e == null ? "" : "looking at " + Cast.text(e.getCommandSenderName())) + (e != null && fov > 0 ? ", " : "") + (fov > 0 ? "zoomed to " + Math.round(fov) + " degrees" : "");
            return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
        }
        return pov != null ? "Eyes of " + pov.getCommandSenderName() : "Free camera";
    }

    /** Turns the camera on and leaves the pointer free. */
    static void start() {
        if (!on) {
            enter(false);
            stepBack();
        }
    }

    static void look(boolean held) {
        look = held && on;
        if (look) {
            Mouse.getDX();
            Mouse.getDY();
        }
    }

    /** Whether the camera does more than fly: looks through someone, keeps looking at someone, or is zoomed. */
    static boolean special() {
        return on && (pov != null || aim >= 0 || fov > 0);
    }

    static void toggle() {
        if (on) {
            exit();
        } else {
            enter(true);
            stepBack();
        }
    }

    /** Out of the player's head: three blocks behind and one above their eyes, or as far as there is room. */
    private static void stepBack() {
        if (!on || mc.theWorld == null) {
            return;
        }
        Vec3 look = lookVector(), eye = Vec3.createVectorHelper(x, y, z);
        double tx = -look.xCoord * 3, ty = -look.yCoord * 3 + 1, tz = -look.zCoord * 3, far = Math.sqrt(tx * tx + ty * ty + tz * tz), room = far;
        if (far < 0.01) {
            return;
        }
        net.minecraft.util.MovingObjectPosition wall = mc.theWorld.rayTraceBlocks(eye, Vec3.createVectorHelper(x + tx, y + ty, z + tz));
        if (wall != null && wall.hitVec != null) {
            room = Math.max(0, Vec3.createVectorHelper(x, y, z).distanceTo(wall.hitVec) - 0.3);
        }
        x += tx / far * room;
        y += ty / far * room;
        z += tz / far * room;
        apply();
    }

    /** Turns the camera on; {@code grab}: the mouse steers it at once, else the pointer stays free (Tab steers). */
    private static void enter(boolean grab) {
        if (mc.theWorld == null || mc.thePlayer == null) {
            return;
        }
        GameSettings gs = mc.gameSettings;
        savedView = gs.thirdPersonView;
        gs.thirdPersonView = 0;
        // start where the current view is, so the picture does not jump
        EntityLivingBase view = mc.renderViewEntity == null ? mc.thePlayer : mc.renderViewEntity;
        float partial = ((dev.subframe.mixin.MinecraftAccessor) mc).subframe$getTimer().renderPartialTicks;
        x = view.prevPosX + (view.posX - view.prevPosX) * partial;
        y = view.prevPosY + (view.posY - view.prevPosY) * partial + eyeOffset(view);
        z = view.prevPosZ + (view.posZ - view.prevPosZ) * partial;
        yaw = view.prevRotationYaw + (view.rotationYaw - view.prevRotationYaw) * partial;
        pitch = view.prevRotationPitch + (view.rotationPitch - view.prevRotationPitch) * partial;
        camera = new EntityOtherPlayerMP(mc.theWorld, new GameProfile(UUID.randomUUID(), "freecam"));
        pov = null;
        on = true;
        cursor = !grab;
        lastNs = System.nanoTime();
        mc.renderViewEntity = camera;
        apply();
        if (grab) {
            Mouse.setGrabbed(true);
        }
        SubFrameMod.LOG.info(String.format("[freecam] on at %.1f %.1f %.1f", x, y, z));
        mc.renderGlobal.onStaticEntitiesChanged();
    }

    static void exit() {
        if (!on) {
            return;
        }
        on = false;
        pov = null;
        cursor = false;
        look = false;
        fov = 0;
        aim = -1;
        SubFrameMod.LOG.info("[freecam] off");
        try {
            mc.gameSettings.thirdPersonView = savedView;
            if (mc.thePlayer != null) {
                mc.renderViewEntity = mc.thePlayer;
            }
            Mouse.setGrabbed(false);
            if (mc.renderGlobal != null) {
                mc.renderGlobal.onStaticEntitiesChanged();
            }
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("Could not leave the free camera cleanly: " + t);
        }
        camera = null;
    }

    /** Tab: free the mouse to click the timeline, or take it back to steer. */
    static void toggleCursor() {
        if (!on) {
            return;
        }
        cursor = !cursor;
        Mouse.setGrabbed(!cursor);
    }

    /** Right click: the player under the crosshair becomes the camera; a right click while looking through someone goes back to flying. */
    static void rightClick() {
        if (!on) {
            return;
        }
        if (pov != null) {
            leavePov();
            return;
        }
        EntityLivingBase best = underCrosshair();
        if (best == null) {
            SubFrameMod.LOG.info("[freecam] right click: nobody under the crosshair");
            return;
        }
        pov = best;
        SubFrameMod.LOG.info("[freecam] looking through " + best.getCommandSenderName());
        mc.renderViewEntity = best;
        mc.renderGlobal.onStaticEntitiesChanged();
    }

    /** Whoever is under the crosshair, or null. */
    private static EntityLivingBase underCrosshair() {
        Vec3 from = Vec3.createVectorHelper(x, y, z);
        Vec3 look = lookVector();
        EntityLivingBase best = null;
        double bestDist = 160.0;
        for (Object o : mc.theWorld.loadedEntityList) {
            if (!(o instanceof net.minecraft.entity.EntityLivingBase)) {
                continue;
            }
            EntityLivingBase e = (EntityLivingBase) o;
            AxisAlignedBB box = e.boundingBox.expand(0.3, 0.3, 0.3);
            Vec3 to = from.addVector(look.xCoord * 160.0, look.yCoord * 160.0, look.zCoord * 160.0);
            net.minecraft.util.MovingObjectPosition hit = box.calculateIntercept(from, to);
            if (hit != null) {
                double d = from.distanceTo(hit.hitVec);
                if (d < bestDist) {
                    bestDist = d;
                    best = e;
                }
            } else if (box.isVecInside(from)) {
                best = e;
                bestDist = 0;
            }
        }
        return best;
    }

    private static void leavePov() {
        if (pov != null) {
            float partial = ((dev.subframe.mixin.MinecraftAccessor) mc).subframe$getTimer().renderPartialTicks;
            x = pov.prevPosX + (pov.posX - pov.prevPosX) * partial;
            y = pov.prevPosY + (pov.posY - pov.prevPosY) * partial + eyeOffset(pov);
            z = pov.prevPosZ + (pov.posZ - pov.prevPosZ) * partial;
            yaw = pov.prevRotationYaw + (pov.rotationYaw - pov.prevRotationYaw) * partial;
            pitch = pov.prevRotationPitch + (pov.rotationPitch - pov.prevRotationPitch) * partial;
        }
        pov = null;
        if (camera != null) {
            mc.renderViewEntity = camera;
            apply();
        }
        mc.renderGlobal.onStaticEntitiesChanged();
    }

    private static Vec3 lookVector() {
        float cy = MathHelper.cos(-yaw * 0.017453292F - (float) Math.PI);
        float sy = MathHelper.sin(-yaw * 0.017453292F - (float) Math.PI);
        float cp = -MathHelper.cos(-pitch * 0.017453292F);
        float sp = MathHelper.sin(-pitch * 0.017453292F);
        return Vec3.createVectorHelper(sy * cp, sp, cy * cp);
    }

    /**
     * The view as it is now: {x, y, z, yaw, pitch} of the eye, the free camera's while it flies, else the eyes of
     * whoever is the view (the recorded player, or the player looked through). Null without a world.
     */
    static double[] view() {
        if (on && pov == null && camera != null) {
            return new double[] {x, y, z, yaw, pitch};
        }
        EntityLivingBase e = on && pov != null ? pov : mc.renderViewEntity;
        if (e == null) {
            e = mc.thePlayer;
        }
        if (e == null || mc.theWorld == null) {
            return null;
        }
        float partial = ((dev.subframe.mixin.MinecraftAccessor) mc).subframe$getTimer().renderPartialTicks;
        return new double[] {
                e.prevPosX + (e.posX - e.prevPosX) * partial,
                e.prevPosY + (e.posY - e.prevPosY) * partial + eyeOffset(e),
                e.prevPosZ + (e.posZ - e.prevPosZ) * partial,
                e.prevRotationYaw + (e.rotationYaw - e.prevRotationYaw) * partial,
                e.prevRotationPitch + (e.rotationPitch - e.prevRotationPitch) * partial};
    }

    /**
     * A camera path (or a check) puts the camera here: the eye at (px, py, pz) looking along (pyaw, ppitch). Turns the
     * free camera on first, without taking the mouse, and leaves a player's eyes.
     */
    static void follow(double px, double py, double pz, float pyaw, float ppitch) {
        if (!on) {
            enter(false);
            if (!on) {
                return;
            }
        }
        if (pov != null) {
            pov = null;
            if (camera != null) {
                mc.renderViewEntity = camera;
            }
            mc.renderGlobal.onStaticEntitiesChanged();
        }
        x = px;
        y = py;
        z = pz;
        yaw = pyaw;
        pitch = MathHelper.clamp_float(ppitch, -90.0F, 90.0F);
        apply();
    }

    /** How far the eyes are above an entity's posY: 1.7.10 keeps the local player's posY at eye level and other entities' at the feet. */
    private static double eyeOffset(Entity e) {
        return 1.62F - e.yOffset;
    }

    /** Once per displayed frame: keys and mouse move the camera. */
    static void input() {
        if (!on) {
            return;
        }
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - lastNs) / 1e9);
        double beforeX = x, beforeY = y, beforeZ = z;
        lastNs = now;
        // the recorded world may have been rebuilt (restart): drop a camera that belongs to another world
        if (mc.theWorld == null || mc.thePlayer == null) {
            exit();
            return;
        }
        if (camera != null && camera.worldObj != mc.theWorld) {
            // a seek rebuilt the world: keep flying from the same spot in the new one
            camera = new EntityOtherPlayerMP(mc.theWorld, new GameProfile(UUID.randomUUID(), "freecam"));
            pov = null;
            mc.renderViewEntity = camera;
        }
        if (pov != null && (pov.isDead || pov.worldObj != mc.theWorld)) {
            leavePov();
        }
        GameSettings gs = mc.gameSettings;
        boolean forward = gs.keyBindForward.getIsKeyPressed();
        boolean back = gs.keyBindBack.getIsKeyPressed();
        boolean left = gs.keyBindLeft.getIsKeyPressed();
        boolean right = gs.keyBindRight.getIsKeyPressed();
        boolean up = gs.keyBindJump.getIsKeyPressed();
        boolean down = gs.keyBindSneak.getIsKeyPressed();
        if (pov != null) {
            if (forward || back || left || right || up || down) {
                leavePov();
            } else {
                return;
            }
        }
        if (!cursor || look) {
            int dx = Mouse.getDX();
            int dy = Mouse.getDY();
            float f = gs.mouseSensitivity * 0.6F + 0.2F;
            float f1 = f * f * f * 8.0F;
            yaw += dx * f1 * 0.15F;
            pitch = MathHelper.clamp_float(pitch - dy * f1 * 0.15F, -90.0F, 90.0F);
        } else {
            Mouse.getDX();
            Mouse.getDY();
        }
        int wheel = Mouse.getDWheel();
        if (wheel != 0 && !cursor && (Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL))) {
            float to = MathHelper.clamp_float((fov > 0 ? fov : gs.fovSetting) * (wheel > 0 ? 0.92F : 1.087F), 5.0F, 130.0F);
            // back at the game's own angle: no zoom of its own any more
            fov = Math.abs(to - gs.fovSetting) < 2.0F ? 0 : to;
        } else if (wheel != 0 && !cursor) {
            speed = Math.max(1.0, Math.min(200.0, speed * (wheel > 0 ? 1.25 : 0.8)));
        }
        double v = speed * dt * (gs.keyBindSprint.getIsKeyPressed() ? 3.0 : 1.0);
        Vec3 look = lookVector();
        double rx = -look.zCoord, rz = look.xCoord; // to the right, flat
        double rl = Math.sqrt(rx * rx + rz * rz);
        if (rl > 1e-6) {
            rx /= rl;
            rz /= rl;
        }
        double mx = 0, my = 0, mz = 0;
        if (forward) { mx += look.xCoord; my += look.yCoord; mz += look.zCoord; }
        if (back) { mx -= look.xCoord; my -= look.yCoord; mz -= look.zCoord; }
        if (right) { mx += rx; mz += rz; }
        if (left) { mx -= rx; mz -= rz; }
        if (up) { my += 1; }
        if (down) { my -= 1; }
        x += mx * v;
        y += my * v;
        z += mz * v;
        if ((x != beforeX || y != beforeY || z != beforeZ) && ++moveLogs <= 3) {
            SubFrameMod.LOG.info(String.format("[freecam] moved to %.1f %.1f %.1f", x, y, z));
        }
        apply();
    }

    static float fov() {
        return on && pov == null ? fov : 0;
    }

    static void setFov(float degrees) {
        fov = degrees;
    }

    static void setAim(int entity) {
        aim = entity;
    }

    static int aim() {
        return on && pov == null ? aim : -1;
    }

    /** What the game draws the world with while the free camera has its own view angle; 0: as always. */
    public static float viewAngle() {
        return on && pov == null ? fov : 0;
    }

    /** Middle click: the camera keeps looking at whoever is under the crosshair; again: it is free. */
    static void middleClick() {
        if (!on || pov != null) {
            return;
        }
        if (aim >= 0) {
            aim = -1;
            return;
        }
        Entity e = underCrosshair();
        if (e != null) {
            aim = e.getEntityId();
        }
    }

    /** The turn from (ex, ey, ez) to that entity's head: {yaw, pitch}; null when it is not there. */
    static double[] lookAt(int id, double ex, double ey, double ez, float partial) {
        Entity f = id < 0 || mc.theWorld == null ? null : mc.theWorld.getEntityByID(id);
        if (f == null) {
            return null;
        }
        double dx = f.prevPosX + (f.posX - f.prevPosX) * partial - ex;
        double dy = f.prevPosY + (f.posY - f.prevPosY) * partial + (f instanceof EntityLivingBase ? eyeOffset((EntityLivingBase) f) : 0) - ey;
        double dz = f.prevPosZ + (f.posZ - f.prevPosZ) * partial - ez;
        double flat = Math.sqrt(dx * dx + dz * dz);
        if (flat < 1e-3 && Math.abs(dy) < 1e-3) {
            return null;
        }
        return new double[] {Math.toDegrees(Math.atan2(dz, dx)) - 90.0, -Math.toDegrees(Math.atan2(dy, flat))};
    }

    /** Once per frame before the world is drawn: the look goes to who the camera keeps in view. */
    static void keepAim(float partial) {
        if (!on || pov != null || aim < 0) {
            return;
        }
        double[] look = lookAt(aim, x, y, z, partial);
        if (look != null) {
            yaw = (float) look[0];
            pitch = (float) look[1];
        }
    }

    /** Puts the camera entity at the flying position (called every frame, right before the world is drawn). */
    static void apply() {
        if (!on || camera == null || pov != null) {
            return;
        }
        camera.setPositionAndRotation(x, y - eyeOffset(camera), z, yaw, pitch);
        camera.prevPosX = camera.lastTickPosX = camera.posX;
        camera.prevPosY = camera.lastTickPosY = camera.posY;
        camera.prevPosZ = camera.lastTickPosZ = camera.posZ;
        camera.prevRotationYaw = camera.rotationYaw = yaw;
        camera.prevRotationPitch = camera.rotationPitch = pitch;
        camera.rotationYawHead = camera.prevRotationYawHead = yaw;
        if (mc.renderViewEntity != camera) {
            mc.renderViewEntity = camera;
        }
    }
}
