package com.jeffarese.rexmobile.acp

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class AcpQuestionsTest {
    private fun field(json: String) = Json.parseToJsonElement(json).jsonObject

    @Test fun multiSelectKeepsOrderAndEnforcesLimits() {
        val f = field("""{"key":"tags","type":"array","minItems":2,"maxItems":2,
            "options":[{"value":"a"},{"value":"b"},{"value":"c"}]}""")
        val a = JsonPrimitive("a")
        val b = JsonPrimitive("b")
        val c = JsonPrimitive("c")
        val first = toggleAnswer(f, null, b)
        assertThrows(FormIssue::class.java) { validateAnswers(listOf(f), mapOf("tags" to first!!), true) }
        val both = toggleAnswer(f, first, a)!!
        assertEquals(JsonArray(listOf(b, a)), validateAnswers(listOf(f), mapOf("tags" to both), true)["tags"])
        val extra = toggleAnswer(f, both, c)!!
        assertThrows(FormIssue::class.java) { validateAnswers(listOf(f), mapOf("tags" to extra), true) }
        assertEquals(first, toggleAnswer(f, both, a))
        assertNull(toggleAnswer(f, first, b))
    }

    @Test fun codexNoteCanSupplyOtherAndNeverSendsUnexpectedFields() {
        val fields = listOf(
            field("""{"type":"string","key":"theme","noteKey":"detail","other":"Other",
                "required":true,"options":[{"value":"dark"},{"value":"Other"}]}"""),
            field("""{"type":"string","key":"detail","companion":"theme","maxLength":1}"""),
        )
        val input = mapOf("detail" to JsonPrimitive("🌿"), "bogus" to JsonPrimitive(true))
        assertEquals(field("""{"theme":"Other","detail":"🌿"}"""), validateAnswers(fields, input, true))
        assertThrows(FormIssue::class.java) { validateAnswers(fields, emptyMap(), true) }
        val err = assertThrows(FormIssue::class.java) {
            validateAnswers(fields, mapOf("detail" to JsonPrimitive("too long")), true)
        }
        assertEquals("theme", err.field)
    }

    @Test fun numbersAndBooleansRemainTyped() {
        val fields = listOf(
            field("""{"type":"integer","key":"count","minimum":1,"maximum":3}"""),
            field("""{"type":"number","key":"progress","minimum":0.5}"""),
            field("""{"type":"boolean","key":"share"}"""),
        )
        val input = mapOf("count" to JsonPrimitive("3"), "progress" to JsonPrimitive("1.2"), "share" to JsonPrimitive(false))
        assertEquals(field("""{"count":3,"progress":1.2,"share":false}"""), validateAnswers(fields, input, true))
        for (invalid in listOf("0", "4", "1.5", "NaN", "Infinity")) {
            assertThrows(FormIssue::class.java) { validateAnswers(fields, input + ("count" to JsonPrimitive(invalid)), true) }
        }
        assertThrows(FormIssue::class.java) { validateAnswers(fields, emptyMap(), true) }
    }
}
