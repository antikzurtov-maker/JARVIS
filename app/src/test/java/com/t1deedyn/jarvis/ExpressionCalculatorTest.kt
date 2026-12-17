package com.t1deedyn.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExpressionCalculatorTest {

    @Test
    fun respectsOperatorPrecedence() {
        assertEquals(14.0, ExpressionCalculator.evaluate("2+3*4")!!, 0.0001)
    }

    @Test
    fun supportsParenthesesAndUnarySigns() {
        assertEquals(-12.0, ExpressionCalculator.evaluate("-(2+4)*2")!!, 0.0001)
    }

    @Test
    fun rejectsDivisionByZero() {
        assertNull(ExpressionCalculator.evaluate("10/0"))
    }

    @Test
    fun rejectsUnexpectedCharacters() {
        assertNull(ExpressionCalculator.evaluate("2+system.exit()"))
    }

    @Test
    fun supportsRemainder() {
        assertEquals(1.0, ExpressionCalculator.evaluate("10%3")!!, 0.0001)
    }
}
