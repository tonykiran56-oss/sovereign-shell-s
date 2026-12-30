package com.example.engine

import com.example.actions.DeviceToolAllowlist
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.ToolException
import com.google.ai.edge.litertlm.ToolProvider
import com.google.ai.edge.litertlm.tool

/**
 * Thin LiteRT-LM 0.20.0 adapter bridging [DeviceToolAllowlist.TOOL_SCHEMA_JSONS]
 * into non-executing `OpenApiTool` providers.
 *
 * Kept separate from `DeviceToolAllowlist` so pure validation and guardrails never depend
 * on LiteRT-LM runtime classes.
 *
 * Defense-in-depth: `execute()` ALWAYS throws [ToolException], complementing
 * `ConversationConfig(automaticToolCalling = false)`.
 */
object LiteRtToolBridge {

    internal fun openApiTools(): List<OpenApiTool> = DeviceToolAllowlist.TOOL_SCHEMA_JSONS.map { schema ->
        object : OpenApiTool {
            override fun getToolDescriptionJsonString(): String = schema
            override fun execute(paramsJsonString: String): String {
                throw ToolException("Требуется подтверждение пользователя.")
            }
        }
    }

    fun toolProviders(): List<ToolProvider> = openApiTools().map { tool(it) }
}
