import kotlin.math.PI
import kotlin.math.roundToInt

fun area(radius: Double) = PI * radius * radius

fun main() = println("big: " + area(10.0).roundToInt())
