package com.sealbook.app

import com.sealbook.app.ui.home.greeting
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeGreetingTest {
    @Test
    fun aChosenNameFollowsTheGreeting() {
        assertEquals("Good morning, Ada", greeting(9, "Ada"))
        assertEquals("Good morning", greeting(9, null))
    }

    @Test
    fun greetingFollowsTheHour() {
        assertEquals("Good evening", greeting(4))
        assertEquals("Good morning", greeting(5))
        assertEquals("Good morning", greeting(11))
        assertEquals("Good afternoon", greeting(12))
        assertEquals("Good afternoon", greeting(17))
        assertEquals("Good evening", greeting(18))
    }
}
