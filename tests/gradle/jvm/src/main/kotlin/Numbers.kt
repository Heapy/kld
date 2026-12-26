package sample

import java.io.InputStream

data class Point(val x: Int, val y: Int)
data class Key(val text: String)
class Counter(val n: Int = 3)

fun size(s: String) = s.length
fun same(a: Double?, b: Double?) = a == b
fun plusOne(xs: List<Int>) = xs.map { it + 1 }
fun small(n: Int) = n.coerceIn(0, 100)
fun total(xs: IntArray) = xs.sum()
fun average(xs: IntArray) = xs.average()
fun first(xs: List<String>) = xs.firstOrNull()
fun positive(xs: List<Int>) = xs.filter { it > 0 }
fun read(stream: InputStream) = stream.use { it.read() }
fun runTask(task: Runnable) = task.run()
fun sum(n: Int): Int {
    var total = 0
    for (i in 0 until n) total += i
    return total
}
fun parse(s: String, radix: Int): Int? = s.toIntOrNull(radix)
fun compareInts(a: Int, b: Int) = a.compareTo(b)
fun compareLongs(a: Long, b: Long) = a.compareTo(b)
fun descriptorText() = "Lkotlin/Unit;"
