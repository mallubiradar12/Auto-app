package com.example.agent

import com.example.services.SaarthiAccessibilityService
import com.example.services.TaskControlBus
import kotlinx.coroutines.delay
import org.json.JSONObject

data class AutonomousStepDecision(
    val thought: String,
    val action: String,
    val paramA: String,
    val paramB: String,
    val statusLabel: String,
    val questionOptions: List<String> = emptyList(),
)

data class AutonomousTaskResult(
    val completed: Boolean,
    val needsUserAction: Boolean,
    val summary: String,
    val steps: List<String>,
    val questionOptions: List<String> = emptyList(),
    val actionHint: String? = null,
    val returnedBack: Boolean = false,
)

/**
 * Multi-step screen automation loop:
 * Observe screen -> Plan next safe step -> Execute -> Wait for settle -> Verify -> Notify start & end.
 *
 * Strictly enforces SafetyGuard (pauses on banking/payment apps, blocks credentials,
 * and never taps Pay/Buy/Delete). For YouTube downloads, operates only the official
 * YouTube app UI and reports honestly if Premium, quality choice, or sign-in is required.
 */
class AutonomousTaskRunner(
    private val agentTools: AgentTools,
    private val aiEngine: AiAgentEngine,
) {
    suspend fun run(
        goal: String,
        targetApp: String,
        returnWhenDone: Boolean,
        languageCode: String,
        onStarted: (String) -> Unit,
        onProgress: (stepIndex: Int, maxSteps: Int, statusLabel: String, executedSteps: List<String>) -> Unit,
        onFinished: (AutonomousTaskResult) -> Unit,
    ): AutonomousTaskResult {
        val executedSteps = mutableListOf<String>()
        val svc = SaarthiAccessibilityService.instance
        if (svc == null) {
            val missing = AutonomousTaskResult(
                completed = false,
                needsUserAction = true,
                summary = "To open apps, search, tap buttons, and finish tasks automatically, please enable Screen access (Accessibility) in Settings → Permissions.",
                steps = listOf("Checked Screen access: currently OFF"),
                actionHint = "open_permissions",
            )
            onFinished(missing)
            return missing
        }

        val startMsg = if (targetApp.isNotBlank()) {
            "Started task in $targetApp: $goal"
        } else {
            "Started task: $goal"
        }
        executedSteps.add(startMsg)
        onStarted(startMsg)

        // Optional fast initial launch when user named a target app (e.g. YouTube)
        val cleanApp = targetApp.trim()
        val ytQuery = extractYouTubeSearchQuery(goal, cleanApp)
        if (ytQuery != null) {
            onProgress(1, MAX_STEPS, "Searching YouTube for \"$ytQuery\"…", executedSteps)
            val openRes = agentTools.execute("youtube_search", mapOf("query" to ytQuery))
            executedSteps.add("youtube_search: ${openRes.summary}")
            delay(1800L)
        } else if (cleanApp.isNotBlank()) {
            onProgress(1, MAX_STEPS, "Opening $cleanApp…", executedSteps)
            val openRes = agentTools.execute("open_app", mapOf("app" to cleanApp))
            executedSteps.add("open_app: ${openRes.summary}")
            if (!openRes.success && openRes.requiresUserConfirmation) {
                val paused = AutonomousTaskResult(
                    completed = false,
                    needsUserAction = true,
                    summary = openRes.summary,
                    steps = executedSteps,
                    actionHint = openRes.actionHint,
                )
                onFinished(paused)
                return paused
            }
            delay(1500L)
        }

        var returnedAlready = false
        for (step in 1..MAX_STEPS) {
            // Honor Pause button from notification, mini-bar, or floating bubble
            while (TaskControlBus.isPaused.value) {
                onProgress(step, MAX_STEPS, "Paused — tap Resume to continue", executedSteps)
                delay(400L)
            }

            // Immediate safety check before reading or acting on screen
            val snap = SaarthiAccessibilityService.state.value
            if (snap.pausedForSafety) {
                val msg = "Paused for safety: banking or payment app detected (${snap.activePackage}). Please finish this step yourself."
                executedSteps.add(msg)
                val res = AutonomousTaskResult(false, true, msg, executedSteps)
                onFinished(res)
                return res
            }

            val screenSummary = svc.formatScreenSummary()
            if (screenSummary.startsWith("PAUSED_FOR_PAYMENT_SAFETY")) {
                executedSteps.add(screenSummary)
                val res = AutonomousTaskResult(false, true, screenSummary, executedSteps)
                onFinished(res)
                return res
            }

            val decision = aiEngine.planNextAutonomousStep(
                goal = goal,
                targetApp = cleanApp,
                returnWhenDone = returnWhenDone,
                languageCode = languageCode,
                screenSummary = screenSummary,
                executedSteps = executedSteps,
                stepNumber = step,
                maxSteps = MAX_STEPS,
            )

            val label = decision.statusLabel.ifBlank { decision.thought.ifBlank { "Step $step" } }
            onProgress(step, MAX_STEPS, label, executedSteps)

            when (decision.action.lowercase().trim()) {
                "done" -> {
                    if (returnWhenDone && !returnedAlready) {
                        agentTools.execute("return_to_saarthi", emptyMap())
                        executedSteps.add("return_to_saarthi: Returned back to Saarthi.")
                        returnedAlready = true
                    }
                    val finalSummary = decision.paramA.ifBlank { decision.thought.ifBlank { "Task completed." } }
                    executedSteps.add("Completed: $finalSummary")
                    val res = AutonomousTaskResult(true, false, finalSummary, executedSteps, returnedBack = returnedAlready)
                    onFinished(res)
                    return res
                }

                "ask_user" -> {
                    if (returnWhenDone && !returnedAlready) {
                        agentTools.execute("return_to_saarthi", emptyMap())
                        executedSteps.add("return_to_saarthi: Returned to Saarthi for your confirmation.")
                        returnedAlready = true
                    }
                    val question = decision.paramA.ifBlank { decision.thought.ifBlank { "Please check the screen and confirm this step." } }
                    executedSteps.add("Paused for user: $question")
                    val res = AutonomousTaskResult(
                        completed = false,
                        needsUserAction = true,
                        summary = question,
                        steps = executedSteps,
                        questionOptions = decision.questionOptions,
                        returnedBack = returnedAlready,
                    )
                    onFinished(res)
                    return res
                }

                "return_to_saarthi" -> {
                    val outcome = agentTools.execute("return_to_saarthi", emptyMap())
                    executedSteps.add("return_to_saarthi: ${outcome.summary}")
                    returnedAlready = outcome.success
                    val finalSummary = decision.paramA.ifBlank { decision.thought.ifBlank { "Finished task and returned to Saarthi." } }
                    val res = AutonomousTaskResult(true, false, finalSummary, executedSteps, returnedBack = returnedAlready)
                    onFinished(res)
                    return res
                }

                "wait" -> {
                    val waitMs = decision.paramA.toLongOrNull()?.coerceIn(400L, 4_000L) ?: 1_200L
                    executedSteps.add("wait: Waited ${waitMs}ms for screen to update.")
                    delay(waitMs)
                }

                "open_app" -> {
                    val outcome = agentTools.execute("open_app", mapOf("app" to decision.paramA))
                    executedSteps.add("open_app(${decision.paramA}): ${outcome.summary}")
                    if (!outcome.success && outcome.requiresUserConfirmation) {
                        val res = AutonomousTaskResult(false, true, outcome.summary, executedSteps)
                        onFinished(res)
                        return res
                    }
                    delay(1400L)
                }

                "youtube_search" -> {
                    val outcome = agentTools.execute("youtube_search", mapOf("query" to decision.paramA))
                    executedSteps.add("youtube_search(${decision.paramA}): ${outcome.summary}")
                    delay(1600L)
                }

                "tap_node" -> {
                    val outcome = agentTools.execute("tap_node", mapOf("node_id" to decision.paramA))
                    executedSteps.add("tap_node(${decision.paramA}): ${outcome.summary}")
                    delay(1100L)
                }

                "tap_text" -> {
                    val outcome = agentTools.execute("tap_text", mapOf("text" to decision.paramA))
                    executedSteps.add("tap_text(${decision.paramA}): ${outcome.summary}")
                    if (outcome.requiresUserConfirmation) {
                        if (returnWhenDone && !returnedAlready) {
                            agentTools.execute("return_to_saarthi", emptyMap())
                            returnedAlready = true
                        }
                        val res = AutonomousTaskResult(false, true, outcome.summary, executedSteps, returnedBack = returnedAlready)
                        onFinished(res)
                        return res
                    }
                    delay(1100L)
                }

                "input_text" -> {
                    val outcome = agentTools.execute(
                        "input_text",
                        mapOf("node_id" to decision.paramA, "text" to decision.paramB),
                    )
                    executedSteps.add("input_text: ${outcome.summary}")
                    delay(600L)
                }

                "submit_search" -> {
                    val outcome = agentTools.execute("submit_search", emptyMap())
                    executedSteps.add("submit_search: ${outcome.summary}")
                    delay(1400L)
                }

                "scroll_screen" -> {
                    val dir = decision.paramA.ifBlank { "down" }
                    val outcome = agentTools.execute("scroll_screen", mapOf("direction" to dir))
                    executedSteps.add("scroll_screen($dir): ${outcome.summary}")
                    delay(900L)
                }

                "system_key" -> {
                    val key = decision.paramA.ifBlank { "back" }
                    val outcome = agentTools.execute("system_key", mapOf("key" to key))
                    executedSteps.add("system_key($key): ${outcome.summary}")
                    delay(800L)
                }

                else -> {
                    executedSteps.add("Stopped: unsupported action '${decision.action}'.")
                    break
                }
            }
        }

        if (returnWhenDone && !returnedAlready) {
            agentTools.execute("return_to_saarthi", emptyMap())
            executedSteps.add("return_to_saarthi: Returned back to Saarthi.")
            returnedAlready = true
        }
        val fallbackSummary = "Reached the $MAX_STEPS-step limit while working on \"$goal\". Check the screen to finish the last step, or ask me to continue."
        val res = AutonomousTaskResult(
            completed = false,
            needsUserAction = true,
            summary = fallbackSummary,
            steps = executedSteps,
            returnedBack = returnedAlready,
        )
        onFinished(res)
        return res
    }

    companion object {
        const val MAX_STEPS = 10

        fun parseAutonomousDecision(raw: String): AutonomousStepDecision {
            val cleaned = raw.trim()
                .removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            val jsonStr = if (start in 0 until end) cleaned.substring(start, end + 1) else cleaned
            val obj = runCatching { JSONObject(jsonStr) }.getOrNull()
                ?: return AutonomousStepDecision(
                    thought = raw.take(180),
                    action = "ask_user",
                    paramA = raw.take(260).ifBlank { "Could not read the next screen step. Please check the screen." },
                    paramB = "",
                    statusLabel = "Needs your confirmation",
                )
            val optsArr = obj.optJSONArray("questionOptions")
            val opts = if (optsArr != null) {
                (0 until optsArr.length()).mapNotNull { optsArr.optString(it).takeIf(String::isNotBlank) }.take(4)
            } else emptyList()
            return AutonomousStepDecision(
                thought = obj.optString("thought", ""),
                action = obj.optString("action", "ask_user").lowercase().trim(),
                paramA = obj.optString("paramA", ""),
                paramB = obj.optString("paramB", ""),
                statusLabel = obj.optString("statusLabel", ""),
                questionOptions = opts,
            )
        }

        fun shouldReturnToSaarthi(userRequest: String, flagParam: String): Boolean {
            if (flagParam.equals("return_back", true) || flagParam.equals("true", true)) return true
            val low = userRequest.lowercase()
            return low.contains("come back") ||
                low.contains("go back") ||
                low.contains("return back") ||
                low.contains("back to app") ||
                low.contains("back to saarthi") ||
                low.contains("and back")
        }

        fun shouldTriggerAutonomous(userRequest: String, chosenTool: String): Boolean {
            if (chosenTool.equals("run_autonomous_task", true)) return true
            if (chosenTool != "none" && chosenTool != "open_app" && chosenTool != "play_media" && chosenTool != "youtube_search") {
                return false
            }
            val low = userRequest.lowercase()
            val hasMultiStepVerb = low.contains("download") ||
                low.contains("downloud") ||
                low.contains("donloud") ||
                low.contains("and search") ||
                low.contains("search and") ||
                low.contains("and tap") ||
                low.contains("and click") ||
                low.contains("and save") ||
                low.contains("and come back") ||
                low.contains("and return")
            val hasAppContext = low.contains("youtube") ||
                low.contains("chrome") ||
                low.contains("play store") ||
                low.contains("settings") ||
                low.contains("open ")
            return hasMultiStepVerb && hasAppContext
        }

        fun extractYouTubeSearchQuery(goal: String, targetApp: String): String? {
            val lowGoal = goal.lowercase()
            val mentionsYt = targetApp.contains("youtube", true) || lowGoal.contains("youtube") || lowGoal.contains("yt")
            if (!mentionsYt) return null
            var cleaned = goal
                .replace(Regex("(?i)\\b(open|in|on|from|using|the|app|youtube|yt|and|search|for|find|download|downloud|donloud|save|play|then|come back|go back|return back|it|me|please|for me|confirm|start|end|ok|okay)\\b"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (cleaned.length < 2) {
                cleaned = targetApp.takeIf { !it.contains("youtube", true) }.orEmpty()
            }
            return cleaned.takeIf { it.length >= 2 }
        }
    }
}
