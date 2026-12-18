# An introduction to ktcmdr

This page is ordinary Markdown, and every Kotlin block on it is real code: ktcmdr turns the blocks into small Kotlin
projects, builds them and runs them. Try it from the repository root:

```bash
./ktcmdr list samples/intro.kt.md
./ktcmdr run boiling
./ktcmdr check samples/intro.kt.md
```

Blocks in other languages, like the `bash` one above, are just prose.

## Shared code

A Kotlin block without a namespace is shared by every sample in the document:

```kotlin
fun fahrenheit(celsius: Double) = celsius * 9 / 5 + 32
```

## A sample and its output

`namespace=boiling` starts a sample named `boiling`. The `text output` block right after it records what it prints:
`check` fails when the two no longer match, and `update` rewrites the block from a real run.

```kotlin namespace=boiling
fun main() = println("Water boils at ${fahrenheit(100.0)} °F")
```

```text output
Water boils at 212.0 °F
```

## Samples that share a helper

Namespaces nest. Code in `table` is shared by `table.cold` and `table.warm`, the two samples below it. Imports can start
any block; ktcmdr moves them to the top of the file.

```kotlin namespace=table
import kotlin.math.roundToInt

fun printTable(temperatures: List<Int>) {
    for (celsius in temperatures) {
        println("${celsius.toString().padStart(3)} °C = ${fahrenheit(celsius.toDouble()).roundToInt().toString().padStart(3)} °F")
    }
}
```

```kotlin namespace=table.cold
fun main() = printTable(listOf(-40, -10, 0))
```

```text output
-40 °C = -40 °F
-10 °C =  14 °F
  0 °C =  32 °F
```

```kotlin namespace=table.warm
fun main() = printTable(listOf(20, 30, 37))
```

```text output
 20 °C =  68 °F
 30 °C =  86 °F
 37 °C =  99 °F
```

## Looking inside

Each sample is a complete project. `show` prints one, with every line pointing back to this page, and `export` writes
it out as a project you can open and build on:

```bash
./ktcmdr show table.cold               # one sample
./ktcmdr show samples/intro.kt.md      # every sample on this page
./ktcmdr export table.cold my-project
```

## Next

- [Two modules](modules.kt.md): a library and an app in one sample.
- [JSON with kotlinx.serialization](serialization.kt.md): a dependency, and output recorded as JSON.
- [The calculator](calculator.kt.md): a bigger tutorial that is also a project template.
