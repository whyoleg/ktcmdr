A multiplatform library with a platform-specific part:

```yaml module=lib
product:
  type: lib
  platforms: [jvm, macosArm64]
```

```kotlin module=lib
expect fun platform(): String

fun describe() = "running on " + platform()
```

```kotlin module=lib platform=jvm
actual fun platform() = "JVM"
```

```kotlin module=lib platform=macosArm64
actual fun platform() = "macOS"
```

```yaml module=jvm-app
product: jvm/app
dependencies:
  - ../lib
```

```kotlin module=jvm-app
fun main() = println(describe())
```
