# Two modules

A sample can be more than one module: here, a small library and an app that uses it. A `yaml` block with a
`module=` marker defines a module (it becomes that module's `module.yaml`), and each Kotlin block names the module it
belongs to. With two modules, the sample's project gets a `project.yaml` listing them.

The library:

```yaml module=greetings
product: jvm/lib
```

```kotlin module=greetings
/** A greeting for [name] in one of a few [language]s; English when the language is unknown. */
fun greet(name: String, language: String = "en"): String {
    val hello = mapOf("en" to "Hello", "nl" to "Hallo", "es" to "Hola", "uk" to "Привіт")
    return "${hello[language] ?: hello.getValue("en")}, $name!"
}
```

The app depends on it by path, like any multi-module Kotlin project:

```yaml module=app
product: jvm/app

dependencies:
  - ../greetings
```

```kotlin namespace=greet module=app
fun main() {
    for (language in listOf("en", "nl", "es", "uk", "fr")) println(greet("Kotlin", language))
}
```

```text output
Hello, Kotlin!
Hallo, Kotlin!
Hola, Kotlin!
Привіт, Kotlin!
Hello, Kotlin!
```

`./ktcmdr show greet` prints the whole project: `project.yaml`, `greetings/module.yaml`,
`app/module.yaml`, `greetings/src/greetings.kt` and `app/src/main.kt`.
