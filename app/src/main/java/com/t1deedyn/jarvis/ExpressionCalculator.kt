package com.t1deedyn.jarvis

/**
 * Small, non-evaluating arithmetic parser for voice calculator commands.
 * Supports +, -, *, /, %, unary signs and parentheses.
 */
object ExpressionCalculator {

    fun evaluate(source: String): Double? {
        val input = source.replace(" ", "")
        if (input.isBlank() || input.any { it !in "0123456789.+-*/()%" }) return null

        return try {
            class Parser(private val text: String) {
                private var position = 0

                fun parse(): Double {
                    val result = expression()
                    if (position != text.length || !result.isFinite()) {
                        throw IllegalArgumentException("Invalid expression")
                    }
                    return result
                }

                private fun expression(): Double {
                    var value = term()
                    while (position < text.length && (text[position] == '+' || text[position] == '-')) {
                        val operator = text[position++]
                        val next = term()
                        value = if (operator == '+') value + next else value - next
                    }
                    return value
                }

                private fun term(): Double {
                    var value = factor()
                    while (position < text.length && (text[position] == '*' || text[position] == '/' || text[position] == '%')) {
                        val operator = text[position++]
                        val next = factor()
                        if ((operator == '/' || operator == '%') && next == 0.0) {
                            throw IllegalArgumentException("Division by zero")
                        }
                        value = when (operator) {
                            '*' -> value * next
                            '/' -> value / next
                            else -> value % next
                        }
                    }
                    return value
                }

                private fun factor(): Double {
                    if (position < text.length && text[position] == '-') {
                        position++
                        return -factor()
                    }
                    if (position < text.length && text[position] == '+') {
                        position++
                        return factor()
                    }
                    if (position < text.length && text[position] == '(') {
                        position++
                        val value = expression()
                        if (position >= text.length || text[position++] != ')') {
                            throw IllegalArgumentException("Missing closing parenthesis")
                        }
                        return value
                    }

                    val start = position
                    while (position < text.length && (text[position].isDigit() || text[position] == '.')) {
                        position++
                    }
                    if (start == position) throw IllegalArgumentException("Number expected")
                    return text.substring(start, position).toDouble()
                }
            }

            Parser(input).parse()
        } catch (_: Exception) {
            null
        }
    }
}
