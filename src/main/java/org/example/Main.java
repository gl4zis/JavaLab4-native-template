package org.example;

public class Main {
    interface ExampleLibrary {
        double calculate(int a, double b, float c);

        @NativeName("ascii_length")
        long length(String text);
    }

    interface MathLibrary {
        double sqrt(double x);
    }

    public static void main(String[] args) {
        var example = Native.load(System.getProperty("example.library"), ExampleLibrary.class);
        String libm = System.getProperty("os.name").startsWith("Mac")
                ? "/usr/lib/libSystem.B.dylib" : "libm.so.6";
        var math = Native.load(libm, MathLibrary.class);

        System.out.println("example lib = " + example);
        System.out.println("math lib = " + math);
        System.out.println();

        double result = example.calculate(2, 3.5, 4.0f);
        System.out.println("calculate(2, 3.5, 4.0f) = " + result);
        System.out.println("sqrt(" + result + ") = " + math.sqrt(result));
        System.out.println("length(\"Hello\") = " + example.length("Hello"));
    }
}
