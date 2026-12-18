Outputs get rewritten from real runs.

```kotlin namespace=stale
fun main() = println("fresh")
```

```text output
stale
```

1. Inside a list:

   ```kotlin namespace=listed
   fun main() {
       println("one")
       println()
       println("two")
   }
   ```

   ```text output
   ```

A sample without an output block isn't run by `update`:

```kotlin namespace=plain
fun main() = println("not run")
```

Already up to date:

```kotlin namespace=same
fun main() = println("same")
```

```text output
same
```

A sample that doesn't build keeps its block untouched:

```kotlin namespace=broken
fun main() = println(undefined)
```

```text output
untouched
```

A stack trace is recorded as printed:

```kotlin namespace=trace
fun main() {
    Exception("caught").printStackTrace(System.out)
}
```

```text output
```

Two apps whose outputs both change; the second block moves down by the lines the first gains:

```yaml namespace=pair module=first
product: jvm/app
```

```kotlin namespace=pair module=first
fun main() = repeat(3) { println("first $it") }
```

```yaml namespace=pair module=second
product: jvm/app
```

```kotlin namespace=pair module=second
fun main() = println("second, new")
```

```text output module=first
old
```

```text output module=second
second, old
```
