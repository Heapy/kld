package sample

expect fun platform(): String
fun greeting(name: String): String = "${platform()} ${name.uppercase()}"
fun total(values: IntArray): Int = values.sum()
