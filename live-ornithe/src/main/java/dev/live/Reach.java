package dev.live;

import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** For code that moved out of its class: calls of a parent's own method and use of protected members, as from inside. */
public final class Reach {
    private Reach() { }

    /** Java asks once for every such place in the code. */
    public static CallSite site(MethodHandles.Lookup from, String name, MethodType type, String kind, Class<?> owner) throws ReflectiveOperationException {
        MethodHandles.Lookup all = Grip.root();
        MethodHandle m;
        switch (kind) {
            case "special": m = all.findSpecial(owner, name, type.dropParameterTypes(0, 1), type.parameterType(0)); break;
            case "virtual": m = all.findVirtual(owner, name, type.dropParameterTypes(0, 1)); break;
            case "static": m = all.findStatic(owner, name, type); break;
            case "get": m = all.findGetter(owner, name, type.returnType()); break;
            case "put": m = all.findSetter(owner, name, type.parameterType(1)); break;
            case "getstatic": m = all.findStaticGetter(owner, name, type.returnType()); break;
            default: m = all.findStaticSetter(owner, name, type.parameterType(0));
        }
        return new ConstantCallSite(m.asType(type));
    }
}
