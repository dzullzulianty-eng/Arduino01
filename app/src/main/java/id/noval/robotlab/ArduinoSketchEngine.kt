package id.noval.robotlab

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import org.json.JSONObject
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * NOVAL's native Arduino-like sketch runner.
 *
 * It parses and runs a deliberately documented Arduino C++ subset. It is not
 * an Xtensa compiler, ESP-IDF, or a binary emulator.
 */
interface SketchHardwareIo {
    fun pinMode(pin: Int, mode: String)
    fun digitalWrite(pin: Int, value: Int)
    fun digitalRead(pin: Int): Int
    fun analogWrite(pin: Int, value: Int)
    fun analogRead(pin: Int): Int
    fun pulseIn(pin: Int, state: Int, timeoutMicros: Long): Long
    fun serial(text: String, newline: Boolean)
    fun servoWrite(pin: Int, angle: Int)
    fun tone(pin: Int, frequency: Int)
    fun oledPrint(line1: String, line2: String)
    fun delayMillis(milliseconds: Long)
    fun delayMicroseconds(microseconds: Long)
    fun micros(): Long
    fun lcdBegin(width: Int, height: Int, address: Int): Boolean
    fun lcdClear()
    fun lcdSetTextSize(size: Int)
    fun lcdSetTextColor(foreground: Int, background: Int?)
    fun lcdSetCursor(x: Int, y: Int)
    fun lcdPrint(value: String, newline: Boolean)
    fun lcdDrawPixel(x: Int, y: Int, color: Int)
    fun lcdDrawLine(x0: Int, y0: Int, x1: Int, y1: Int, color: Int)
    fun lcdDrawRect(x: Int, y: Int, width: Int, height: Int, color: Int, filled: Boolean)
    fun lcdDrawCircle(x: Int, y: Int, radius: Int, color: Int, filled: Boolean)
    fun lcdDrawBitmap(x: Int, y: Int, bytes: IntArray, width: Int, height: Int, color: Int, background: Int?)
    fun lcdDrawXBitmap(x: Int, y: Int, bytes: IntArray, width: Int, height: Int, color: Int)
    fun lcdFillScreen(color: Int)
    fun lcdDrawRoundRect(x: Int, y: Int, width: Int, height: Int, radius: Int, color: Int, filled: Boolean)
    fun lcdDrawTriangle(x0: Int, y0: Int, x1: Int, y1: Int, x2: Int, y2: Int, color: Int, filled: Boolean)
    fun lcdInvertDisplay(inverted: Boolean)
    fun lcdFlush()
}

class SketchCompileException(message: String) : Exception(message)
class SketchRuntimeException(message: String) : Exception(message)

private data class SketchToken(val text: String, val line: Int)

private class SketchTokenizer(private val source: String) {
    private var index = 0
    private var line = 1
    private val tokens = mutableListOf<SketchToken>()
    private val operators = listOf("==", "!=", "<=", ">=", "&&", "||", "++", "--", "+=", "-=", "*=", "/=", "%=")

    fun tokenize(): List<SketchToken> {
        while (index < source.length) {
            val ch = source[index]
            when {
                ch == '\n' -> { line++; index++ }
                ch.isWhitespace() -> index++
                ch == '#' -> skipDirective()
                ch == '/' && peek(1) == '/' -> skipLineComment()
                ch == '/' && peek(1) == '*' -> skipBlockComment()
                ch.isLetter() || ch == '_' -> readIdentifier()
                ch.isDigit() -> readNumber()
                ch == '"' || ch == '\'' -> readString(ch)
                else -> readSymbol()
            }
        }
        tokens.add(SketchToken("<eof>", line))
        return tokens
    }

    private fun peek(offset: Int): Char = source.getOrNull(index + offset) ?: '\u0000'

    private fun skipDirective() {
        while (index < source.length && source[index] != '\n') index++
    }

    private fun skipLineComment() {
        while (index < source.length && source[index] != '\n') index++
    }

    private fun skipBlockComment() {
        index += 2
        while (index < source.length) {
            if (source[index] == '\n') line++
            if (source[index] == '*' && peek(1) == '/') {
                index += 2
                return
            }
            index++
        }
    }

    private fun readIdentifier() {
        val start = index
        while (index < source.length && (source[index].isLetterOrDigit() || source[index] == '_')) index++
        tokens.add(SketchToken(source.substring(start, index), line))
    }

    private fun readNumber() {
        val start = index
        if (source[index] == '0' && (peek(1) == 'x' || peek(1) == 'X')) {
            index += 2
            while (index < source.length && (source[index].isDigit() || source[index].lowercaseChar() in 'a'..'f')) index++
        } else {
            while (index < source.length && (source[index].isDigit() || source[index] == '.')) index++
        }
        while (index < source.length && source[index].lowercaseChar() in listOf('u', 'l', 'f')) index++
        tokens.add(SketchToken(source.substring(start, index), line))
    }

    private fun readString(quote: Char) {
        val startLine = line
        index++
        val out = StringBuilder()
        while (index < source.length && source[index] != quote) {
            val ch = source[index++]
            if (ch == '\n') line++
            if (ch == '\\' && index < source.length) {
                val escaped = source[index++]
                out.append(when (escaped) {
                    'n' -> '\n'
                    'r' -> '\r'
                    't' -> '\t'
                    '\\' -> '\\'
                    '"' -> '"'
                    '\'' -> '\''
                    else -> escaped
                })
            } else {
                out.append(ch)
            }
        }
        if (index >= source.length) throw SketchCompileException("String/karakter belum ditutup pada baris $startLine.")
        index++
        tokens.add(SketchToken(if (quote == '"') "\u0001${out}" else "\u0002${out}", startLine))
    }

    private fun readSymbol() {
        val op = operators.firstOrNull { source.startsWith(it, index) }
        if (op != null) {
            tokens.add(SketchToken(op, line))
            index += op.length
        } else {
            tokens.add(SketchToken(source[index].toString(), line))
            index++
        }
    }
}

private sealed class SketchExpr
private data class LiteralExpr(val value: Any?) : SketchExpr()
private data class NameExpr(val name: String) : SketchExpr()
private data class UnaryExpr(val op: String, val value: SketchExpr) : SketchExpr()
private data class BinaryExpr(val left: SketchExpr, val op: String, val right: SketchExpr) : SketchExpr()
private data class TernaryExpr(val condition: SketchExpr, val yes: SketchExpr, val no: SketchExpr) : SketchExpr()
private data class CallExpr(val name: String, val args: List<SketchExpr>) : SketchExpr()
private data class PostfixExpr(val name: String, val op: String) : SketchExpr()

private sealed class SketchStmt
private data class BlockStmt(val statements: List<SketchStmt>) : SketchStmt()
private data class VarStmt(val name: String, val initial: SketchExpr?) : SketchStmt()
private data class AssignStmt(val name: String, val op: String, val value: SketchExpr) : SketchStmt()
private data class ExprStmt(val expression: SketchExpr) : SketchStmt()
private data class IfStmt(val condition: SketchExpr, val yes: SketchStmt, val no: SketchStmt?) : SketchStmt()
private data class WhileStmt(val condition: SketchExpr, val body: SketchStmt) : SketchStmt()
private data class ForStmt(val init: SketchStmt?, val condition: SketchExpr?, val update: SketchStmt?, val body: SketchStmt) : SketchStmt()
private data class ReturnStmt(val expression: SketchExpr?) : SketchStmt()
private object BreakStmt : SketchStmt()

