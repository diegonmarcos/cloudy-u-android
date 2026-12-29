package com.diegonmarcos.superapp.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2463 parity: the kotlinx readers answer as org.json did, and the groups file keeps every field both ways. */
class AiJsonTest {
    private val text = """{"s":"a\/b","n":12,"d":1.9,"ns":"12","t":true,"ts":"TRUE","o":{"k":1},"z":null}"""

    @Test fun readersAnswerAsOrgJson() {
        val old = JSONObject(text)
        val new = aiObject(text)
        for (k in listOf("s", "n", "d", "ns", "t", "ts", "o", "missing")) {
            assertEquals(k, old.optString(k, "f"), new.optString(k, "f"))
            assertEquals(k, old.optInt(k, 7), new.optInt(k, 7))
            assertEquals(k, old.optBoolean(k, false), new.optBoolean(k, false))
        }
        // Android's org.json (not the Maven one this suite runs) prints a JSON null as "null"
        assertEquals("null", new.optString("z"))
    }

    @Test fun theOldGroupsFileReadsAndTheNewOneHoldsTheSameFields() {
        val old = """{"groups":[{"id":"g1","name":"A\/B","collapsed":true}],"members":{"s1":"g1"},"archived":["s2"]}"""
        var disk = old
        val groups = AiSessionGroups({ disk }, { disk = it })
        assertEquals(listOf(AiSessionGroup("g1", "A/B", true)), groups.groups)
        assertEquals("g1", groups.groupOf("s1"))
        groups.toggle("g1"); groups.toggle("g1")
        assertEquals(JSONObject(old).toString(), JSONObject(disk).toString())
    }
}
