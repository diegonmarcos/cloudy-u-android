package com.diegonmarcos.cloudtoolssmallllms.data

/** What a Retrieval step does with its input: the first paragraph is the question, every later paragraph one passage. */
object Retrieval {
    fun split(text: String): Pair<String, List<String>> {
        val parts = text.trim().split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
        return (parts.firstOrNull() ?: "") to parts.drop(1)
    }

    fun join(question: String, passages: List<String>): String = (listOf(question) + passages).joinToString("\n\n")
}
