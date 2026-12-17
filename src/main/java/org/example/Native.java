package org.example;

import java.lang.foreign.Arena;
import java.lang.foreign.SymbolLookup;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.HashMap;

public final class Native {
    private Native() {}

    /** Загружает библиотеку по имени или пути и сразу связывает методы интерфейса. */
    public static <T> T load(String library, Class<T> type) {
        if (!type.isInterface()) {
            throw new IllegalArgumentException("Ожидался Java-интерфейс, получен " + type.getTypeName());
        }
        if (library == null || library.isBlank()) {
            throw new IllegalArgumentException("Укажите имя или путь к библиотеке");
        }

        SymbolLookup lookup;
        try {
            // Привязанные адреса удерживают арену, пока функции доступны через прокси.
            lookup = SymbolLookup.libraryLookup(library, Arena.ofAuto());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Не удалось загрузить библиотеку " + library, e);
        }

        var functions = new HashMap<Method, NativeFunction>();
        for (Method method : type.getMethods()) {
            if (Modifier.isAbstract(method.getModifiers()) && !isObjectMethod(method)) {
                functions.put(method, NativeFunction.bind(lookup, library, method));
            }
        }

        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> type.getName() + " [" + library + "]";
                    default -> throw new AssertionError(method);
                };
            }
            if (method.isDefault()) {
                return InvocationHandler.invokeDefault(proxy, method, args);
            }
            return functions.get(method).invoke(args);
        };
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    // Proxy передаёт эти методы от имени Object, даже если интерфейс объявил их повторно.
    private static boolean isObjectMethod(Method method) {
        return switch (method.getName()) {
            case "hashCode", "toString" -> method.getParameterCount() == 0;
            case "equals" -> method.getParameterCount() == 1 && method.getParameterTypes()[0] == Object.class;
            default -> false;
        };
    }
}
