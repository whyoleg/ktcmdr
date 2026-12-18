# JSON with kotlinx.serialization

A sample that uses a library. A `yaml module` block configures the sample's only module; it becomes the module's
`module.yaml`. This one adds the kotlinx.serialization JSON library:

```yaml module
product: jvm/app

dependencies:
  - $kotlin.serialization.json
```

Serialization also needs its compiler plugin, which is a setting of its own. All `yaml module` blocks a sample sees
are joined, in document order, into one `module.yaml`, so the configuration can be explained one piece at a time:

```yaml module
settings:
  kotlin:
    serialization: enabled
```

Recorded outputs can be in any language: the JSON below is recorded in a `json output` block, so it reads as JSON on
the page.

A class to serialize, shared by both samples:

```kotlin
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Project(val name: String, val language: String, val tags: List<String> = emptyList())
```

## Encoding

```kotlin namespace=encode
fun main() {
    val json = Json { prettyPrint = true }
    println(json.encodeToString(Project("ktcmdr", "Kotlin", listOf("docs", "samples"))))
}
```

```json output
{
    "name": "ktcmdr",
    "language": "Kotlin",
    "tags": [
        "docs",
        "samples"
    ]
}
```

## Decoding

Properties with default values may be missing from the input, and `ignoreUnknownKeys` skips the ones the class
doesn't have:

```kotlin namespace=decode
fun main() {
    val json = Json { ignoreUnknownKeys = true }
    println(json.decodeFromString<Project>("""{"name": "ktcmdr", "language": "Kotlin", "stars": 0}"""))
}
```

```text output
Project(name=ktcmdr, language=Kotlin, tags=[])
```
