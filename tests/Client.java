import java.io.*;
import java.util.*;
import sample.*;

public final class Client {
    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
    public static void main(String[] args) throws Exception {
        check(CommonKt.greeting("World").equals("JVM WORLD"));
        check(CommonKt.total(new int[]{3, 5}) == 8);
        check(NumbersKt.compareInts(Integer.MAX_VALUE, Integer.MIN_VALUE) == 1);
        check(NumbersKt.compareLongs(Long.MIN_VALUE, Long.MAX_VALUE) == -1);
        check(NumbersKt.compareInts(1, 1) == 0);
        check(NumbersKt.descriptorText().equals("Lkotlin/Unit;"));
        check(NumbersKt.size("Hi") == 2);
        check(NumbersKt.parse("7fffffff", 16) == Integer.MAX_VALUE);
        check(NumbersKt.parse("-2147483648", 10) == Integer.MIN_VALUE);
        check(NumbersKt.parse("2147483648", 10) == null);
        try { NumbersKt.parse("1", 37); throw new AssertionError(); }
        catch (IllegalArgumentException ex) { check(ex.getMessage().equals("radix 37 was not in valid range 2..36")); }
        check(!NumbersKt.same(Double.NaN, Double.NaN));
        check(NumbersKt.same(+0.0, -0.0));
        check(NumbersKt.same(null, null));
        check(!NumbersKt.same(null, 0.0));
        check(NumbersKt.first(Collections.<String>emptyList()) == null);
        check("yes".equals(NumbersKt.first(Arrays.asList("yes", "no"))));
        check(NumbersKt.plusOne(Arrays.asList(0, -1)).equals(Arrays.asList(1, 0)));
        check(NumbersKt.positive(Arrays.asList(-2, 0, 3)).equals(Arrays.asList(3)));
        check(NumbersKt.small(-1) == 0 && NumbersKt.small(101) == 100);
        check(NumbersKt.sum(100) == 4950);
        check(NumbersKt.total(new int[]{Integer.MAX_VALUE, 1}) == Integer.MIN_VALUE);
        check(Double.isNaN(NumbersKt.average(new int[0])));
        check(NumbersKt.average(new int[]{1, 2}) == 1.5);
        check(new Point(1, 2).equals(new Point(1, 2)));
        check(new Key("x").equals(new Key("x")));
        check(new Counter().getN() == 3);
        check(Counter.class.getDeclaredConstructors().length == 3);
        check(NumbersKt.class.getDeclaredMethods().length >= 10);
        final int[] count = {0};
        NumbersKt.runTask(() -> count[0]++);
        check(count[0] == 1);
        try {
            NumbersKt.size(null);
            throw new AssertionError();
        } catch (NullPointerException expected) {
            check(expected.getMessage().contains("sample.NumbersKt.size"));
            check(expected.getStackTrace()[0].getClassName().equals("sample.NumbersKt"));
            System.out.println(expected.getMessage());
        }
        for (boolean same : new boolean[]{true, false}) {
            final IOException failure = new IOException("read");
            try {
                NumbersKt.read(new InputStream() {
                    public int read() throws IOException { throw failure; }
                    public void close() throws IOException { throw same ? failure : new IOException("close"); }
                });
                throw new AssertionError();
            } catch (Throwable expected) {
                check(expected == failure && expected.getSuppressed().length == (same ? 0 : 1));
            }
        }
        Random random = new Random(7);
        for (int i = 0; i < 500; i++) {
            int n = random.nextInt();
            check(NumbersKt.small(n) == Math.max(0, Math.min(100, n)));
            int[] a = random.ints(i % 41).toArray();
            check(NumbersKt.total(a) == Arrays.stream(a).sum());
            check(Double.compare(NumbersKt.average(a), Arrays.stream(a).average().orElse(Double.NaN)) == 0);
        }
        System.out.println("OK");
    }
}
