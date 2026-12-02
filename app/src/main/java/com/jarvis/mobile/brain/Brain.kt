
package com.jarvis.mobile.brain

import com.jarvis.mobile.domain.model.BrainReply
import com.jarvis.mobile.domain.model.UserInput

interface Brain {
    suspend fun ask(input: UserInput): BrainReply
}
