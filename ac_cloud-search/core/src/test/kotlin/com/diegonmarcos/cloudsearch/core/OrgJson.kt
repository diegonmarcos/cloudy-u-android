package com.diegonmarcos.cloudsearch.core

import org.json.JSONArray
import org.json.JSONObject

// #2463 the suite builds and edits declarations with org.json; these hand them to the code as the kotlinx values it reads.
fun SearchConfig.Companion.parse(o: JSONObject): SearchConfig = parse(o.toString())
fun SearchConfig.Companion.withAgents(search: JSONObject, catalog: JSONObject?): JSONObject = JSONObject(withAgents(search.toString(), catalog?.toString()))
fun CgcConfig.Companion.parse(o: JSONObject): CgcConfig = parse(parseObject(o.toString()))
fun ResearchConfig.Companion.parse(o: JSONObject): ResearchConfig = parse(parseObject(o.toString()))
fun Things.config(o: JSONObject): Things.Config = config(parseObject(o.toString()))
fun McpClient.call(tool: String, args: JSONObject): McpReply = call(tool, parseObject(args.toString()))
fun Chat.toolsBody(model: String, messages: JSONArray, tools: List<Chat.ToolSpec>): String = toolsBody(model, parseArray(messages.toString()), tools)
