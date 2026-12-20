package com.jarvis.mobile.domain.brain

import com.jarvis.mobile.domain.model.BrainReply
import com.jarvis.mobile.domain.model.UserInput

interface Brain {
    suspend fun ask(input: UserInput): BrainReply
    suspend fun executeAgentLoop(goal: String, input: UserInput? = null): BrainReply = ask(input ?: UserInput(text = goal))
    suspend fun generatePlainText(prompt: String): String = ""
    suspend fun correctSttErrors(rawText: String): String = rawText
}
