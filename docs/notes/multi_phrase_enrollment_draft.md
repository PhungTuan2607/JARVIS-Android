# BẢN SAO LOGIC ĐĂNG KÝ MẪU GIỌNG ĐA CÂU (MULTI-PHRASE ENROLLMENT DRAFT)

> **MỤC ĐÍCH**: Lưu giữ lại mã nguồn đăng ký mẫu giọng chủ nhân đa câu từ `JarvisViewModel.kt` trước khi xóa tệp ViewModel này ở Nhóm A.

## Mã nguồn `enrollOwnerSpeakerMultiPhrase` và `enrollOwnerSpeaker`

```kotlin
fun enrollOwnerSpeaker(
    context: Context,
    speakerName: String = "Chủ nhân",
    pcmChunks: List<ByteArray>,
    onSuccess: () -> Unit,
    onError: (String) -> Unit
) {
    viewModelScope.launch(Dispatchers.IO) {
        try {
            val speakersDb = SpeakersDatabase.getInstance(context)
            val cipher = SpeakerCipher()
            val verifier = ONNXSpeakerVerifier(context, speakersDb, cipher)

            val embedding = verifier.extractEmbedding(pcmChunks)
            val embeddingBytes = verifier.floatArrayToBytes(embedding)
            val encryptedBytes = cipher.encrypt(embeddingBytes)

            speakersDb.speakerDao().deleteOwnerSpeaker()
            speakersDb.speakerDao().insertSpeaker(
                SpeakerEntity(
                    name = speakerName,
                    embeddingBlob = encryptedBytes,
                    isOwner = true
                )
            )

            withContext(Dispatchers.Main) {
                onSuccess()
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                onError("Lỗi đăng ký mẫu giọng nói: ${e.message}")
            }
        }
    }
}

fun enrollOwnerSpeakerMultiPhrase(
    context: Context,
    speakerName: String = "Chủ nhân",
    phrasesPcmList: List<List<ByteArray>>,
    onSuccess: () -> Unit,
    onError: (String) -> Unit
) {
    viewModelScope.launch(Dispatchers.IO) {
        try {
            val speakersDb = SpeakersDatabase.getInstance(context)
            val cipher = SpeakerCipher()
            val verifier = ONNXSpeakerVerifier(context, speakersDb, cipher)
            val enrollmentManager = MultiPhraseEnrollmentManager(verifier, cipher)

            val ok = enrollmentManager.enrollOwnerMultiPhrase(context, speakersDb, phrasesPcmList, speakerName)
            withContext(Dispatchers.Main) {
                if (ok) onSuccess() else onError("Lỗi đăng ký mẫu giọng: danh sách mẫu câu trống")
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                onError("Lỗi đăng ký mẫu giọng đa câu: ${e.message}")
            }
        }
    }
}
```
