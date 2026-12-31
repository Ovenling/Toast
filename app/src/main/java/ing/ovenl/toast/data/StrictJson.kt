package ing.ovenl.toast.data

/** Syntax/unique-member preflight before JsonElement can discard duplicate members.
 * Iterative: no extra feature-size/depth limits and no recursive parser stack. Never repairs input.
 * Member identity is the decoded string, so escaped-equivalent keys collide too.
 */
internal object StrictJson {
    fun validate(source: String) = Scanner(source).validate()

    private enum class State { FirstKey, Key, Colon, ObjectValue, FirstElement, Element, AfterValue }
    private class Container(val objectMembers: MutableSet<String>?, var state: State)

    private class Scanner(private val source: String) {
        private var cursor = 0
        private val containers = ArrayDeque<Container>()
        fun validate() {
            value()
            while (containers.isNotEmpty()) {
                whitespace()
                val container = containers.last()
                when (container.state) {
                    State.FirstKey -> if (take('}')) containers.removeLast() else key(container)
                    State.Key -> key(container)
                    State.Colon -> { expect(':'); container.state = State.ObjectValue }
                    State.ObjectValue -> { container.state = State.AfterValue; value() }
                    State.FirstElement -> if (take(']')) containers.removeLast() else {
                        container.state = State.AfterValue; value()
                    }
                    State.Element -> { container.state = State.AfterValue; value() }
                    State.AfterValue -> {
                        if (take(if (container.objectMembers != null) '}' else ']')) containers.removeLast()
                        else {
                            expect(',')
                            container.state = if (container.objectMembers != null) State.Key else State.Element
                        }
                    }
                }
            }
            whitespace()
            if (cursor != source.length) invalid()
        }
        private fun key(container: Container) {
            val key = string()
            if (!container.objectMembers!!.add(key)) invalid()
            container.state = State.Colon
        }
        private fun value() {
            whitespace()
            when (peek()) {
                '{' -> { cursor++; containers.addLast(Container(HashSet(), State.FirstKey)) }
                '[' -> { cursor++; containers.addLast(Container(null, State.FirstElement)) }
                '"' -> string()
                't' -> literal("true")
                'f' -> literal("false")
                'n' -> literal("null")
                '-', in '0'..'9' -> number()
                else -> invalid()
            }
        }
        private fun string(): String {
            expect('"')
            val decoded = StringBuilder()
            while (cursor < source.length) {
                when (val char = source[cursor++]) {
                    '"' -> return decoded.toString().also { StorageCodec.validateText(it) }
                    '\\' -> {
                        if (cursor == source.length) invalid()
                        when (val escape = source[cursor++]) {
                            '"', '\\', '/' -> decoded.append(escape)
                            'b' -> decoded.append('\b')
                            'f' -> decoded.append('\u000C')
                            'n' -> decoded.append('\n')
                            'r' -> decoded.append('\r')
                            't' -> decoded.append('\t')
                            'u' -> {
                                var code = 0
                                repeat(4) {
                                    if (cursor == source.length) invalid()
                                    val hex = source[cursor++]
                                    val digit = when (hex) {
                                        in '0'..'9' -> hex - '0'
                                        in 'a'..'f' -> hex - 'a' + 10
                                        in 'A'..'F' -> hex - 'A' + 10
                                        else -> invalid()
                                    }
                                    code = code * 16 + digit
                                }
                                decoded.append(code.toChar())
                            }
                            else -> invalid()
                        }
                    }
                    else -> {
                        if (char < ' ') invalid()
                        decoded.append(char)
                    }
                }
            }
            invalid()
        }
        private fun number() {
            take('-')
            if (!take('0')) {
                if (peek() !in '1'..'9') invalid()
                digits()
            }
            if (take('.')) {
                if (peek() !in '0'..'9') invalid()
                digits()
            }
            if (take('e') || take('E')) {
                if (!take('+')) take('-')
                if (peek() !in '0'..'9') invalid()
                digits()
            }
        }
        private fun digits() { while (peek() in '0'..'9') cursor++ }
        private fun literal(value: String) {
            if (!source.startsWith(value, cursor)) invalid()
            cursor += value.length
        }
        private fun whitespace() {
            while (peek() == ' ' || peek() == '\t' || peek() == '\r' || peek() == '\n') cursor++
        }
        private fun peek(): Char? = source.getOrNull(cursor)
        private fun take(char: Char): Boolean = if (peek() == char) { cursor++; true } else false
        private fun expect(char: Char) { if (!take(char)) invalid() }
        private fun invalid(): Nothing = throw StorageException(StorageError.CorruptData)
    }
}
