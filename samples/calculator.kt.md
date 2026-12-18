---
title: A tiny expression calculator
---

# A tiny expression calculator

This page builds a small calculator library, step by step: it turns text like `2 * (3 + x)` into tokens, the tokens
into a tree, and the tree into a number or back into text. Everything on the page is real code: the blocks below
*are* the project, and the samples at the end run against it.

New to ktcmdr? [The introduction](intro.kt.md) is shorter and explains the format; this page puts it to work.
To check every sample on this page, or to start your own project from it:

```bash
./ktcmdr list samples/calculator.kt.md
./ktcmdr check samples/calculator.kt.md
./ktcmdr export evaluate.basic my-calc
```

The project has two modules:

- `calc`, the library, and
- `app`, an application that uses it (each sample at the end is one version of its `main`).

```yaml module=calc
product: jvm/lib
```

```yaml module=app
product: jvm/app

dependencies:
  - ../calc
```

## Errors

Everything that can go wrong with an expression is reported with one exception type, so callers have a single thing
to catch:

```kotlin module=calc
/** A problem with an expression: bad syntax, an unknown name, a division by zero. */
class CalcError(message: String) : Exception(message)
```

## Step 1: tokens

The tokenizer reads the text once, left to right, and produces numbers, names and single-character symbols.
Whitespace only separates tokens; anything it doesn't recognise is an error that says where it is.

```kotlin module=calc
/** A piece of an expression. */
sealed interface Token {
    data class Num(val value: Double) : Token
    data class Name(val text: String) : Token
    data class Symbol(val char: Char) : Token
}

fun tokenize(input: String): List<Token> {
    val tokens = mutableListOf<Token>()
    var i = 0
    while (i < input.length) {
        val c = input[i]
        when {
            c.isWhitespace() -> i++
            c.isDigit() || c == '.' -> {
                val start = i
                while (i < input.length && (input[i].isDigit() || input[i] == '.')) i++
                val text = input.substring(start, i)
                tokens += Token.Num(text.toDoubleOrNull() ?: throw CalcError("bad number '$text' at ${start + 1}"))
            }
            c.isLetter() -> {
                val start = i
                while (i < input.length && input[i].isLetterOrDigit()) i++
                tokens += Token.Name(input.substring(start, i))
            }
            c in "+-*/^()" -> {
                tokens += Token.Symbol(c)
                i++
            }
            else -> throw CalcError("unexpected '$c' at ${i + 1}")
        }
    }
    return tokens
}
```

## Step 2: a tree

Expressions become a tree of five kinds of nodes. Numbers and variables are leaves; negation, binary operators and
function calls have children.

```kotlin module=calc
/** An expression tree. */
sealed interface Expr {
    data class Num(val value: Double) : Expr
    data class Var(val name: String) : Expr
    data class Neg(val operand: Expr) : Expr
    data class Binary(val op: Char, val left: Expr, val right: Expr) : Expr
    data class Call(val function: String, val argument: Expr) : Expr
}
```

The parser is a *recursive descent* parser: one function per precedence level, each calling the next tighter one.
From loosest to tightest:

| Level      | Grammar                                                       | Note                                   |
|------------|---------------------------------------------------------------|----------------------------------------|
| expression | `term (("+" \| "-") term)*`                                   | left-associative                       |
| term       | `unary (("*" \| "/") unary)*`                                 | left-associative                       |
| unary      | `"-" unary \| power`                                          | so `-2^2` is `-(2^2)`                  |
| power      | `primary ("^" unary)?`                                        | right-associative: `2^3^2` = `2^(3^2)` |
| primary    | number, name, `name "(" expression ")"`, `"(" expression ")"` |                                        |

