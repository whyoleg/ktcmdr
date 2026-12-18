A library module:

```yaml module=shared
product: jvm/lib
```

```kotlin module=shared
fun greeting(name: String) = "Hello, $name!"
```

And an application using it:

```yaml module=jvm-app
product: jvm/app

dependencies:
  - ../shared
```

```kotlin module=jvm-app
fun main() = println(greeting("modules"))
```