private data class SketchFunction(val name: String, val parameters: List<String>, val body: BlockStmt)
private data class SketchProgram(
    val globals: List<VarStmt>,
    val defines: Map<String, Any?>,
    val functions: Map<String, SketchFunction>,
    val bitmaps: Map<String, IntArray>
)
private data class SketchBitmap(val bytes: IntArray)

private class SketchParser(private val tokens: List<SketchToken>) {
    private var position = 0
    private val globals = mutableListOf<VarStmt>()
    private val functions = linkedMapOf<String, SketchFunction>()
    private val primitiveTypes = setOf(
        "void", "int", "long", "short", "float", "double", "bool", "boolean",
        "byte", "char", "String", "uint8_t", "uint16_t", "uint32_t", "size_t"
    )
    private val qualifiers = setOf("const", "volatile", "static", "unsigned", "signed", "PROGMEM")
    private val precedence = mapOf(
        "||" to 1, "&&" to 2, "==" to 3, "!=" to 3,
        "<" to 4, ">" to 4, "<=" to 4, ">=" to 4,
        "+" to 5, "-" to 5, "*" to 6, "/" to 6, "%" to 6
    )

    fun parse(defines: Map<String, Any?>, bitmaps: Map<String, IntArray>): SketchProgram {
        while (!atEnd()) {
            if (match(";")) continue
            if (match("class") || match("struct") || match("enum")) {
                skipUnknownTopLevel()
                continue
            }
            if (isTypeStart()) {
                parseTopLevelDeclaration()
            } else {
                skipUnknownTopLevel()
            }
        }
        if (!functions.containsKey("setup")) throw SketchCompileException("Fungsi void setup() tidak ditemukan.")
        if (!functions.containsKey("loop")) throw SketchCompileException("Fungsi void loop() tidak ditemukan.")
        return SketchProgram(globals, defines, functions, bitmaps)
    }

    private fun parseTopLevelDeclaration() {
        while (peekText() in qualifiers) advance()
        if (peekText() !in primitiveTypes) {
            skipUntilTopLevelBoundary()
            return
        }
        advance() // return or variable type
        while (peekText() == "long" || peekText() == "int") advance() // unsigned long, long long
        if (!isIdentifier(peekText())) {
            skipUntilTopLevelBoundary()
            return
        }
        val name = advance().text
        if (match("(")) {
            val params = mutableListOf<String>()
            while (!atEnd() && !check(")")) {
                while (peekText() in qualifiers || peekText() in primitiveTypes) advance()
                if (isIdentifier(peekText())) params.add(advance().text) else advance()
                if (!match(",")) break
            }
            expect(")")
            if (check("{")) {
                val body = parseBlock()
                functions[name] = SketchFunction(name, params, body)
            } else {
                skipUntilTopLevelBoundary()
            }
            return
        }
        if (match("[")) {
            while (!atEnd() && !match("]")) advance()
        }
        val initial = if (match("=")) parseExpression() else null
        globals.add(VarStmt(name, initial))
        while (match(",")) {
            if (!isIdentifier(peekText())) throw error("Nama variabel setelah koma diharapkan.")
            val nextName = advance().text
            val nextInitial = if (match("=")) parseExpression() else null
            globals.add(VarStmt(nextName, nextInitial))
        }
        expect(";")
    }

    private fun parseBlock(): BlockStmt {
        expect("{")
        val statements = mutableListOf<SketchStmt>()
        while (!atEnd() && !check("}")) statements.add(parseStatement())
        expect("}")
        return BlockStmt(statements)
    }

    private fun parseStatement(): SketchStmt {
        if (match(";")) return BlockStmt(emptyList())
        if (check("{")) return parseBlock()
        if (match("if")) {
            expect("(")
            val condition = parseExpression()
            expect(")")
            val yes = parseStatement()
            val no = if (match("else")) parseStatement() else null
            return IfStmt(condition, yes, no)
        }
        if (match("while")) {
            expect("(")
            val condition = parseExpression()
            expect(")")
            return WhileStmt(condition, parseStatement())
        }
        if (match("for")) return parseFor()
        if (match("return")) {
            val value = if (check(";")) null else parseExpression()
            expect(";")
            return ReturnStmt(value)
        }
        if (match("break")) {
            expect(";")
            return BreakStmt
        }
        if (isTypeStart()) return parseVariableStatement()
        return parseSimpleStatement(true)
    }

    private fun parseFor(): SketchStmt {
        expect("(")
        val init = if (check(";")) {
            advance()
            null
        } else if (isTypeStart()) {
            parseVariableStatement()
        } else {
            parseSimpleStatement(true)
        }
        val condition = if (check(";")) null else parseExpression()
        expect(";")
        val update = if (check(")")) null else parseSimpleStatement(false)
        expect(")")
        return ForStmt(init, condition, update, parseStatement())
    }

    private fun parseVariableStatement(): SketchStmt {
        while (peekText() in qualifiers) advance()
        if (peekText() in primitiveTypes) advance()
        while (peekText() == "long" || peekText() == "int") advance()
        if (!isIdentifier(peekText())) throw error("Tipe data harus diikuti nama variabel.")
        val name = advance().text
        if (match("[")) {
            while (!atEnd() && !match("]")) advance()
        }
        val initial = if (match("=")) parseExpression() else null
        if (match(",")) throw error("Deklarasi beberapa variabel dalam satu baris belum didukung; pisahkan menjadi beberapa baris.")
        expect(";")
        return VarStmt(name, initial)
    }

    private fun parseSimpleStatement(withSemicolon: Boolean): SketchStmt {
        if (isIdentifier(peekText()) && peekText(1) in listOf("=", "+=", "-=", "*=", "/=", "%=")) {
            val name = advance().text
            val op = advance().text
            val value = parseExpression()
            if (withSemicolon) expect(";")
            return AssignStmt(name, op, value)
        }
        val expression = parseExpression()
        if (withSemicolon) expect(";")
        return ExprStmt(expression)
    }

    private fun parseExpression(minPrecedence: Int = 0): SketchExpr {
        var left = parseUnary()
        while (true) {
            val op = peekText()
            if (op == "?" && minPrecedence <= 0) {
                advance()
                val yes = parseExpression()
                expect(":")
                val no = parseExpression()
                left = TernaryExpr(left, yes, no)
                continue
            }
            val p = precedence[op] ?: break
            if (p < minPrecedence) break
            advance()
            val right = parseExpression(p + 1)
            left = BinaryExpr(left, op, right)
        }
        return left
    }

    private fun parseUnary(): SketchExpr {
        if (peekText() in listOf("!", "-", "+", "~")) {
            val op = advance().text
            return UnaryExpr(op, parseUnary())
        }
        var expression = parsePrimary()
        if (peekText() in listOf("++", "--") && expression is NameExpr) {
            expression = PostfixExpr(expression.name, advance().text)
        }
        return expression
    }

