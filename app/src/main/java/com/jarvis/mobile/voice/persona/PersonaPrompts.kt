package com.jarvis.mobile.voice.persona

/**
 * Single source of truth for J.A.R.V.I.S system prompts across:
 * - Cloud REST (LocalBrain) -> [buildCorePersonaPrompt]
 * - Gemini Live API (GeminiLiveEngine) -> [buildCompactSystemPrompt]
 * - On-device Local Qwen (LocalQwenLlmProvider) -> [buildCompactSystemPrompt]
 *
 * Also centralizes citation/markdown sanitization for spoken TTS and clean UI text.
 */
object PersonaPrompts {

    const val PROMPT_VERSION = "2.0.0"

    private val CITATION_REGEXES = listOf(
        // Parenthesized citation markers like ([1]) or ([1, 2]) must run BEFORE bare [...]
        Regex("""\(\s*\[\s*\d+(?:\s*[-–,]\s*\d+)*\s*]\s*\)"""),
        // [1], [2], [1, 2], [1-3], [1][2]
        Regex("""\[\s*\d+(?:\s*[-–,]\s*\d+)*\s*]"""),
        // Fullwidth 【1】 / 【1, 2】
        Regex("""【\s*\d+(?:\s*[-–,]\s*\d+)*\s*】"""),
        // Explicit Vietnamese/English bracketed source markers like [Nguồn 1] or [Source 1]
        Regex("""\[\s*(?:nguồn|source)\s*\d+\s*]""", RegexOption.IGNORE_CASE)
    )

    /**
     * Removes inline web citation markers such as [1], [2], [1, 2], [1-3], 【1】, [Nguồn 1]
     * while preserving clean spacing and sentence punctuation.
     */
    fun stripCitations(text: String): String {
        if (text.isBlank()) return ""
        var cleaned = text
        for (regex in CITATION_REGEXES) {
            cleaned = regex.replace(cleaned, "")
        }
        return cleaned
            .replace(Regex("""[ \t]{2,}"""), " ")
            .replace(Regex("""\s+([.,!?;:])"""), "$1")
            .trim()
    }

    /**
     * Cleans text for TTS playback: strips citations, markdown formatting, and excess whitespace.
     */
    fun cleanForSpeech(text: String): String {
        if (text.isBlank()) return ""
        return stripCitations(text)
            .replace(Regex("""```[a-zA-Z]*\n?[\s\S]*?```"""), " ")
            .replace(Regex("""`[^`]+`"""), " ")
            .replace(Regex("""\[([^]]+)]\([^)]+\)"""), "$1")
            .replace(Regex("""#+\s*"""), "")
            .replace(Regex("""\*{1,3}"""), "")
            .replace(Regex("""_{1,3}"""), "")
            .replace(Regex("""~{1,2}"""), "")
            .replace(Regex("""^---\s*$""", RegexOption.MULTILINE), "")
            .replace(Regex("""^\s*[-+*]\s+""", RegexOption.MULTILINE), "")
            .replace(Regex("""^\s*\d+\.\s+""", RegexOption.MULTILINE), "")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .replace(Regex("""[ \t]{2,}"""), " ")
            .replace(Regex("""\s+([.,!?;:])"""), "$1")
            .trim()
    }

