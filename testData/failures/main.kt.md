Samples fail independently.

```kotlin namespace=broken
fun main() = println(undefined)
```

```kotlin namespace=throws
fun main() {
    println("before")
    error("boom")
}
```

```kotlin namespace=fine
fun main() = println("still runs")
```