    private fun parsePrimary(): SketchExpr {
        val token = peekText()
        if (match("(")) {
            if (peekText() in primitiveTypes) {
                advance()
                expect(")")
                return parseUnary()
            }
            val expression = parseExpression()
            expect(")")
            return expression
        }
        if (token.startsWith("\u0001")) {
            advance()
            return LiteralExpr(token.removePrefix("\u0001"))
        }
        if (token.startsWith("\u0002")) {
            advance()
            return LiteralExpr(token.removePrefix("\u0002").firstOrNull()?.code?.toDouble() ?: 0.0)
        }
        if (token == "true" || token == "false") {
            advance()
            return LiteralExpr(token == "true")
        }
        if (token == "<eof>") throw error("Ekspresi tidak lengkap.")
        if (token.firstOrNull()?.isDigit() == true) {
            advance()
            val clean = token.trimEnd('u', 'U', 'l', 'L', 'f', 'F')
            val value = if (clean.startsWith("0x", true)) clean.substring(2).toLongOrNull(16)?.toDouble()
                else clean.toDoubleOrNull()
            return LiteralExpr(value ?: throw error("Angka tidak valid: $token"))
        }
        if (isIdentifier(token)) {
            var name = advance().text
            while (match(".")) {
                if (!isIdentifier(peekText())) throw error("Nama setelah titik tidak valid.")
                name += "." + advance().text
            }
            if (match("(")) {
                val args = mutableListOf<SketchExpr>()
                if (!check(")")) {
                    do { args.add(parseExpression()) } while (match(","))
                }
                expect(")")
                return CallExpr(name, args)
            }
            return NameExpr(name)
        }
        throw error("Token tidak didukung: '$token'.")
    }

    private fun skipUnknownTopLevel() {
        var braces = 0
        while (!atEnd()) {
            val t = advance().text
            if (t == "{") braces++
            if (t == "}") {
                braces--
                if (braces <= 0) {
                    match(";")
                    return
                }
            }
            if (t == ";" && braces == 0) return
        }
    }

    private fun skipUntilTopLevelBoundary() {
        while (!atEnd() && !check(";") && !check("{")) advance()
        if (check("{")) {
            skipUnknownTopLevel()
        } else {
            match(";")
        }
    }

    private fun isTypeStart(): Boolean = peekText() in primitiveTypes || peekText() in qualifiers
    private fun isIdentifier(value: String): Boolean =
        value.isNotEmpty() && (value[0].isLetter() || value[0] == '_') && !value.startsWith("\u0001") && !value.startsWith("\u0002")
    private fun peekText(offset: Int = 0): String = tokens.getOrNull(position + offset)?.text ?: "<eof>"
    private fun check(value: String): Boolean = peekText() == value
    private fun match(value: String): Boolean {
        if (!check(value)) return false
        position++
        return true
    }
    private fun expect(value: String) {
        if (!match(value)) throw error("Diharapkan '$value', ditemukan '${peekText()}'.")
    }
    private fun advance(): SketchToken = tokens[position++]
    private fun atEnd(): Boolean = check("<eof>")
    private fun error(message: String): SketchCompileException {
        val token = tokens.getOrNull(position)
        return SketchCompileException("Baris ${token?.line ?: 1}: $message")
    }
}

data class SketchBuildResult(
    val success: Boolean,
    val message: String,
    internal val program: Any? = null
)

object ArduinoSketchCompiler {
    fun build(source: String): SketchBuildResult {
        if (source.isBlank()) return SketchBuildResult(false, "Sketch masih kosong.")
        if (source.length > 80_000) return SketchBuildResult(false, "Kode terlalu panjang (maksimum 80 KB).")
        return try {
            val defines = parseDefines(source)
            val (parserSource, bitmaps) = extractBitmaps(source)
            val tokens = SketchTokenizer(parserSource).tokenize()
            val program = SketchParser(tokens).parse(defines, bitmaps)
            SketchBuildResult(true, "BUILD VIRTUAL BERHASIL • setup() dan loop() ditemukan.", program)
        } catch (e: Exception) {
            SketchBuildResult(false, e.message ?: "Kesalahan sintaks tidak diketahui.")
        }
    }

    private fun extractBitmaps(source: String): Pair<String, Map<String, IntArray>> {
        val bitmaps = linkedMapOf<String, IntArray>()
        val declaration = Regex(
            """(?s)(?:static\s+)?(?:const\s+)?(?:unsigned\s+char|uint8_t|byte|char)\s+([A-Za-z_][A-Za-z0-9_]*)\s*\[\s*\d*\s*]\s*(?:PROGMEM\s*)?=\s*\{([^}]*)}\s*;"""
        )
        val clean = declaration.replace(source) { match ->
            val name = match.groupValues[1]
            val contents = match.groupValues[2]
                .replace(Regex("""(?s)/\*.*?\*/|//[^\r\n]*"""), "")
            val values = contents.split(",").mapNotNull { token ->
                val value = token.trim().replace(Regex("""[uUlL]+$"""), "")
                if (value.isEmpty()) null else {
                    val parsed = when {
                        value.startsWith("0x", true) -> value.substring(2).toLongOrNull(16)
                        value.startsWith("0b", true) -> value.substring(2).toLongOrNull(2)
                        else -> value.toLongOrNull()
                    } ?: throw SketchCompileException("Bitmap '$name' berisi byte yang tidak valid: $value")
                    (parsed and 0xffL).toInt()
                }
            }.toIntArray()
            if (values.isEmpty()) throw SketchCompileException("Bitmap '$name' tidak memiliki data.")
            bitmaps[name] = values
            match.value.map { if (it == '\n' || it == '\r') it else ' ' }.joinToString("")
        }
        return clean to bitmaps
    }

    private fun parseDefines(source: String): Map<String, Any?> {
        val result = linkedMapOf<String, Any?>()
        Regex("(?m)^\\s*#define\\s+([A-Za-z_][A-Za-z0-9_]*)\\s+([^\\r\\n]+)").findAll(source).forEach { match ->
            val raw = match.groupValues[2].trim()
            result[match.groupValues[1]] = raw.trimEnd('u', 'U', 'l', 'L', 'f', 'F').toDoubleOrNull()
                ?: raw.removeSurrounding("\"")
        }
        return result
    }

    fun start(
        context: Context,
        source: String,
        distanceProvider: () -> Int,
        buttonProvider: () -> Boolean
    ): SketchBuildResult = SketchRuntimeSession.start(context, source, distanceProvider, buttonProvider)
}

