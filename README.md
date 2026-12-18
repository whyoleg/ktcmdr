<picture><img src="docs/images/banner.svg" alt="ktcmdr: executable Kotlin samples in Markdown"></picture>

# ktcmdr

Executable samples in Markdown. A `*.kt.md` file reads like any documentation page, and every Kotlin block in it is
real code: ktcmdr turns the blocks into small Kotlin projects, builds and runs them with the Kotlin toolchain, and
checks their output against the output recorded on the page. Write the docs once, check them locally or on CI, and
hand them to people and agents, whole or one sample at a time.

## Try it

You need the Kotlin toolchain's `kotlin` command on your `PATH`. Then, from the root of this repository:

```bash
./ktcmdr list           # every sample in the repository
./ktcmdr run boiling    # run one of them
./ktcmdr check -q       # run them all and compare with the recorded outputs
```

`run` shows the sample's code and what it printed, each pointing back to where it is on the page:

```text
╭─ boiling · samples/intro.kt.md:28
├─ src/main.kt
│ ┄ samples/intro.kt.md:19
│ 19  fun fahrenheit(celsius: Double) = celsius * 9 / 5 + 32
│
│ ┄ samples/intro.kt.md:28
│ 28  fun main() = println("Water boils at ${fahrenheit(100.0)} °F")
├─ output · samples/intro.kt.md:32
│ Water boils at 212.0 °F
╰─ ✓ 1.5s
1 passed · 1.5s
```

Every `path:line` is clickable in IDE terminals and most others.

A sample is also a starting point. `export` writes one out as a standalone Kotlin project: the code from the page,
its `module.yaml`, and the toolchain's wrapper scripts, pinned to your toolchain's version, so it builds anywhere:

```bash
./ktcmdr export table.cold my-project
cd my-project && ./kotlin run
```

```text
my-project/
  kotlin, kotlin.bat   the toolchain's wrapper scripts
  module.yaml          product: jvm/app
  src/main.kt          fahrenheit, printTable and main, collected from samples/intro.kt.md
```

```text
-40 °C = -40 °F
-10 °C =  14 °F
  0 °C =  32 °F
```

## Samples

| Document | What it shows | Try |
|---|---|---|
| [`intro.kt.md`](samples/intro.kt.md) | The format on one short page: shared code, samples, namespaces, recorded output. Start here. | `./ktcmdr run table` |
| [`modules.kt.md`](samples/modules.kt.md) | A library module and an app in one sample. | `./ktcmdr run greet` |
| [`serialization.kt.md`](samples/serialization.kt.md) | A library dependency, configuration split over two yaml blocks, and output recorded as JSON. | `./ktcmdr run encode` |
| [`calculator.kt.md`](samples/calculator.kt.md) | A tutorial that builds an expression calculator; it's also a project template (`export`). | `./ktcmdr run evaluate` |
| [`channels.kt.md`](samples/channels.kt.md) | The kotlinx.coroutines channels guide. | `./ktcmdr run ticker` |
| [`serialization-cbor.kt.md`](samples/serialization-cbor.kt.md) | The kotlinx.serialization CBOR guide. | `./ktcmdr run cborArray` |

The last two are real documentation pages converted to `.kt.md`; the originals sit next to them
([`channels.md`](samples/channels.md), [`serialization-cbor.md`](samples/serialization-cbor.md)), so you can see what
the conversion changed with `diff samples/channels.md samples/channels.kt.md`. Samples that use published libraries
need network access the first time.

## The format

Fenced code blocks, configured by words after the language:

| Block | Meaning |
|---|---|
| ` ```kotlin ` | Code shared by every sample in the document. |
| ` ```kotlin namespace=a.b ` | Code of sample `a.b`, also shared by samples below it (`a.b.c`). |
| ` ```yaml module ` | Configures the sample's module: it becomes its `module.yaml`. |
| ` ```yaml module=lib ` | Defines module `lib`; with two or more modules, the sample is a multi-module project. |
| ` ```kotlin module=lib ` | Code of module `lib` (needed only when a sample has several modules). |
| ` ```kotlin platform=jvm ` | Platform-specific code of a multiplatform library module (apps have one platform). |
| ` ```text output ` | The recorded output of the sample right before it; any language works (` ```json output `). `output=a.b` names the sample, `module=` the app. |

- A bare `module` means `module=app`. A sample with no `yaml module` block is one JVM app module.
- Blocks a sample sees for the same file are joined in document order: Kotlin blocks into one source file per module
  and platform (imports at the start of a block move to the top), yaml blocks into the module's `module.yaml`. So a
  module's configuration can be split over several blocks, each explained on its own, as in
  [`serialization.kt.md`](samples/serialization.kt.md); a namespace can also add configuration for its samples only.
- Any other block (` ```bash `, a `yaml` block without `module`, …) is prose.

## Commands

| Command | What it does |
|---|---|
| `ktcmdr list [path…] [sample…]` | Lists samples, with their locations and recorded outputs. |
| `ktcmdr run [path…] [sample…]` | Builds and runs samples. |
| `ktcmdr check [path…] [sample…]` | Runs samples; fails when one doesn't build, exits with an error, or prints something other than its recorded output. |
| `ktcmdr update [path…] [sample…]` | Rewrites recorded outputs from real runs. |
| `ktcmdr show [path…] [sample…]` | Prints every file of samples' projects. |
| `ktcmdr export [path…] [sample…] <dir>` | Writes one sample as a standalone project, with the toolchain's wrapper scripts; the paths and samples must select exactly one. |

- Every command takes the same paths and samples. Paths are `.kt.md` files or directories to search; the default is the current directory. A `.ktcmdrignore` file
  (one path or name per line, `*` wildcards, like a small `.gitignore`) keeps files and directories out of the search; this
  repository's keeps out `testData/`, the tool's own test cases. Paths named on the command line are always used.
- A sample selector matches the sample and every sample under it: `table` runs `table.cold` and `table.warm`.
- `run`, `check` and `update` take `-q` for a compact view (the same frames without the code, one line per build error), and `--jobs=N` for how many samples run at
  once (default: CPU cores / 2).

## Working on ktcmdr

ktcmdr is itself a Kotlin toolchain project. `./kotlin` is the toolchain's wrapper script, pinned to the version the
project uses; it downloads that version on first use. `./kotlin test` runs ktcmdr's tests (the cases in `testData/`),
and CI ([`.github/workflows/check.yml`](.github/workflows/check.yml)) runs them and `./ktcmdr check` on every push
and pull request.