```kotlin module=calc
fun parse(input: String): Expr {
    val parser = Parser(tokenize(input))
    val expr = parser.expression()
    parser.expectEnd()
    return expr
}

private class Parser(private val tokens: List<Token>) {
    private var pos = 0

    private fun accept(char: Char): Boolean {
        val token = tokens.getOrNull(pos)
        if (token is Token.Symbol && token.char == char) {
            pos++
            return true
        }
        return false
    }

    private fun expect(char: Char) {
        if (!accept(char)) throw CalcError("expected '$char' ${where()}")
    }

    fun expectEnd() {
        if (pos < tokens.size) throw CalcError("unexpected ${tokens[pos].describe()} ${where()}")
    }

    private fun where() = if (pos < tokens.size) "at token ${pos + 1}" else "at the end"

    fun expression(): Expr {
        var left = term()
        while (true) {
            left = when {
                accept('+') -> Expr.Binary('+', left, term())
                accept('-') -> Expr.Binary('-', left, term())
                else -> return left
            }
        }
    }

    private fun term(): Expr {
        var left = unary()
        while (true) {
            left = when {
                accept('*') -> Expr.Binary('*', left, unary())
                accept('/') -> Expr.Binary('/', left, unary())
                else -> return left
            }
        }
    }

    private fun unary(): Expr = if (accept('-')) Expr.Neg(unary()) else power()

    private fun power(): Expr {
        val base = primary()
        return if (accept('^')) Expr.Binary('^', base, unary()) else base
    }

    private fun primary(): Expr = when (val token = tokens.getOrNull(pos++)) {
        is Token.Num -> Expr.Num(token.value)
        is Token.Name -> if (accept('(')) Expr.Call(token.text, expression()).also { expect(')') } else Expr.Var(token.text)
        is Token.Symbol -> if (token.char == '(') expression().also { expect(')') } else throw CalcError("unexpected '${token.char}' at token $pos")
        null -> throw CalcError("unexpected end of input")
    }
}

private fun Token.describe() = when (this) {
    is Token.Num -> "number"
    is Token.Name -> "'$text'"
    is Token.Symbol -> "'$char'"
}
```

## Step 3: evaluating

Evaluation walks the tree. Variables come from the caller, with `pi` and `e` built in; a few functions from
`kotlin.math` are available by name.

```kotlin module=calc
import kotlin.math.*

private val constants = mapOf("pi" to PI, "e" to E)

private val functions: Map<String, (Double) -> Double> = mapOf(
    "sqrt" to { x -> sqrt(x) },
    "abs" to { x -> abs(x) },
    "sin" to { x -> sin(x) },
    "cos" to { x -> cos(x) },
    "ln" to { x -> ln(x) },
)

fun Expr.evaluate(variables: Map<String, Double> = emptyMap()): Double = when (this) {
    is Expr.Num -> value
    is Expr.Var -> variables[name] ?: constants[name] ?: throw CalcError("unknown variable '$name'")
    is Expr.Neg -> -operand.evaluate(variables)
    is Expr.Call -> (functions[function] ?: throw CalcError("unknown function '$function'"))(argument.evaluate(variables))
    is Expr.Binary -> {
        val l = left.evaluate(variables)
        val r = right.evaluate(variables)
        when (op) {
            '+' -> l + r
            '-' -> l - r
            '*' -> l * r
            '/' -> if (r == 0.0) throw CalcError("division by zero") else l / r
            '^' -> l.pow(r)
            else -> throw CalcError("unknown operator '$op'")
        }
    }
}
```

## Step 4: back to text

Printing a tree back needs parentheses only where precedence or associativity would otherwise change the meaning:
`(1 + 2) * 3` keeps them, `1 + (2 * 3)` loses them. Numbers print without a useless `.0`.

```kotlin module=calc
fun Expr.render(): String = when (this) {
    is Expr.Num -> value.format()
    is Expr.Var -> name
    is Expr.Neg -> "-" + operand.renderAt(NEG)
    is Expr.Call -> "$function(${argument.render()})"
    is Expr.Binary -> {
        val p = precedence(op)
        val rightAssociative = op == '^'
        left.renderAt(if (rightAssociative) p + 1 else p) + " $op " + right.renderAt(if (rightAssociative) p else p + 1)
    }
}

fun Double.format(): String = if (this % 1.0 == 0.0 && abs(this) < 1e15) toLong().toString() else toString()

private const val NEG = 3

private fun precedence(op: Char) = when (op) {
    '+', '-' -> 1
    '*', '/' -> 2
    '^' -> 4
    else -> 0
}

private fun Expr.precedence(): Int = when (this) {
    is Expr.Binary -> precedence(op)
    is Expr.Neg -> NEG
    else -> 5
}

private fun Expr.renderAt(minimum: Int) = if (precedence() < minimum) "(${render()})" else render()
```