private class SketchVirtualMachine(
    private val program: SketchProgram,
    private val io: SketchHardwareIo
) {
    private val globals = mutableMapOf<String, Any?>()
    private val scopes = ArrayDeque<MutableMap<String, Any?>>()
    private val loopTiming = NovalLoopTiming()
    private var instructions = 0
    private var callDepth = 0
    private val servoBindings = mutableMapOf<String, Int>()
    private val maxInstructions = 30_000

    fun setup(): Long {
        loopTiming.reset()
        instructions = 0
        program.defines.forEach { (k, v) -> globals[k] = v }
        program.bitmaps.forEach { (k, v) -> globals[k] = SketchBitmap(v) }
        program.globals.forEach { globals[it.name] = it.initial?.let { expr -> eval(expr) } ?: 0.0 }
        callFunction("setup", emptyList())
        return loopTiming.waitMillis()
    }

    fun loopOnce(): Long {
        loopTiming.reset()
        instructions = 0
        callFunction("loop", emptyList())
        return loopTiming.waitMillis()
    }

    private fun step() {
        instructions++
        if (instructions > maxInstructions) throw SketchRuntimeException("Loop terlalu berat. Tambahkan delay() agar simulasi tidak terkunci.")
    }

    private fun callFunction(name: String, arguments: List<Any?>): Any? {
        val function = program.functions[name] ?: throw SketchRuntimeException("Fungsi '$name' tidak ditemukan.")
        callDepth++
        if (callDepth > 16) throw SketchRuntimeException("Pemanggilan fungsi terlalu dalam.")
        val frame = mutableMapOf<String, Any?>()
        function.parameters.forEachIndexed { index, param -> frame[param] = arguments.getOrNull(index) ?: 0.0 }
        scopes.addLast(frame)
        return try {
            execute(function.body)
            null
        } catch (signal: ReturnSignal) {
            signal.value
        } finally {
            scopes.removeLast()
            callDepth--
        }
    }

    private fun execute(statement: SketchStmt) {
        step()
        when (statement) {
            is BlockStmt -> statement.statements.forEach { execute(it) }
            is VarStmt -> define(statement.name, statement.initial?.let { eval(it) } ?: 0.0)
            is AssignStmt -> {
                val old = lookup(statement.name)
                val right = eval(statement.value)
                val value = when (statement.op) {
                    "=" -> right
                    "+=" -> add(old, right)
                    "-=" -> number(old) - number(right)
                    "*=" -> number(old) * number(right)
                    "/=" -> if (number(right) == 0.0) 0.0 else number(old) / number(right)
                    "%=" -> if (number(right) == 0.0) 0.0 else number(old) % number(right)
                    else -> right
                }
                assign(statement.name, value)
            }
            is ExprStmt -> eval(statement.expression)
            is IfStmt -> if (truth(eval(statement.condition))) execute(statement.yes) else statement.no?.let { execute(it) }
            is WhileStmt -> {
                var cycles = 0
                while (truth(eval(statement.condition))) {
                    if (++cycles > 2_000) throw SketchRuntimeException("while() melewati batas pengaman 2.000 iterasi per putaran.")
                    try { execute(statement.body) } catch (_: BreakSignal) { break }
                }
            }
            is ForStmt -> {
                statement.init?.let { execute(it) }
                var cycles = 0
                while (statement.condition == null || truth(eval(statement.condition))) {
                    if (++cycles > 2_000) throw SketchRuntimeException("for() melewati batas pengaman 2.000 iterasi per putaran.")
                    try { execute(statement.body) } catch (_: BreakSignal) { break }
                    statement.update?.let { execute(it) }
                }
            }
            is ReturnStmt -> throw ReturnSignal(statement.expression?.let { eval(it) })
            BreakStmt -> throw BreakSignal
        }
    }

    private fun eval(expression: SketchExpr): Any? {
        step()
        return when (expression) {
            is LiteralExpr -> expression.value
            is NameExpr -> lookup(expression.name)
            is UnaryExpr -> {
                val v = eval(expression.value)
                when (expression.op) {
                    "!" -> !truth(v)
                    "-" -> -number(v)
                    "+" -> number(v)
                    "~" -> number(v).toLong().inv().toDouble()
                    else -> v
                }
            }
            is BinaryExpr -> {
                val left = eval(expression.left)
                when (expression.op) {
                    "&&" -> truth(left) && truth(eval(expression.right))
                    "||" -> truth(left) || truth(eval(expression.right))
                    else -> binary(left, expression.op, eval(expression.right))
                }
            }
            is TernaryExpr -> if (truth(eval(expression.condition))) eval(expression.yes) else eval(expression.no)
            is CallExpr -> call(expression.name, expression.args.map { eval(it) })
            is PostfixExpr -> {
                val old = number(lookup(expression.name))
                assign(expression.name, old + if (expression.op == "++") 1.0 else -1.0)
                old
            }
        }
    }

    private fun call(name: String, args: List<Any?>): Any? {
        val a = args.getOrNull(0)
        val b = args.getOrNull(1)
        val pin = number(a).toInt()
        return when (name) {
            "pinMode" -> { io.pinMode(pin, text(b)); 0.0 }
            "digitalWrite" -> { io.digitalWrite(pin, if (truth(b)) 1 else 0); 0.0 }
            "digitalRead" -> io.digitalRead(pin).toDouble()
            "analogWrite", "ledcWrite" -> { io.analogWrite(pin, number(b).toInt().coerceIn(0, 255)); 0.0 }
            "analogRead" -> io.analogRead(pin).toDouble()
            "pulseIn" -> {
                val timeoutMicros = number(args.getOrNull(2) ?: 1_000_000).toLong().coerceAtLeast(0L)
                val beforeMicros = io.micros()
                val measuredMicros = io.pulseIn(pin, number(b).toInt(), timeoutMicros)
                val elapsedMicros = (io.micros() - beforeMicros).coerceAtLeast(0L)
                loopTiming.addMicros(elapsedMicros)
                measuredMicros.toDouble()
            }
            "delay" -> {
                val milliseconds = number(a).toLong().coerceAtLeast(0).coerceAtMost(5_000)
                io.delayMillis(milliseconds)
                loopTiming.addMillis(milliseconds)
                0.0
            }
            "delayMicroseconds" -> {
                val microseconds = number(a).toLong().coerceAtLeast(0).coerceAtMost(1_000_000)
                io.delayMicroseconds(microseconds)
                loopTiming.addMicros(microseconds)
                0.0
            }
            // ESP32 Arduino uses 32-bit unsigned long for millis()/micros().
            "millis" -> ((io.micros() / 1_000L) and 0xFFFF_FFFFL).toDouble()
            "micros" -> (io.micros() and 0xFFFF_FFFFL).toDouble()
            "Serial.begin" -> 0.0
            "Serial.print" -> { io.serial(text(a), false); 0.0 }
            "Serial.println" -> { io.serial(text(a), true); 0.0 }
            "Wire.begin" -> 0.0
            "yield" -> 0.0
            "servoWrite" -> { io.servoWrite(pin, number(b).toInt().coerceIn(0, 180)); 0.0 }
            "tone" -> { io.tone(pin, number(b).toInt()); 0.0 }
            "noTone" -> { io.tone(pin, 0); 0.0 }
            "oledPrint" -> { io.oledPrint(text(a), text(b)); 0.0 }
            "map" -> {
                val x = number(args.getOrNull(0)); val inMin = number(args.getOrNull(1))
                val inMax = number(args.getOrNull(2)); val outMin = number(args.getOrNull(3))
                val outMax = number(args.getOrNull(4))
                if (inMax == inMin) 0.0 else (x - inMin) * (outMax - outMin) / (inMax - inMin) + outMin
            }
            "constrain" -> number(a).coerceIn(number(b), number(args.getOrNull(2)))
            "min" -> min(number(a), number(b))
            "max" -> max(number(a), number(b))
            "abs" -> abs(number(a))
            "sqrt" -> kotlin.math.sqrt(number(a).coerceAtLeast(0.0))
            "round" -> kotlin.math.round(number(a))
            "String" -> text(a)
            "int", "long", "float", "double", "byte" -> number(a)
            else -> when {
                name.startsWith("display.") -> {
                    val method = name.substringAfter(".")
                    when (method) {
                        "begin" -> {
                            val first = number(args.getOrNull(0) ?: 2.0).toInt()
                            val second = number(args.getOrNull(1) ?: 0x3C).toInt()
                            val customSize = args.size >= 3 && first in 32..128 && second in 16..64
                            val width = if (customSize) first else 128
                            val height = if (customSize) second else 64
                            val address = if (customSize) number(args.getOrNull(2)).toInt()
                                else if (args.size >= 2) second else 0x3C
                            if (io.lcdBegin(width, height, address)) 1.0 else 0.0
                        }
                        "clearDisplay" -> { io.lcdClear(); 0.0 }
                        "fillScreen" -> { io.lcdFillScreen(number(a).toInt()); 0.0 }
                        "invertDisplay" -> { io.lcdInvertDisplay(truth(a)); 0.0 }
                        "setTextSize" -> { io.lcdSetTextSize(number(a).toInt()); 0.0 }
                        "setTextColor" -> {
                            io.lcdSetTextColor(number(a).toInt(), args.getOrNull(1)?.let { number(it).toInt() })
                            0.0
                        }
                        "setCursor" -> { io.lcdSetCursor(pin, number(b).toInt()); 0.0 }
                        "print" -> { io.lcdPrint(text(a), false); 0.0 }
                        "println" -> { io.lcdPrint(text(a), true); 0.0 }
                        "drawPixel" -> { io.lcdDrawPixel(pin, number(b).toInt(), number(args.getOrNull(2)).toInt()); 0.0 }
                        "drawLine" -> { io.lcdDrawLine(pin, number(b).toInt(), number(args.getOrNull(2)).toInt(),
                            number(args.getOrNull(3)).toInt(), number(args.getOrNull(4)).toInt()); 0.0 }
                        "drawRect", "fillRect" -> { io.lcdDrawRect(pin, number(b).toInt(),
                            number(args.getOrNull(2)).toInt(), number(args.getOrNull(3)).toInt(),
                            number(args.getOrNull(4)).toInt(), method == "fillRect"); 0.0 }
                        "drawRoundRect", "fillRoundRect" -> { io.lcdDrawRoundRect(pin, number(b).toInt(),
                            number(args.getOrNull(2)).toInt(), number(args.getOrNull(3)).toInt(),
                            number(args.getOrNull(4)).toInt(), number(args.getOrNull(5)).toInt(),
                            method == "fillRoundRect"); 0.0 }
                        "drawTriangle", "fillTriangle" -> { io.lcdDrawTriangle(pin, number(b).toInt(),
                            number(args.getOrNull(2)).toInt(), number(args.getOrNull(3)).toInt(),
                            number(args.getOrNull(4)).toInt(), number(args.getOrNull(5)).toInt(),
                            number(args.getOrNull(6)).toInt(), method == "fillTriangle"); 0.0 }
                        "drawCircle", "fillCircle" -> { io.lcdDrawCircle(pin, number(b).toInt(),
                            number(args.getOrNull(2)).toInt(), number(args.getOrNull(3)).toInt(),
                            method == "fillCircle"); 0.0 }
                        "drawFastHLine" -> { io.lcdDrawRect(pin, number(b).toInt(),
                            number(args.getOrNull(2)).toInt(), 1, number(args.getOrNull(3)).toInt(), true); 0.0 }
                        "drawFastVLine" -> { io.lcdDrawRect(pin, number(b).toInt(),
                            1, number(args.getOrNull(2)).toInt(), number(args.getOrNull(3)).toInt(), true); 0.0 }
                        "drawBitmap", "drawXBitmap" -> {
                            val bitmap = args.getOrNull(2) as? SketchBitmap
                                ?: throw SketchRuntimeException("$method() memerlukan array byte PROGMEM yang dikenali.")
                            val bitmapWidth = number(args.getOrNull(3)).toInt()
                            val bitmapHeight = number(args.getOrNull(4)).toInt()
                            val color = number(args.getOrNull(5) ?: 1.0).toInt()
                            if (method == "drawBitmap") {
                                io.lcdDrawBitmap(pin, number(b).toInt(), bitmap.bytes,
                                    bitmapWidth, bitmapHeight, color,
                                    args.getOrNull(6)?.let { number(it).toInt() })
                            } else {
                                io.lcdDrawXBitmap(pin, number(b).toInt(), bitmap.bytes,
                                    bitmapWidth, bitmapHeight, color)
                            }
                            0.0
                        }
                        "display" -> { io.lcdFlush(); 0.0 }
                        "setTextWrap", "cp437", "dim" -> 0.0
                        else -> throw SketchRuntimeException("API display.$method() belum didukung di simulator NOVAL.")
                    }
                }
                name.endsWith(".attach") -> {
                    servoBindings[name.substringBefore(".")] = pin
                    0.0
                }
                name.endsWith(".write") -> {
                    val servoPin = servoBindings[name.substringBefore(".")] ?: 18
                    io.servoWrite(servoPin, pin.coerceIn(0, 180))
                    0.0
                }
                else -> callFunction(name, args)
            }
        }
    }

    private fun binary(left: Any?, op: String, right: Any?): Any? {
        if (op == "+" && (left is String || right is String)) return text(left) + text(right)
        val l = number(left)
        val r = number(right)
        return when (op) {
            "+" -> l + r
            "-" -> l - r
            "*" -> l * r
            "/" -> if (r == 0.0) 0.0 else l / r
            "%" -> if (r == 0.0) 0.0 else l % r
            "==" -> if (left is String || right is String) text(left) == text(right) else l == r
            "!=" -> if (left is String || right is String) text(left) != text(right) else l != r
            "<" -> l < r
            ">" -> l > r
            "<=" -> l <= r
            ">=" -> l >= r
            else -> throw SketchRuntimeException("Operator '$op' belum didukung.")
        }
    }

    private fun lookup(name: String): Any? {
        val iterator = scopes.descendingIterator()
        while (iterator.hasNext()) {
            val scope = iterator.next()
            if (scope.containsKey(name)) return scope[name]
        }
        if (globals.containsKey(name)) return globals[name]
        return when (name) {
            "HIGH", "true", "WHITE", "SSD1306_WHITE" -> 1.0
            "LOW", "false", "BLACK", "SSD1306_BLACK" -> 0.0
            "SSD1306_INVERSE" -> 2.0
            "SSD1306_SWITCHCAPVCC" -> 2.0
            "INPUT", "OUTPUT", "INPUT_PULLUP", "INPUT_PULLDOWN" -> name
            "LED_BUILTIN" -> 2.0
            "A0" -> 36.0
            "A1" -> 39.0
            "PI" -> Math.PI
            else -> throw SketchRuntimeException("Variabel '$name' belum didefinisikan.")
        }
    }

    private fun define(name: String, value: Any?) {
        if (scopes.isEmpty()) globals[name] = value else scopes.last()[name] = value
    }

    private fun assign(name: String, value: Any?) {
        val iterator = scopes.descendingIterator()
        while (iterator.hasNext()) {
            val scope = iterator.next()
            if (scope.containsKey(name)) {
                scope[name] = value
                return
            }
        }
        if (globals.containsKey(name)) {
            globals[name] = value
            return
        }
        define(name, value)
    }

    private fun number(value: Any?): Double = when (value) {
        is Number -> value.toDouble()
        is Boolean -> if (value) 1.0 else 0.0
        is String -> value.toDoubleOrNull() ?: 0.0
        else -> 0.0
    }

    private fun truth(value: Any?): Boolean = when (value) {
        is Boolean -> value
        is Number -> value.toDouble() != 0.0
        is String -> value.isNotEmpty()
        else -> value != null
    }

    private fun text(value: Any?): String = when (value) {
        null -> ""
        is Double -> if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
        else -> value.toString()
    }

    private fun add(a: Any?, b: Any?): Any? =
        if (a is String || b is String) text(a) + text(b) else number(a) + number(b)

    private class ReturnSignal(val value: Any?) : RuntimeException()
    private object BreakSignal : RuntimeException()
}

