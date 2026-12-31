package dev.live;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.loader.impl.launch.FabricLauncher;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;

/** What the second Mixin sees as the game: the running one, with the files of the new build in front and no class loaded yet. */
public final class Front {
    static Map<String, byte[]> files = new HashMap<>();
    static ClassLoader loader;
    private static Map<String, Object> properties = new HashMap<>();

    private Front() { }

    static void reset(ClassLoader to, Map<String, byte[]> with) {
        loader = to;
        files = with;
        properties = new HashMap<>();
    }

    public static Map<String, Object> properties() {
        return properties;
    }

    public static FabricLauncher launcher() {
        FabricLauncher real = FabricLauncherBase.getLauncher();
        return (FabricLauncher) Proxy.newProxyInstance(Front.class.getClassLoader(), new Class<?>[] {FabricLauncher.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getTargetClassLoader": return loader;
                case "isClassLoaded": return false;
                case "getClassByteArray": {
                    byte[] own = files.get(((String) args[0]).replace('.', '/') + ".class");
                    if (own != null) return own;
                    break;
                }
                case "getResourceAsStream": {
                    byte[] own = files.get((String) args[0]);
                    if (own != null) return new ByteArrayInputStream(own);
                    return (InputStream) FabricLauncherBase.getLauncher().getResourceAsStream((String) args[0]);
                }
                default:
            }
            try {
                return method.invoke(real, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }
}
