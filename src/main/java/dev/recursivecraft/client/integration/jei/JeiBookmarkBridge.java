package dev.recursivecraft.client.integration.jei;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.world.item.ItemStack;

/** Adds saved terminal targets to JEI's native bookmark list. */
public final class JeiBookmarkBridge {
    private static volatile IJeiRuntime runtime;
    static IJeiRuntime runtime(){return runtime;}

    public static ItemStack bookmarkUnderMouse() {
        var current=runtime;
        return current==null ? ItemStack.EMPTY : current.getBookmarkOverlay().getItemStackUnderMouse();
    }

    private JeiBookmarkBridge() {
    }

    static void setRuntime(IJeiRuntime next) {
        runtime = next;
    }

    public static java.util.Optional<ITypedIngredient<?>> typed(Object value) {
        var current = runtime;
        if (current == null || value == null) return java.util.Optional.empty();
        try { return current.getIngredientManager().createTypedIngredient(value).map(v -> (ITypedIngredient<?>) v); }
        catch (RuntimeException | LinkageError error) { return java.util.Optional.empty(); }
    }
    public static java.util.Optional<ITypedIngredient<?>> visibleTyped(Object value){
        return typed(value).filter(t->runtime!=null&&runtime.getJeiHelpers().getIngredientVisibility().isIngredientVisible(t));
    }
    public static <T> mezz.jei.api.ingredients.IIngredientHelper<T> searchHelper(mezz.jei.api.ingredients.IIngredientType<T> type){
        var current=runtime;return current==null?null:current.getIngredientManager().getIngredientHelper(type);
    }

    /** Use the registered renderer, including mod-specific fluid/chemical display rules. */
    public static boolean render(net.minecraft.client.gui.GuiGraphics graphics, Object value, int x, int y) {
        var current = runtime;
        if (current == null || value == null) return false;
        var ingredient = typed(value).orElse(null);
        if (ingredient == null) return false;
        graphics.pose().pushPose();
        try {
            var renderer = current.getIngredientManager().getIngredientRenderer(value);
            graphics.pose().translate(x, y, 0);
            graphics.pose().scale(16f / Math.max(1, renderer.getWidth()), 16f / Math.max(1, renderer.getHeight()), 1);
            renderer.render(graphics, value);
            return true;
        } catch (RuntimeException | LinkageError error) { return false; }
        finally { graphics.pose().popPose(); graphics.setColor(1,1,1,1); }
    }

    /** Adds a terminal-saved target to JEI's native bookmark list. */
    public static boolean addBookmark(Object value) {
        IJeiRuntime current = runtime;
        if (current == null || value == null) return false;
        try {
            ITypedIngredient<?> typed = current.getIngredientManager()
                    .createTypedIngredient(value).orElse(null);
            if (typed == null) return false;
            Object bookmarkList = bookmarkList(current);
            Field factoryField = findField(bookmarkList.getClass(), "bookmarkFactory");
            Object bookmarkFactory = factoryField.get(bookmarkList);
            Method create = findCompatibleMethod(
                    bookmarkFactory.getClass(), "create", typed.getClass(), ITypedIngredient.class);
            Object bookmark = create.invoke(bookmarkFactory, typed);
            Method add = findCompatibleMethod(
                    bookmarkList.getClass(), "add", bookmark.getClass(), bookmark.getClass().getInterfaces());
            boolean changed = Boolean.TRUE.equals(add.invoke(bookmarkList, bookmark));
            return changed;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Native JEI bookmark mutation is internal. A JEI update must not break
            // terminal-side saved plans if the internal signature changes.
            return false;
        }
    }