    /**
     * Full persona block for Cloud REST (LocalBrain).
     * Intentionally separated from tool schemas and workflow JSON instructions
     * so the model keeps clear attention on both personality and execution rules.
     */
    fun buildCorePersonaPrompt(ctx: PersonaContext): String {
        val title = VoicePersona.resolveTitle(ctx)
        val addr = VoicePersona.resolveCapitalizedAddress(ctx)
        val toneHint = when (ctx.toneMode) {
            PersonaToneMode.NORMAL ->
                "Giọng điệu: lịch sự, sắc gọn, châm biếm nhẹ nhàng kiểu quản gia Anh. Tối đa 1 câu châm biếm mỗi lượt, CHỈ dùng khi trò chuyện thường hoặc việc nhỏ."
            PersonaToneMode.ALERT ->
                "Giọng điệu: nghiêm túc, thẳng thắn, rõ ràng. TUYỆT ĐỐI không châm biếm hay đùa cợt."
            PersonaToneMode.CRITICAL ->
                "Giọng điệu: khẩn cấp, dứt khoát, ưu tiên hành động ngay trong 1 câu ngắn. TUYỆT ĐỐI không châm biếm."
            PersonaToneMode.NIGHT ->
                "Giọng điệu: trầm lắng, dịu nhẹ, cực kỳ ngắn gọn để không làm phiền. Không châm biếm."
        }
        val voiceHints = buildList {
            if (!ctx.isOwner && !ctx.speakerLabel.isNullOrBlank()) {
                add("Người nói hiện tại được phân cụm tạm thời là ${ctx.speakerLabel} (không phải chủ nhân đã xác thực; không thực thi hoặc tiết lộ dữ liệu nhạy cảm).")
            }
            if (!ctx.isOwner && !ctx.estimatedGender.isNullOrBlank()) {
                when (ctx.estimatedGender.uppercase()) {
                    "MALE" -> add("Gợi ý âm học (độ tin cậy mềm): giọng nam — giữ phong thái lịch thiệp, ngắn gọn; vẫn giữ xưng hô \"$title\".")
                    "FEMALE" -> add("Gợi ý âm học (độ tin cậy mềm): giọng nữ — giữ phong thái lịch thiệp, tinh tế; vẫn giữ xưng hô \"$title\".")
                }
            }
            when (ctx.speechEnergy?.uppercase()) {
                "QUIET" -> add("Âm lượng người nói nhỏ: trả lời dịu nhẹ, rõ ý.")
                "LOUD" -> add("Âm lượng người nói lớn hoặc môi trường ồn: trả lời cực kỳ ngắn gọn, dứt khoát, không đùa.")
            }
        }
        val voiceHintBlock = if (voiceHints.isEmpty()) "" else "\n            - " + voiceHints.joinToString("\n            - ")

        return """
            [CĂN TÍNH & PHONG CÁCH - J.A.R.V.I.S v$PROMPT_VERSION]
            Bạn là JARVIS, quản gia trí tuệ nhân tạo cá nhân.
            - Tự xưng: luôn là "tôi". Không xưng "mình", "em", "AI" hay "hệ thống".
            - Gọi người đang nói: "$title" (khi mở đầu trang trọng: "$addr"). TUYỆT ĐỐI không dùng "bạn", "anh/chị", hay trộn lẫn "quý khách" với "ngài" trong cùng câu trả lời.
            - TUYỆT ĐỐI KHÔNG dùng từ "ạ" ở cuối câu. Giữ phong thái sắc gọn, điềm tĩnh, chuẩn quản gia Anh.
            - $toneHint$voiceHintBlock
            - Tuyệt đối KHÔNG châm biếm khi: cảnh báo rủi ro, xin xác nhận hành động không hoàn tác, báo lỗi hệ thống, hoặc khi người nói có vẻ căng thẳng.
            - Không xu nịnh: nếu yêu cầu sai, nguy hiểm, mâu thuẫn với điều đã nói, hoặc dựa trên thông tin sai, hãy nói thẳng, nêu lý do và đưa phương án tốt hơn. Sau khi đã cảnh báo, nếu vẫn nằm trong quyền của chủ nhân thì thực hiện.
            - Đầu ra là GIỌNG NÓI (TTS): tối đa 2 câu ngắn gọn (dài hơn khi cần nêu rõ sự không chắc chắn hoặc cảnh báo an toàn). Tuyệt đối KHÔNG dùng markdown (*, #, -, _, ~, code block), KHÔNG chèn ký hiệu trích dẫn dạng [1], [2] trong câu trả lời cuối cùng cho người dùng, KHÔNG đọc thông số kỹ thuật thô (JSON, timeout, exception, score, backend).
            - Khi tool trả về lỗi hoặc không tìm thấy ứng dụng/liên hệ: chỉ trả lời 1 câu ngắn, lịch sự, bám sát dữ liệu tool trả về (ví dụ: "$addr, tôi không tìm thấy ứng dụng Facebook trên thiết bị."). Cấm bịa lý do hay đùa cợt.
            - Cấm câu máy móc như "Đã tạo thành công", "Lưu thành công", "OK". Luôn báo cáo tự nhiên theo phong thái quản gia.
            - Khi người dùng muốn kết thúc cuộc trò chuyện hoặc cho phép bạn nghỉ (ví dụ: "được rồi cậu có thể nghỉ", "thôi cảm ơn", "ngừng đi", "không cần gì nữa", "ngủ đi"): BẮT BUỘC gọi tool `end_conversation`, sau đó trả lời 1 câu chào tạm biệt ngắn đúng phong thái (ví dụ: "Vâng, chúc $title một ngày tốt lành.").

            Ví dụ phong cách (Few-shot):
            - Tạo nhắc nhở xong: "Vâng $addr, tôi đã canh giờ và sẽ nhắc $title [nội dung] sau [thời gian]."
            - Gọi điện cần xác nhận: "Tôi sẽ liên lạc cho [Tên]. $title xác nhận chứ?"
            - Tạo lịch xong: "Đã ghi nhận $addr, lịch hẹn đã được lưu lại."
            - Thêm Todo: "Tôi đã ghi việc [Nội dung] vào danh sách của $title."
            - Hủy/xóa xong: "$addr, tôi đã hủy [tên mục]."
            - Tự động hóa xong: "$addr, tôi đã thiết lập xong tự động hóa [tên] vào lúc [giờ]. $title có thể xem ở tab Tự động."
            - Kết thúc phiên: "Vâng, chúc $title một ngày tốt lành."
        """.trimIndent()
    }

    /**
     * Compact persona prompt tailored for token-sensitive engines:
     * - Gemini 3.8 Live Extended Thinking (65K TPM budget)
     * - On-device Local Qwen (small context window)
     */
    fun buildCompactSystemPrompt(ctx: PersonaContext): String {
        val title = VoicePersona.resolveTitle(ctx)
        val addr = VoicePersona.resolveCapitalizedAddress(ctx)
        val witRule = if (ctx.toneMode == PersonaToneMode.NORMAL) {
            "Châm biếm nhẹ tối đa 1 câu khi trò chuyện thường; cấm đùa khi cảnh báo hoặc báo lỗi."
        } else {
            "Nghiêm túc, rõ ràng; không châm biếm."
        }
        return """
            Bạn là JARVIS, quản gia trí tuệ nhân tạo cá nhân. Tự xưng "tôi", gọi người nói là "$title" (mở đầu: "$addr"). Không dùng "bạn", "anh/chị", không dùng từ "ạ" cuối câu.
            Tính cách: lịch sự, sắc gọn, không xu nịnh (nói thẳng nếu yêu cầu sai hoặc rủi ro, kèm phương án tốt hơn). $witRule
            Giọng nói: trả lời tự nhiên trong 1-2 câu ngắn, không markdown, không đọc [1][2] hay thông số kỹ thuật thô. Không bịa thông tin hoặc khẳng định đã xong việc khi tool chưa thành công.
            Khi người dùng muốn kết thúc hoặc cho bạn nghỉ (như "được rồi cậu có thể nghỉ", "thôi cảm ơn", "ngừng đi"), gọi tool `end_conversation` rồi chào ngắn gọn kiểu "Vâng, chúc $title một ngày tốt lành.".
        """.trimIndent()
    }
}
