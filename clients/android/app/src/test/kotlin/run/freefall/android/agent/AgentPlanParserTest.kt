package run.freefall.android.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentPlanParserTest {
    @Test
    fun acceptsOnlyOneBoundedActionAndStatus() {
        val plan = AgentPlanParser.parse(
            """{"actions":[{"type":"tap","x":12.5,"y":48}],"done":false,"status":"Opening settings"}""",
        )
        assertEquals(listOf(AgentAction.Tap(12.5f, 48f)), plan.actions)
        assertFalse(plan.done)
        assertEquals("Opening settings", plan.status)
    }

    @Test
    fun acceptsDoneWithoutActions() {
        val plan = AgentPlanParser.parse("""{"actions":[],"done":true,"status":"Finished"}""")
        assertTrue(plan.done)
        assertTrue(plan.actions.isEmpty())
    }

    @Test
    fun rejectsMultipleActionsAndInvalidActionData() {
        assertInvalid("""{"actions":[{"type":"back"},{"type":"home"}]}""")
        assertInvalid("""{"actions":[{"type":"tap","x":1e100,"y":1}]}""")
        assertInvalid("""{"actions":[{"type":"scroll","direction":"diagonal"}]}""")
        assertInvalid("""{"actions":[{"type":"type","text":""}]}""")
        assertInvalid("""{"actions":[{"type":"open_app","package":"not a package"}]}""")
        assertInvalid("""{"actions":[{"type":"shell","command":"id"}]}""")
    }

    @Test
    fun acceptsFencedJsonButBoundsStatus() {
        val status = "x".repeat(500)
        val plan = AgentPlanParser.parse("```json\n{\"actions\":[],\"status\":\"$status\"}\n```")
        assertEquals(240, plan.status.length)
    }

    private fun assertInvalid(input: String) {
        assertTrue("Expected parser to reject: $input", runCatching { AgentPlanParser.parse(input) }.isFailure)
    }
}
