package org.example;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static java.lang.foreign.ValueLayout.*;

record NativeFunction(MethodHandle handle, List<Integer> stringParameters) {
    private static final Map<Class<?>, ValueLayout> NUMBERS = Map.of(
            int.class, JAVA_INT,
            long.class, JAVA_LONG,
            float.class, JAVA_FLOAT,
            double.class, JAVA_DOUBLE
    );

    static NativeFunction bind(SymbolLookup lookup, String library, Method method) {
        Class<?>[] types = method.getParameterTypes();
        var parameters = new MemoryLayout[types.length];
        var strings = new ArrayList<Integer>();
        for (int i = 0; i < types.length; i++) {
            if (types[i] == String.class) {
                parameters[i] = ADDRESS;
                strings.add(i);
            } else {
                parameters[i] = numericLayout(types[i], method);
            }
        }

        Class<?> result = method.getReturnType();
        var descriptor = result == void.class
                ? FunctionDescriptor.ofVoid(parameters)
                : FunctionDescriptor.of(numericLayout(result, method), parameters);

        NativeName annotation = method.getAnnotation(NativeName.class);
        String name = annotation == null ? method.getName() : annotation.value();
        var address = lookup.find(name).orElseThrow(() -> new IllegalArgumentException(
                "Функция '" + name + "' не найдена в " + library + " для метода " + method));
        var handle = Linker.nativeLinker().downcallHandle(address, descriptor);
        return new NativeFunction(handle, List.copyOf(strings));
    }

    private static ValueLayout numericLayout(Class<?> type, Method method) {
        ValueLayout layout = NUMBERS.get(type);
        if (layout == null) {
            throw new IllegalArgumentException("Неподдерживаемый тип " + type.getTypeName()
                    + " в методе " + method);
        }
        return layout;
    }

    Object invoke(Object[] args) throws Throwable {
        if (stringParameters.isEmpty()) {
            return handle.invokeWithArguments(args);
        }

        // Указатели на строки действительны только до возврата из C.
        try (var arena = Arena.ofConfined()) {
            for (int index : stringParameters) {
                String text = (String) args[index];
                if (text == null || text.chars().anyMatch(c -> c == 0 || c > 127)) {
                    throw new IllegalArgumentException("Аргумент " + (index + 1)
                            + " должен быть строкой ASCII без нулевых символов");
                }
                args[index] = arena.allocateFrom(text);
            }
            return handle.invokeWithArguments(args);
        }
    }
}