/**
 * A process-lifetime virtual board session. It remains active when the editor
 * is closed and the user returns to the 3D workbench.
 */
object SketchRuntimeSession {
    // Keep user sketches off Android's UI thread. All VM and hardware-model state
    // is owned by this single worker looper.
    private val workerThread = HandlerThread("NOVAL-SketchRuntime").apply { start() }
    private val handler = Handler(workerThread.looper)
    private val generationLock = Any()
    private val logLock = Any()
    @Volatile private var requestedGeneration = 0L
    @Volatile private var running = false
    private var activeGeneration = 0L
    private var preferences: SharedPreferences? = null
    private var vm: SketchVirtualMachine? = null
    private val pinModes = mutableMapOf<Int, String>()
    private val pinValues = mutableMapOf<Int, Int>()
    private val pwmValues = mutableMapOf<Int, Int>()
    private var servoAngle = 0
    private var buzzer = false
    private var oled1 = "NOVAL SIAP"
    private var oled2 = "Sketch belum dijalankan."
    private var lcdDisplay = NovalLcdDisplay()
    private var lcdBegun = false
    private var lcdHasFrame = false
    private var distanceProvider: () -> Int = { 45 }
    private var buttonProvider: () -> Boolean = { false }
    private val logLines = ArrayDeque<String>()
    private var serialPending = ""
    private val simulationClock = NovalSimulationClock { SystemClock.elapsedRealtimeNanos() }
    private var triggerHighAtMicros: Long? = null
    private var ultrasonicTriggerReady = false
    private val servoAngles = mutableMapOf<Int, Int>()
    private val toneFrequencies = mutableMapOf<Int, Int>()

