package org.example;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class NativeTest {
    private static final String EXAMPLE = System.getProperty("example.library");
    private static final boolean MAC = System.getProperty("os.name").startsWith("Mac");
    private static final String LIBC = MAC ? "/usr/lib/libSystem.B.dylib" : "libc.so.6";
    private static final String LIBM = MAC ? "/usr/lib/libSystem.B.dylib" : "libm.so.6";

    interface ExampleLibrary {
        double calculate(int a, double b, float c);
        long identity64(long value);
        float half(float value);

        @NativeName("store_value")
        void store(int value);

        @NativeName("read_value")
        int read();

        @NativeName("ascii_length")
        long length(String text);
    }

    interface StandardLibrary {
        @NativeName("abs")
        int absoluteValue(int value);
        int getpid();
        int strcmp(String left, String right);
    }

    interface MathLibrary {
        double sqrt(double x);
        double pow(double x, double y);
    }

    @Test
    void callsMultipleLibrariesRepeatedly() {
        var example = Native.load(EXAMPLE, ExampleLibrary.class);
        var math = Native.load(LIBM, MathLibrary.class);
        var libc = Native.load(LIBC, StandardLibrary.class);

        assertEquals(16.0, example.calculate(2, 3.5, 4.0f));
        assertEquals(4.0, math.sqrt(16));
        assertEquals(42, libc.absoluteValue(-42));
        assertEquals(-1.0, example.calculate(2, -1.5, 2.0f));
        assertEquals(1024.0, math.pow(2, 10));
        assertEquals(ProcessHandle.current().pid(), libc.getpid());
        assertEquals(9.0, math.sqrt(81));
    }

    @Test
    void preserves64BitIntegersAndFloats() {
        var example = Native.load(EXAMPLE, ExampleLibrary.class);
        assertEquals(5_000_000_000L, example.identity64(5_000_000_000L));
        assertEquals(Long.MIN_VALUE, example.identity64(Long.MIN_VALUE));
        assertEquals(-1.25f, example.half(-2.5f));
    }

    @Test
    void callsVoidAndZeroArgumentFunctions() {
        var example = Native.load(EXAMPLE, ExampleLibrary.class);
        example.store(123);
        assertEquals(123, example.read());
        example.store(-45);
        assertEquals(-45, example.read());
    }

    @Test
    void passesNullTerminatedAsciiStrings() {
        var example = Native.load(EXAMPLE, ExampleLibrary.class);
        assertEquals(5L, example.length("Hello"));
        assertEquals(0L, example.length(""));
        assertEquals(3L, example.length("A\n\u007f"));
    }

    @Test
    void rejectsInvalidStringsBeforeCallingC() {
        var example = Native.load(EXAMPLE, ExampleLibrary.class);
        assertThrows(IllegalArgumentException.class, () -> example.length("a\0b"));
        assertThrows(IllegalArgumentException.class, () -> example.length("Привет"));
        assertThrows(IllegalArgumentException.class, () -> example.length(null));
    }

    @Test
    void convertsEachStringArgument() {
        var libc = Native.load(LIBC, StandardLibrary.class);
        assertEquals(0, libc.strcmp("abc", "abc"));
        assertTrue(libc.strcmp("ab", "abc") < 0);
        assertThrows(IllegalArgumentException.class, () -> libc.strcmp("a", "b\0c"));
    }

    @Test
    void canUseProxyFromAnotherThread() {
        var example = Native.load(EXAMPLE, ExampleLibrary.class);
        assertEquals(3L, CompletableFuture.supplyAsync(() -> example.length("abc")).join());
    }

    @Test
    void handlesInheritedMethodsAndKeepsJavaMethodsLocal() {
        interface ExtendedMath extends MathLibrary {
            @Override
            String toString();

            default double fourthRoot(double value) {
                return sqrt(sqrt(value));
            }
        }
        var math = Native.load(LIBM, ExtendedMath.class);
        assertEquals(2.0, math.fourthRoot(16));
        assertEquals(math, math);
        assertNotEquals(math, Native.load(LIBM, ExtendedMath.class));
        assertEquals(System.identityHashCode(math), math.hashCode());
        assertTrue(math.toString().contains(LIBM));
    }

    @Test
    void distinguishesOverloadsBySignature() {
        interface Overloads {
            @NativeName("identity64")
            long convert(long value);

            @NativeName("half")
            float convert(float value);
        }
        var example = Native.load(EXAMPLE, Overloads.class);
        assertEquals(8L, example.convert(8L));
        assertEquals(4f, example.convert(8f));
    }

    @Test
    void reportsMissingLibrary() {
        String missing = EXAMPLE + ".missing";
        var error = assertThrows(IllegalArgumentException.class,
                () -> Native.load(missing, ExampleLibrary.class));
        assertTrue(error.getMessage().contains(missing));
    }

    @Test
    void reportsMissingSymbolAtLoadTime() {
        interface MissingFunction {
            @NativeName("missing_function")
            int read();
        }
        var error = assertThrows(IllegalArgumentException.class,
                () -> Native.load(EXAMPLE, MissingFunction.class));
        assertTrue(error.getMessage().contains("missing_function"));
        assertTrue(error.getMessage().contains(EXAMPLE));
        assertTrue(error.getMessage().contains("read"));
    }

    @Test
    void rejectsUnsupportedParameterType() {
        interface InvalidParameter {
            void store_value(boolean value);
        }
        var error = assertThrows(IllegalArgumentException.class,
                () -> Native.load(EXAMPLE, InvalidParameter.class));
        assertTrue(error.getMessage().contains("boolean"));
        assertTrue(error.getMessage().contains("store_value"));
    }

    @Test
    void rejectsStringReturnType() {
        interface InvalidReturn {
            String read_value();
        }
        var error = assertThrows(IllegalArgumentException.class,
                () -> Native.load(EXAMPLE, InvalidReturn.class));
        assertTrue(error.getMessage().contains("String"));
        assertTrue(error.getMessage().contains("read_value"));
    }

    @Test
    void rejectsClassInsteadOfInterface() {
        assertThrows(IllegalArgumentException.class, () -> Native.load(EXAMPLE, String.class));
    }
}
