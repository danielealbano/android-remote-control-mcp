package com.danielealbano.androidremotecontrolmcp.mcp.tools

/** `place_call`, `answer_call`, `reject_call` and `end_call`: server-made results, each needing `confirm`. */
internal fun callActionTools(context: CallToolContext): List<CallTool> =
    listOf(placeTool(context), answerTool(context), rejectTool(context), endTool(context))

/** The number goes to Android as given; a present `account_id` is a positive integer compared as a `Long`. */
private fun placeTool(context: CallToolContext) =
    CallTool(CallToolNames.PLACE, CallToolDescriptions.place(context.prefix), CallToolSchemas.place) { arguments ->
        context.keyed(CallToolNames.PLACE, arguments) { values, markStarted ->
            val reader = ContactArgumentReader(values)
            context.requireConfirm(reader)
            val number = reader.requireString("number")
            if (number.isBlank()) ContactArgumentReader.invalid("number", "must not be blank")
            val accountId = if ("account_id" in values) reader.requireId("account_id") else null
            val speaker = reader.optionalBoolean("speaker") ?: false
            val status = context.unwrap(context.manager.placeCall(number, accountId, speaker, markStarted))
            McpToolUtils.textResult(CallToolJson.status(status, context.prefix).toString())
        }
    }

private fun answerTool(context: CallToolContext) =
    CallTool(CallToolNames.ANSWER, CallToolDescriptions.answer(context.prefix), CallToolSchemas.answer) {
        context.requireConfirm(ContactArgumentReader(context.strict(it)))
        val status = context.unwrap(context.manager.answer())
        McpToolUtils.textResult(CallToolJson.status(status, context.prefix).toString())
    }

private fun rejectTool(context: CallToolContext) =
    CallTool(CallToolNames.REJECT, CallToolDescriptions.reject(), CallToolSchemas.reject) {
        context.requireConfirm(ContactArgumentReader(context.strict(it)))
        val status = context.unwrap(context.manager.reject())
        McpToolUtils.textResult(CallToolJson.status(status, context.prefix).toString())
    }

private fun endTool(context: CallToolContext) =
    CallTool(CallToolNames.END, CallToolDescriptions.end(context.prefix), CallToolSchemas.end) {
        context.requireConfirm(ContactArgumentReader(context.strict(it)))
        val status = context.unwrap(context.manager.end())
        McpToolUtils.textResult(CallToolJson.status(status, context.prefix).toString())
    }