    private val loopTask = object : Runnable {
        override fun run() {
            val generation = activeGeneration
            if (!running || generation != requestedGeneration) return
            try {
                val wait = vm?.loopOnce() ?: 50L
                if (!running || generation != requestedGeneration) return
                publishState()
                // Android is not a hard real-time OS. A 1 ms floor avoids a
                // busy loop while allowing sub-15 ms sketches to progress.
                handler.postDelayed(this, wait.coerceIn(1L, 5_000L))
            } catch (e: Exception) {
                if (generation == requestedGeneration) {
                    stopInternal("RUNTIME ERROR: ${e.message ?: "kesalahan tidak diketahui"}")
                }
            }
        }
    }

    fun build(source: String): SketchBuildResult {
        val result = ArduinoSketchCompiler.build(source)
        return result.copy(program = null)
    }

    fun start(
        context: Context,
        source: String,
        distance: () -> Int,
        button: () -> Boolean
    ): SketchBuildResult {
        val result = ArduinoSketchCompiler.build(source)
        val program = result.program as? SketchProgram ?: return result
        context.applicationContext.getSharedPreferences(
            "noval_3d_workspace", Context.MODE_PRIVATE
        ).edit()
            .putString("sketch_runtime_status", "STARTING • setup() menunggu worker.")
            .putBoolean("sketch_running", false)
            .apply()
        val generation = synchronized(generationLock) {
            requestedGeneration += 1L
            requestedGeneration
        }
        handler.removeCallbacks(loopTask)
        handler.post {
            if (generation != requestedGeneration) return@post
            activeGeneration = generation
            running = false
            preferences = context.applicationContext.getSharedPreferences(
                "noval_3d_workspace", Context.MODE_PRIVATE
            )
            distanceProvider = distance
            buttonProvider = button
            pinModes.clear()
            pinValues.clear()
            pwmValues.clear()
            servoAngles.clear()
            toneFrequencies.clear()
            simulationClock.reset()
            triggerHighAtMicros = null
            ultrasonicTriggerReady = false
            servoAngle = 0
            buzzer = false
            oled1 = "SKETCH BERJALAN"
            oled2 = "Menunggu loop()..."
            lcdDisplay = NovalLcdDisplay()
            lcdBegun = false
            lcdHasFrame = false
            synchronized(logLock) { logLines.clear() }
            serialPending = ""
            vm = SketchVirtualMachine(program, createIo())
            preferences?.edit()
                ?.putString("sketch_compiled_source", source)
                ?.putBoolean("sketch_running", false)
                ?.apply()
            running = false
            try {
                val setupDelay = vm?.setup() ?: 0L
                if (generation != requestedGeneration) {
                    running = false
                    return@post
                }
                running = true
                appendLog("BUILD VIRTUAL OK • setup() selesai pada worker simulasi.")
                preferences?.edit()
                    ?.putString("sketch_runtime_status", "RUNNING • setup()/loop() aktif")
                    ?.putBoolean("sketch_running", true)
                    ?.apply()
                publishState()
                handler.postDelayed(loopTask, setupDelay.coerceIn(1L, 5_000L))
            } catch (e: Exception) {
                if (generation == requestedGeneration) {
                    stopInternal("SETUP ERROR: ${e.message ?: "kesalahan"}")
                }
            }
        }
        return SketchBuildResult(
            true,
            "SKETCH DIJADWALKAN • setup() berjalan pada thread simulasi terpisah."
        )
    }

    fun stop() {
        synchronized(generationLock) { requestedGeneration += 1L }
        handler.removeCallbacks(loopTask)
        handler.post {
            stopInternal("Sketch dihentikan.")
        }
    }

    fun isRunning(): Boolean = running

    fun consoleText(): String = synchronized(logLock) { logLines.joinToString("\n") }

    fun loadSavedSource(context: Context, tab: Int = 1): String {
        val key = if (tab == 2) "sketch_source_2" else "sketch_source"
        val fallback = if (tab == 2) "" else DEFAULT_SKETCH
        return context.getSharedPreferences("noval_3d_workspace", Context.MODE_PRIVATE)
            .getString(key, fallback) ?: fallback
    }