    /** Ensures one native bookmark exists, treating an existing identical entry as success. */
    public static boolean ensureBookmark(Object value) {
        IJeiRuntime current = runtime;
        if (current == null || value == null) return false;
        try {
            ITypedIngredient<?> typed = current.getIngredientManager()
                    .createTypedIngredient(value).orElse(null);
            if (typed == null) return false;
            Object bookmarkList = bookmarkList(current);
            Field factoryField = findField(bookmarkList.getClass(), "bookmarkFactory");
            Object bookmarkFactory = factoryField.get(bookmarkList);
            Method create = findCompatibleMethod(
                    bookmarkFactory.getClass(), "create", typed.getClass(), ITypedIngredient.class);
            Object bookmark = create.invoke(bookmarkFactory, typed);
            Method contains = findCompatibleMethod(
                    bookmarkList.getClass(), "contains", bookmark.getClass(), bookmark.getClass().getInterfaces());
            if (Boolean.TRUE.equals(contains.invoke(bookmarkList, bookmark))) return true;
            Method add = findCompatibleMethod(
                    bookmarkList.getClass(), "add", bookmark.getClass(), bookmark.getClass().getInterfaces());
            return Boolean.TRUE.equals(add.invoke(bookmarkList, bookmark));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    /** Returns whether the identical native JEI bookmark is still present. */
    public static boolean removeBookmark(Object value) {
        IJeiRuntime current = runtime;
        if (current == null || value == null) return false;
        try {
            var typed = current.getIngredientManager().createTypedIngredient(value).orElse(null);
            if (typed == null) return false;
            Object list = bookmarkList(current);
            Object factory = findField(list.getClass(), "bookmarkFactory").get(list);
            Object bookmark = findCompatibleMethod(factory.getClass(), "create", typed.getClass(), ITypedIngredient.class)
                .invoke(factory, typed);
            return Boolean.TRUE.equals(findCompatibleMethod(list.getClass(), "remove", bookmark.getClass(),
                bookmark.getClass().getInterfaces()).invoke(list, bookmark));
        } catch (ReflectiveOperationException | RuntimeException ignored) { return false; }
    }

    /** Returns whether the identical native JEI bookmark is still present. */
    public static boolean containsBookmark(Object value) {
        IJeiRuntime current = runtime;
        if (current == null || value == null) return false;
        try {
            ITypedIngredient<?> typed = current.getIngredientManager()
                    .createTypedIngredient(value).orElse(null);
            if (typed == null) return false;
            Object bookmarkList = bookmarkList(current);
            Field factoryField = findField(bookmarkList.getClass(), "bookmarkFactory");
            Object bookmarkFactory = factoryField.get(bookmarkList);
            Method create = findCompatibleMethod(
                    bookmarkFactory.getClass(), "create", typed.getClass(), ITypedIngredient.class);
            Object bookmark = create.invoke(bookmarkFactory, typed);
            Method contains = findCompatibleMethod(
                    bookmarkList.getClass(), "contains", bookmark.getClass(), bookmark.getClass().getInterfaces());
            return Boolean.TRUE.equals(contains.invoke(bookmarkList, bookmark));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    /** Opens JEI with recipes that produce the hovered stack. */
    public static boolean showRecipes(ItemStack stack) {
        return show(stack, RecipeIngredientRole.OUTPUT);
    }

    /** Opens JEI with recipes that consume the hovered stack. */
    public static boolean showUses(ItemStack stack) {
        return show(stack, RecipeIngredientRole.INPUT);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static boolean show(ItemStack stack, RecipeIngredientRole role) {
        IJeiRuntime current = runtime;
        if (current == null || stack == null || stack.isEmpty()) return false;
        try {
            ITypedIngredient typed = current.getIngredientManager()
                    .createTypedIngredient(stack.copyWithCount(1)).orElse(null);
            if (typed == null) return false;
            var focus = current.getJeiHelpers().getFocusFactory().createFocus(role, typed);
            current.getRecipesGui().show(focus);
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static Object bookmarkList(IJeiRuntime current) throws ReflectiveOperationException {
        Object overlay = current.getBookmarkOverlay();
        Field listField = findField(overlay.getClass(), "bookmarkList");
        return listField.get(overlay);
    }

    private static Method findCompatibleMethod(Class<?> owner, String name, Class<?> argument)
            throws NoSuchMethodException {
        return findCompatibleMethod(owner, name, argument, argument.getInterfaces());
    }

    private static Method findCompatibleMethod(
            Class<?> owner, String name, Class<?> argument, Class<?>... alternatives)
            throws NoSuchMethodException {
        for (Method method : owner.getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == 1
                    && compatible(method.getParameterTypes()[0], argument, alternatives)) {
                method.setAccessible(true);
                return method;
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static boolean compatible(Class<?> parameter, Class<?> argument, Class<?>... alternatives) {
        if (parameter.isAssignableFrom(argument)) return true;
        for (Class<?> alternative : alternatives) {
            if (parameter.isAssignableFrom(alternative)) return true;
        }
        return false;
    }

    private static Field findField(Class<?> owner, String name) throws NoSuchFieldException {
        Class<?> current = owner;
        while (current != null) {
            try {
                Field field = current.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }
}
