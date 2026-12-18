# Module config across namespaces

Every sample sees this module definition:

```yaml module
product: jvm/app
```

A yaml block without a `module` marker is just prose:

```yaml
on: push
```

`release17` adds settings of its own; they are joined into the same `module.yaml`:

```yaml namespace=release17 module
settings:
  jvm:
    release: 17
```

```kotlin namespace=release17
fun main() = println("built for 17")
```

`bogus` adds a setting the toolchain doesn't know; the error points here:

```yaml namespace=bogus module
settings:
  bogus: 1
```

```kotlin namespace=bogus
fun main() = println("never runs")
```

`conflict` sets `product` again; the toolchain's error names both places:

```yaml namespace=conflict module
product: jvm/lib
```

```kotlin namespace=conflict
fun main() = println("never runs")
```

An empty yaml block adds nothing:

```yaml namespace=empty module
```

```kotlin namespace=empty
fun main() = println("still an app")
```