    private fun createIo(): SketchHardwareIo = object : SketchHardwareIo {
        private fun requireValidGpio(pin: Int) {
            if (pin !in 0..39 || pin in 6..11) {
                throw SketchRuntimeException("GPIO$pin tidak tersedia pada ESP32 klasik atau dipakai flash internal.")
            }
        }

        private fun requireOutputGpio(pin: Int) {
            requireValidGpio(pin)
            if (pin in 34..39) {
                throw SketchRuntimeException("GPIO$pin hanya input pada ESP32 klasik; tidak dapat menjadi OUTPUT/PWM.")
            }
        }

        override fun pinMode(pin: Int, mode: String) {
            requireValidGpio(pin)
            val normalized = mode.uppercase()
            if (normalized !in setOf("INPUT", "INPUT_PULLUP", "INPUT_PULLDOWN", "OUTPUT")) {
                throw SketchRuntimeException("Mode pin '$mode' tidak didukung. Gunakan INPUT, INPUT_PULLUP, atau OUTPUT.")
            }
            if (pin in 34..39 && normalized == "OUTPUT") {
                throw SketchRuntimeException("GPIO$pin hanya input pada ESP32 klasik.")
            }
            if (pin in 34..39 && normalized in setOf("INPUT_PULLUP", "INPUT_PULLDOWN")) {
                throw SketchRuntimeException("GPIO$pin tidak memiliki pull-up/pull-down internal pada ESP32 klasik.")
            }
            // Clear stale peripherals and apply the correct default input/output level.
            pwmValues.remove(pin)
            val initialLevel = NovalGpioLogic.initialLevel(normalized)
            if (initialLevel == null) pinValues.remove(pin) else pinValues[pin] = initialLevel
            pinModes[pin] = normalized
            appendLog("GPIO$pin mode $normalized")
        }

        override fun digitalWrite(pin: Int, value: Int) {
            requireValidGpio(pin)
            val level = if (value == 0) 0 else 1
            val mode = pinModes[pin] ?: "INPUT"
            if (mode != "OUTPUT") {
                if (pin in 34..39) {
                    throw SketchRuntimeException("GPIO$pin hanya input; digitalWrite() tidak dapat mengubah level pin.")
                }
                val inputMode = if (level == 1) "INPUT_PULLUP" else "INPUT"
                pinModes[pin] = inputMode
                val initialLevel = NovalGpioLogic.initialLevel(inputMode)
                if (initialLevel == null) pinValues.remove(pin) else pinValues[pin] = initialLevel
                appendLog("GPIO$pin pull-up ${if (level == 1) "AKTIF" else "NONAKTIF"} (pin masih INPUT)")
                return
            }
            // digitalWrite() replaces analogWrite(); never retain a stale duty cycle.
            pwmValues.remove(pin)
            val previous = pinValues[pin] ?: 0
            pinValues[pin] = level
            if (pin == 26) {
                if (level == 1 && previous == 0) {
                    triggerHighAtMicros = simulationClock.micros()
                    ultrasonicTriggerReady = false
                } else if (level == 0 && previous == 1) {
                    val started = triggerHighAtMicros
                    val now = simulationClock.micros()
                    val pulseWidth = if (started == null) 0L else (now - started).coerceAtLeast(0L)
                    ultrasonicTriggerReady = pulseWidth >= 10L
                    triggerHighAtMicros = null
                    appendLog(if (ultrasonicTriggerReady) "HC-SR04 TRIG valid: ${pulseWidth} µs" else "HC-SR04 TRIG terlalu pendek: ${pulseWidth} µs")
                }
            }
            appendLog("GPIO$pin = ${if (level == 0) "LOW" else "HIGH"}")
            publishState()
        }

        override fun digitalRead(pin: Int): Int {
            requireValidGpio(pin)
            return when (pin) {
                33 -> when {
                    pinModes[33] != "INPUT_PULLUP" -> 0
                    preferences?.getBoolean("device_button_connected", false) != true -> 1
                    buttonProvider() -> 0
                    else -> 1
                }
                34 -> 0 // HC-SR04 ECHO is a pulse; use pulseIn(), not an instantaneous digitalRead().
                else -> pinValues[pin] ?: if (pinModes[pin] == "INPUT_PULLUP") 1 else 0
            }
        }

        override fun analogWrite(pin: Int, value: Int) {
            requireOutputGpio(pin)
            val duty = value.coerceIn(0, 255)
            pinModes[pin] = "OUTPUT"
            pwmValues[pin] = duty
            pinValues[pin] = if (duty > 0) 1 else 0
            appendLog("PWM GPIO$pin = $duty/255 (8-bit)")
            publishState()
        }

        override fun analogRead(pin: Int): Int {
            requireValidGpio(pin)
            if (pin == 34) {
                appendLog("GPIO34 dipakai sebagai ECHO digital HC-SR04; gunakan pulseIn().")
                return 0
            }
            if (pin !in setOf(0, 2, 4, 12, 13, 14, 15, 25, 26, 27, 32, 33, 34, 35, 36, 39)) {
                throw SketchRuntimeException("GPIO$pin bukan pin ADC pada model ESP32 klasik NOVAL.")
            }
            return (preferences?.getInt("analog_input_$pin", 0) ?: 0).coerceIn(0, 4095)
        }

        override fun pulseIn(pin: Int, state: Int, timeoutMicros: Long): Long {
            if (pin != 34 || state != 1) return 0L
            val timeout = timeoutMicros.coerceAtLeast(0L)
            if (preferences?.getBoolean("device_sensor_connected", false) != true) {
                appendLog("HC-SR04 tidak terhubung lengkap pada rangkaian 3D; pulseIn() timeout.")
                simulationClock.advanceMicros(timeout)
                return 0L
            }
            if (!ultrasonicTriggerReady) {
                appendLog("HC-SR04 belum menerima pulsa TRIG minimal 10 µs; pulseIn() timeout.")
                simulationClock.advanceMicros(timeout)
                return 0L
            }
            val distanceCm = distanceProvider()
            val airTemperature = preferences?.getFloat(
                "air_temp_c", NovalHcSr04Model.DEFAULT_AIR_TEMPERATURE_C.toFloat()
            )?.toDouble() ?: NovalHcSr04Model.DEFAULT_AIR_TEMPERATURE_C
            ultrasonicTriggerReady = false
            val echoMicros = NovalHcSr04Model.measurePulseMicros(
                distanceCm, airTemperature, timeout
            )
            if (echoMicros == 0L) {
                appendLog("HC-SR04 tidak menerima echo sebelum timeout pada jarak ${distanceCm} cm.")
                simulationClock.advanceMicros(timeout)
                return 0L
            }
            simulationClock.advanceMicros(echoMicros)
            return echoMicros
        }

        override fun serial(text: String, newline: Boolean) {
            serialPending += text
            if (newline) {
                appendLog(serialPending)
                serialPending = ""
            }
        }

        override fun servoWrite(pin: Int, angle: Int) {
            requireOutputGpio(pin)
            val safeAngle = angle.coerceIn(0, 180)
            servoAngles[pin] = safeAngle
            if (pin == 18) servoAngle = safeAngle
            appendLog("SERVO GPIO$pin = $safeAngle°")
            publishState()
        }

        override fun tone(pin: Int, frequency: Int) {
            requireOutputGpio(pin)
            val safeFrequency = frequency.coerceAtLeast(0)
            toneFrequencies[pin] = safeFrequency
            if (pin == 23) buzzer = safeFrequency > 0
            pinModes[pin] = "OUTPUT"
            appendLog("TONE GPIO$pin = $safeFrequency Hz")
            publishState()
        }

        override fun oledPrint(line1: String, line2: String) {
            oled1 = line1.take(20)
            oled2 = line2.take(20)
            lcdDisplay.clear()
            lcdDisplay.setTextSize(1)
            lcdDisplay.setTextColor(1, 0)
            lcdDisplay.setCursor(0, 0)
            lcdDisplay.print(line1, true)
            lcdDisplay.setCursor(0, 16)
            lcdDisplay.print(line2, false)
            lcdBegun = true
            lcdHasFrame = true
            appendLog("OLED: $oled1 | $oled2")
            publishState()
        }

        override fun lcdBegin(width: Int, height: Int, address: Int): Boolean {
            if (address !in 0x08..0x77) throw SketchRuntimeException("Alamat I2C OLED tidak valid: 0x" + address.toString(16))
            if (width != 128 || height != 64) throw SketchRuntimeException("Simulator OLED mendukung resolusi 128x64.")
            lcdDisplay = NovalLcdDisplay(width, height)
            lcdBegun = true
            lcdHasFrame = false
            appendLog("OLED SSD1306 siap: " + width + "x" + height + " @ 0x" + address.toString(16))
            return true
        }

        override fun lcdClear() { lcdDisplay.clear() }
        override fun lcdSetTextSize(size: Int) { lcdDisplay.setTextSize(size) }
        override fun lcdSetTextColor(foreground: Int, background: Int?) {
            lcdDisplay.setTextColor(foreground, background)
        }
        override fun lcdSetCursor(x: Int, y: Int) { lcdDisplay.setCursor(x, y) }
        override fun lcdPrint(value: String, newline: Boolean) { lcdDisplay.print(value, newline) }
        override fun lcdDrawPixel(x: Int, y: Int, color: Int) { lcdDisplay.drawPixel(x, y, color) }
        override fun lcdDrawLine(x0: Int, y0: Int, x1: Int, y1: Int, color: Int) {
            lcdDisplay.drawLine(x0, y0, x1, y1, color)
        }
        override fun lcdDrawRect(x: Int, y: Int, width: Int, height: Int, color: Int, filled: Boolean) {
            lcdDisplay.drawRect(x, y, width, height, color, filled)
        }
        override fun lcdDrawCircle(x: Int, y: Int, radius: Int, color: Int, filled: Boolean) {
            lcdDisplay.drawCircle(x, y, radius, color, filled)
        }
        override fun lcdDrawBitmap(x: Int, y: Int, bytes: IntArray, width: Int, height: Int,
                                    color: Int, background: Int?) {
            lcdDisplay.drawBitmap(x, y, bytes, width, height, color, background)
        }
        override fun lcdDrawXBitmap(x: Int, y: Int, bytes: IntArray, width: Int, height: Int, color: Int) {
            lcdDisplay.drawXBitmap(x, y, bytes, width, height, color)
        }
        override fun lcdFillScreen(color: Int) { lcdDisplay.fillScreen(color) }
        override fun lcdDrawRoundRect(x: Int, y: Int, width: Int, height: Int, radius: Int,
                                      color: Int, filled: Boolean) {
            lcdDisplay.drawRoundRect(x, y, width, height, radius, color, filled)
        }
        override fun lcdDrawTriangle(x0: Int, y0: Int, x1: Int, y1: Int, x2: Int, y2: Int,
                                     color: Int, filled: Boolean) {
            lcdDisplay.drawTriangle(x0, y0, x1, y1, x2, y2, color, filled)
        }
        override fun lcdInvertDisplay(inverted: Boolean) { lcdDisplay.invertDisplay(inverted) }
        override fun lcdFlush() {
            if (lcdBegun) {
                lcdHasFrame = true
                appendLog("OLED frame diperbarui (" + lcdDisplay.width + "x" + lcdDisplay.height + ").")
                publishState()
            }
        }

        override fun delayMillis(milliseconds: Long) {
            val safe = milliseconds.coerceAtLeast(0L)
            simulationClock.advanceMicros(
                if (safe > Long.MAX_VALUE / 1_000L) Long.MAX_VALUE else safe * 1_000L
            )
        }

        override fun delayMicroseconds(microseconds: Long) {
            simulationClock.advanceMicros(microseconds)
        }

        override fun micros(): Long = simulationClock.micros()
    }

