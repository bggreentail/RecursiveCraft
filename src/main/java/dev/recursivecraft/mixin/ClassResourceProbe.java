package dev.recursivecraft.mixin;

/** Finds optional classes without defining them or resolving their super types. */
final class ClassResourceProbe {
    private ClassResourceProbe() { }

    static boolean present(ClassLoader loader, String className) {
        String resource = className.replace('.', '/') + ".class";
        return loader.getResource(resource) != null;
    }
}
