package jp.viewpointsplit.copy;

import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import net.bytebuddy.jar.asm.Opcodes;

// Bootstrap for the invokedynamic calls copy.Rewrite puts where player 2's copy uses a package-private member of a
// class it shares with player 1's copy (ShareSets.SHARED): the two are in different runtime packages, so the plain
// access would throw IllegalAccessError. Each call site binds once to the member itself, then runs as a direct call.
public final class SharedAccess {
    private SharedAccess() {}

    public static CallSite bootstrap(MethodHandles.Lookup caller, String name, MethodType type, int op, String owner) throws Throwable {
        Class<?> c = Class.forName(owner, false, caller.lookupClass().getClassLoader()); // shared: player 1's class
        MethodHandles.Lookup in = MethodHandles.privateLookupIn(c, MethodHandles.lookup());
        MethodHandle h = switch (op) {
            case Opcodes.GETSTATIC -> in.findStaticGetter(c, name, type.returnType());
            case Opcodes.PUTSTATIC -> in.findStaticSetter(c, name, type.parameterType(0));
            case Opcodes.GETFIELD -> in.findGetter(c, name, type.returnType());
            case Opcodes.PUTFIELD -> in.findSetter(c, name, type.parameterType(1));
            case Opcodes.INVOKESTATIC -> in.findStatic(c, name, type);
            default -> in.findVirtual(c, name, type.dropParameterTypes(0, 1));
        };
        return new ConstantCallSite(h.asType(type));
    }

    /**
     * As bootstrap, for a call site whose type names a non-public shared class as Object (the JVM checks access to the
     * classes a call site's type names): the member is looked up by its real type, given as a descriptor, and the
     * handle is adapted to the site's (a reference cast on the way in).
     */
    public static CallSite erased(MethodHandles.Lookup caller, String name, MethodType site, int op, String owner, String real) throws Throwable {
        MethodType type = MethodType.fromMethodDescriptorString(real, caller.lookupClass().getClassLoader());
        return new ConstantCallSite(bootstrap(caller, name, type, op, owner).getTarget().asType(site));
    }

    /**
     * In place of LambdaMetafactory.metafactory for a method reference or lambda whose implementation is a shared
     * class's package-private method (RendererStart's PackModels::report): the metafactory checks access from the
     * calling class and would throw. Same arguments, the implementation passed by name; the object is a
     * MethodHandleProxies proxy of the interface, made once when nothing is captured.
     */
    public static CallSite lambda(MethodHandles.Lookup caller, String name, MethodType factory, MethodType sam, int tag,
                                  String owner, String implName, String implDesc, MethodType instantiated) throws Throwable {
        ClassLoader loader = caller.lookupClass().getClassLoader();
        Class<?> c = Class.forName(owner, false, loader);
        MethodHandles.Lookup in = MethodHandles.privateLookupIn(c, MethodHandles.lookup());
        MethodType implType = MethodType.fromMethodDescriptorString(implDesc, loader);
        MethodHandle impl = tag == Opcodes.H_INVOKESTATIC ? in.findStatic(c, implName, implType) : in.findVirtual(c, implName, implType);
        Class<?> iface = factory.returnType();
        if (factory.parameterCount() == 0) return new ConstantCallSite(MethodHandles.constant(iface, proxy(iface, impl, new Object[0])));
        MethodHandle make = MethodHandles.lookup().findStatic(SharedAccess.class, "proxy",
                MethodType.methodType(Object.class, Class.class, MethodHandle.class, Object[].class));
        make = MethodHandles.insertArguments(make, 0, iface, impl).asCollector(Object[].class, factory.parameterCount());
        return new ConstantCallSite(make.asType(factory));
    }

    private static Object proxy(Class<?> iface, MethodHandle impl, Object[] captured) {
        MethodHandle bound = captured.length == 0 ? impl : MethodHandles.insertArguments(impl, 0, captured);
        return java.lang.invoke.MethodHandleProxies.asInterfaceInstance(iface, bound);
    }
}