    private fun appendLog(message: String) {
        val clean = message.replace("\r", "")
        if (clean.isEmpty()) return
        synchronized(logLock) {
            clean.split("\n").forEach { line ->
                logLines.addLast(line)
                while (logLines.size > 120) logLines.removeFirst()
            }
        }
        preferences?.edit()?.putString("sketch_console", consoleText())?.apply()
    }

    private fun publishState() {
        val led = (pinValues[25] ?: 0) != 0 || (pinValues[27] ?: 0) != 0 ||
            (pwmValues[25] ?: 0) > 0 || (pwmValues[27] ?: 0) > 0
        val json = JSONObject()
            .put("running", running)
            .put("led", led)
            .put("buzzer", buzzer || (pinValues[23] ?: 0) != 0)
            .put("servo", servoAngle)
            .put("oled1", oled1)
            .put("oled2", oled2)
            .put("lcdEnabled", lcdBegun && lcdHasFrame)
            .put("lcdWidth", lcdDisplay.width)
            .put("lcdHeight", lcdDisplay.height)
            .put("lcdFrame", if (lcdBegun && lcdHasFrame) lcdDisplay.toBase64() else "")
            .put("gpio", JSONObject(pinValues.mapKeys { it.key.toString() }))
            .put("pwm", JSONObject(pwmValues.mapKeys { it.key.toString() }))
            .put("pinModes", JSONObject(pinModes.mapKeys { it.key.toString() }))
            .put("servoByPin", JSONObject(servoAngles.mapKeys { it.key.toString() }))
            .put("toneHz", JSONObject(toneFrequencies.mapKeys { it.key.toString() }))
            .put("pwmResolutionBits", NovalPwmModel.RESOLUTION_BITS)
            .put("pwmMaxDuty", NovalPwmModel.MAX_DUTY)
            .put("virtualMicros", simulationClock.micros())
            .put("ultrasonicTriggerReady", ultrasonicTriggerReady)
        val p = preferences ?: return
        val revision = p.getLong("sketch_revision", 0L) + 1L
        p.edit().putString("sketch_live_state", json.toString())
            .putLong("sketch_revision", revision)
            .putBoolean("sketch_running", running)
            .putString("sketch_console", consoleText())
            .apply()
    }

    private fun stopInternal(message: String) {
        running = false
        handler.removeCallbacks(loopTask)
        pinValues.keys.toList().forEach { pinValues[it] = 0 }
        pwmValues.keys.toList().forEach { pwmValues[it] = 0 }
        servoAngles.keys.toList().forEach { servoAngles[it] = 0 }
        toneFrequencies.keys.toList().forEach { toneFrequencies[it] = 0 }
        pinValues[26] = 0
        triggerHighAtMicros = null
        ultrasonicTriggerReady = false
        servoAngle = 0
        buzzer = false
        appendLog(message)
        publishState()
        val status = if (message.contains("ERROR", ignoreCase = true)) {
            "ERROR • " + message.take(150)
        } else {
            "STOPPED • " + message.take(150)
        }
        preferences?.edit()?.putString("sketch_runtime_status", status)
            ?.putBoolean("sketch_running", false)?.apply()
    }

    const val DEFAULT_SKETCH = """// NOVAL Arduino Sketch • ESP32 DevKit
// Contoh sketch ESP32: HC-SR04 mengendalikan LED, buzzer dan servo.
// Untuk ESP32 fisik, instal library ESP32Servo dan pilih board yang sesuai.

#include <ESP32Servo.h>

Servo myServo;
const int TRIG_PIN = 26;
const int ECHO_PIN = 34;
const int LED_PIN = 25;
const int BUZZER_PIN = 23;
const int SERVO_PIN = 18;

unsigned long duration = 0;
int distanceCm = 0;

void setup() {
  Serial.begin(115200);
  pinMode(TRIG_PIN, OUTPUT);
  pinMode(ECHO_PIN, INPUT);
  pinMode(LED_PIN, OUTPUT);
  pinMode(BUZZER_PIN, OUTPUT);
  myServo.attach(SERVO_PIN);
  digitalWrite(LED_PIN, LOW);
  digitalWrite(BUZZER_PIN, LOW);
}

void loop() {
  digitalWrite(TRIG_PIN, LOW);
  delayMicroseconds(2);
  digitalWrite(TRIG_PIN, HIGH);
  delayMicroseconds(10);
  digitalWrite(TRIG_PIN, LOW);

  duration = pulseIn(ECHO_PIN, HIGH, 30000);
  if (duration == 0) {
    distanceCm = 400; // No echo / sensor disconnected: treat as clear path.
  } else {
    distanceCm = duration * 0.034 / 2;
  }

  Serial.print("Jarak: ");
  Serial.print(distanceCm);
  Serial.println(" cm");

  if (distanceCm < 20) {
    digitalWrite(LED_PIN, HIGH);
    digitalWrite(BUZZER_PIN, HIGH);
    myServo.write(90);
  } else {
    digitalWrite(LED_PIN, LOW);
    digitalWrite(BUZZER_PIN, LOW);
    myServo.write(0);
  }
  delay(150);
}
"""
}
