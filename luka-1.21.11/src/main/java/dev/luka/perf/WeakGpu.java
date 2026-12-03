package dev.luka.perf;

import com.mojang.blaze3d.systems.RenderSystem;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Is this a weak (integrated or entry-level) graphics chip? (luka 1.21.11, 2026-12-03; luka's own list.) Used once, for a
 * new player's first-start settings ({@code OptimalPreset}): a weak chip gets a shorter render and simulation distance.
 * The name comes from the game's graphics device (GL_RENDERER on Sodium, the Vulkan device name on VulkanMod); on VulkanMod
 * the Vulkan device type "integrated" counts too. {@code -Dluka.weakGpu=true|false} decides instead (tests).
 */
public final class WeakGpu {
    private WeakGpu() { }

    /** Intel integrated chips (HD, UHD, Iris, the Core Ultra "Arc Graphics" without a model number), not Arc A/B cards. */
    private static final Pattern INTEL = Pattern.compile("intel.*(\\bhd\\b|uhd|iris|gma|\\barc\\b(\\(tm\\))? graphics(?!.*\\b[ab]\\d{3}))");
    /** AMD APUs: "Radeon(TM) Graphics", "Radeon Vega 8 Graphics", "Radeon 780M", R2..R7 graphics. */
    private static final Pattern AMD = Pattern.compile("(radeon(\\(tm\\))? graphics|radeon(\\(tm\\))? vega|vega \\d+ graphics|radeon(\\(tm\\))? \\d{3}m\\b|radeon(\\(tm\\))? r[2-7] graphics|amd r[2-7] )");
    /** Entry NVIDIA: GT 6xx/7xx/1030, MX laptop chips. */
    private static final Pattern NVIDIA = Pattern.compile("(geforce gt \\d{3,4}\\b|geforce mx\\s?\\d{3}|\\bmx\\s?\\d{3}\\b|nvs \\d|geforce \\d{3}m\\b)");
    /** Software renderers and phone/ARM chips. */
    private static final Pattern OTHER = Pattern.compile("(llvmpipe|lavapipe|softpipe|swiftshader|microsoft basic render|gdi generic|adreno|mali|powervr|apple m\\d|videocore)");

    private static Boolean decided;
    public static String reason = "not checked";

    /** Whether the device is weak (decided once). */
    public static boolean weak() {
        if (decided != null) return decided;
        String forced = System.getProperty("luka.weakGpu");
        if (forced != null) {
            reason = "forced by -Dluka.weakGpu=" + forced;
            return decided = Boolean.parseBoolean(forced);
        }
        String name = "";
        try {
            name = RenderSystem.getDevice().getRenderer();
        } catch (Throwable ignored) {
        }
        if (vulkanIntegrated()) {
            reason = "Vulkan integrated GPU (" + name + ")";
            return decided = true;
        }
        boolean w = weakName(name);
        reason = (w ? "weak GPU name: " : "GPU: ") + name;
        return decided = w;
    }

    /** The name rules alone (also used by tests). */
    public static boolean weakName(String renderer) {
        if (renderer == null) return false;
        String n = renderer.toLowerCase(Locale.ROOT);
        return INTEL.matcher(n).find() || AMD.matcher(n).find() || NVIDIA.matcher(n).find() || OTHER.matcher(n).find();
    }

    /** VulkanMod's chosen device has VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU (1); false without VulkanMod. */
    private static boolean vulkanIntegrated() {
        try {
            Class<?> manager = Class.forName("net.vulkanmod.vulkan.device.DeviceManager");
            Object device = manager.getField("device").get(null);
            if (device == null) return false;
            Field properties = device.getClass().getDeclaredField("properties");
            properties.setAccessible(true);
            Object p = properties.get(device);
            Method type = p.getClass().getMethod("deviceType");
            return ((Integer) type.invoke(p)) == 1;
        } catch (Throwable notVulkanMod) {
            return false;
        }
    }
}