## Using it

Each sample below is the `app` module's `main`, built against the library above.

### Evaluating expressions

Both samples in this section print expressions with their values, so the helper that does it lives in their shared
`evaluate` namespace:

```kotlin namespace=evaluate module=app
/** Prints each input with its value, looking names up in [variables]. */
fun printAll(inputs: List<String>, variables: Map<String, Double> = emptyMap()) {
    for (input in inputs) println("$input = ${parse(input).evaluate(variables).format()}")
}
```

Precedence and associativity, straight from the grammar table:

```kotlin namespace=evaluate.basic module=app
fun main() = printAll(listOf("1 + 2 * 3", "(1 + 2) * 3", "2 ^ 3 ^ 2", "-2 ^ 2", "10 / 4"))
```

```text output
1 + 2 * 3 = 7
(1 + 2) * 3 = 9
2 ^ 3 ^ 2 = 512
-2 ^ 2 = -4
10 / 4 = 2.5
```

Variables, constants and functions:

```kotlin namespace=evaluate.variables module=app
fun main() = printAll(listOf("sqrt(x) * pi", "x ^ 2 - 2 * x", "cos(pi) + e"), mapOf("x" to 4.0))
```

```text output
sqrt(x) * pi = 6.283185307179586
x ^ 2 - 2 * x = 8
cos(pi) + e = 1.718281828459045
```

### Errors say what and where

```kotlin namespace=errors module=app
fun main() {
    for (input in listOf("1 +", "2 $ 3", "(1 + 2", "1 2", "foo(1)", "y * 2", "1 / (2 - 2)")) {
        val result = try {
            parse(input).evaluate().format()
        } catch (e: CalcError) {
            "error: ${e.message}"
        }
        println("$input -> $result")
    }
}
```

```text output
1 + -> error: unexpected end of input
2 $ 3 -> error: unexpected '$' at 3
(1 + 2 -> error: expected ')' at the end
1 2 -> error: unexpected number at token 2
foo(1) -> error: unknown function 'foo'
y * 2 -> error: unknown variable 'y'
1 / (2 - 2) -> error: division by zero
```

### Tokens and trees

Seeing the intermediate steps helps when extending the grammar:

```kotlin namespace=inside module=app
fun main() {
    val input = "-x ^ 2 + f(1)"
    println(tokenize(input))
    println(parse(input))
}
```

```text output
[Symbol(char=-), Name(text=x), Symbol(char=^), Num(value=2.0), Symbol(char=+), Name(text=f), Symbol(char=(), Num(value=1.0), Symbol(char=))]
Binary(op=+, left=Neg(operand=Binary(op=^, left=Var(name=x), right=Num(value=2.0))), right=Call(function=f, argument=Num(value=1.0)))
```

### Normalizing expressions

Parsing and rendering again removes redundant parentheses and spacing, without changing the meaning:

```kotlin namespace=normalize module=app
fun main() {
    for (input in listOf("((1+2))*3", "1+(2*3)", "(1-2)-3", "1-(2-3)", "(2^3)^2", "2^(3^2)", "(-2)^2", "-(2^2)")) {
        println("${input.padEnd(10)} -> ${parse(input).render()}")
    }
}
```

```text output
((1+2))*3  -> (1 + 2) * 3
1+(2*3)    -> 1 + 2 * 3
(1-2)-3    -> 1 - 2 - 3
1-(2-3)    -> 1 - (2 - 3)
(2^3)^2    -> (2 ^ 3) ^ 2
2^(3^2)    -> 2 ^ 3 ^ 2
(-2)^2     -> (-2) ^ 2
-(2^2)     -> -2 ^ 2
```

## Taking it further

Every sample above is a complete project. `./ktcmdr export evaluate.basic my-calc` writes one
out, with the library and the app as separate modules, ready to grow:

```text
my-calc/
  kotlin, kotlin.bat   the toolchain's wrapper scripts, pinned to its version
  project.yaml
  calc/module.yaml     calc/src/calc.kt
  app/module.yaml      app/src/main.kt
```

`cd my-calc && ./kotlin run --module=app` runs it.
