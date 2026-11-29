package cn.com.omnimind.bot.webchat

import cn.com.omnimind.bot.agent.runtime.NA_AGENT_ID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.selects.select

/** WebChat creates a local conversation before the first cloud session is bound. */
internal suspend fun startWebNaPrompt(
    scope: CoroutineScope,
    taskId: String,
    arguments: Map<String, Any?>,
    firstUpdate: Deferred<Unit>,
    call: suspend (String, Map<String, Any?>) -> Map<String, Any?>,
    bind: (String) -> Unit,
    finish: suspend (String?) -> Unit,
): Map<String, Any?> {
    val target = mapOf("agentId" to NA_AGENT_ID, "conversationId" to arguments.getValue("conversationId"))
    // session/load restores the binding or reserves one for this local conversation.
    val loaded = call("session/load", target)
    val sessionId = (loaded["sessionId"] as? String)
        ?.takeIf(String::isNotBlank) ?: error("Na did not return a session")
    val waiting = (loaded["thread"] as? Map<*, *>)?.get("awaitingMaterial") as? Map<*, *>
    val expectation = (waiting?.get("runId") as? String)?.let { mapOf("expectedWaitRunId" to it) }.orEmpty()
    bind(sessionId)
    val identity = mapOf("threadId" to sessionId, "sessionId" to sessionId, "turnId" to taskId)
    val prompt = scope.async {
        val result = try {
            call("session/prompt", arguments + expectation + mapOf(
                "sessionId" to sessionId, "requestId" to taskId, "userMessageId" to "$taskId-user",
            ))
        } catch (error: Exception) {
            finish(error.message ?: "Na 任务执行失败")
            throw error
        }
        val failure = result["error"]?.toString()
            ?: "Na 任务执行失败".takeIf { result["stopReason"] == "error" }
        finish(failure)
        result + ("completed" to true)
    }
    // A real update on this turn acknowledges the running task. The pending
    // session/prompt result still owns completion and final history.
    return select {
        prompt.onAwait { it }
        firstUpdate.onAwait { identity }
    }
}
