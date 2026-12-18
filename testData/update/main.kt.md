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
