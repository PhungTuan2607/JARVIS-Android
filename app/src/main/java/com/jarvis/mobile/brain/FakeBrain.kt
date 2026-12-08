package com.jarvis.mobile.brain

import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.domain.model.BrainReply
import com.jarvis.mobile.domain.model.UserInput

class FakeBrain(
    var replyText: String = "Xin chào. Tôi là J.A.R.V.I.S bản giả lập ngoại tuyến.",
    var shouldThrowError: Exception? = null
) : Brain {

    override suspend fun ask(input: UserInput): BrainReply {
        shouldThrowError?.let { throw it }
        return BrainReply(replyText)
    }
}
