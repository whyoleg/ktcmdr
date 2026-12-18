# Recorded outputs

A sample whose output matches what it recorded:

```kotlin namespace=match
fun main() {
    println("Hello")
    println("trailing spaces don't count   ")
}
```

```text output
Hello
trailing spaces don't count
```

One whose recorded output went stale:

```kotlin namespace=stale
fun main() = println("big: " + 314)
```

```text output
big: 315
```

One that doesn't build: no diff, just the error, at its line in this document:

```kotlin namespace=broken
fun main() = println(undefined)
```

```text output
never
```

One that fails at runtime with matching output:

```kotlin namespace=throws
fun main() {
    println("before")
    kotlin.system.exitProcess(3)
}
```

```text output
before
```

Two app modules, each with its own recorded output:

```yaml namespace=apps module=first
product: jvm/app
```

```kotlin namespace=apps module=first
fun main() = println("first")
```

```yaml namespace=apps module=second
product: jvm/app
```

```kotlin namespace=apps module=second
fun main() = println("second")
```

```text output module=first
first
```

```text output=apps module=second
second
```

Two apps, one fine and one failing twice over (exit code and output):

```yaml namespace=mixed module=ok
product: jvm/app
```

```kotlin namespace=mixed module=ok
fun main() = println("fine")
```

```yaml namespace=mixed module=bad
product: jvm/app
```

```kotlin namespace=mixed module=bad
fun main() {
    println("half")
    kotlin.system.exitProcess(2)
}
```

```text output module=ok
fine
```

```text output module=bad
whole
```
