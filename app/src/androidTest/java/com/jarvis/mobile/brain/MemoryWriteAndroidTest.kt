package com.jarvis.mobile.brain

import android.app.Application
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.domain.model.BrainReply
import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.presentation.HomeViewModel
import com.jarvis.mobile.presentation.JarvisVoiceController
import com.jarvis.mobile.tools.ToolExecutor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.sqlcipher.database.SQLiteDatabase
import net.sqlcipher.database.SupportFactory
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MemoryWriteAndroidTest {

    @Test
    fun ownerTextInputWritesOneMemory() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = createCleanDatabase(context)

        try {
            val executor = ToolExecutor(db = db, context = context)
            val brain = RememberingBrain(executor)
            val vm = createViewModel(context.applicationContext as Application, db, brain) { true }

            vm.onSend("Tên tôi là Tuan")
            withTimeout(10_000L) { brain.completed.await() }

            val saved = db.memoryDao().getByKey("owner:1:user_name")
            assertNotNull(saved)
            assertEquals("Tuan", saved?.value)
            assertEquals(1, db.memoryDao().getAll().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun nonOwnerTextInputDoesNotWriteMemory() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = createCleanDatabase(context)

        try {
            val executor = ToolExecutor(db = db, context = context)
            val brain = RememberingBrain(executor)
            val vm = createViewModel(context.applicationContext as Application, db, brain) { false }

            vm.onSend("Tên tôi là Tuan")
            withTimeout(10_000L) { brain.completed.await() }

            assertEquals(0, db.memoryDao().getAll().size)
            assertFalse(brain.lastToolResult?.data?.optBoolean("success", false) ?: true)
        } finally {
            db.close()
        }
    }

    private fun createCleanDatabase(context: android.content.Context): JarvisDatabase {
        SQLiteDatabase.loadLibs(context)
        return Room.inMemoryDatabaseBuilder(context, JarvisDatabase::class.java)
            .openHelperFactory(SupportFactory("memory-write-test-key".toByteArray()))
            .allowMainThreadQueries()
            .build()
    }

    private fun createViewModel(
        application: Application,
        db: JarvisDatabase,
        brain: Brain,
        ownerSession: () -> Boolean
    ): HomeViewModel = HomeViewModel(
        application = application,
        brainOverride = brain,
        voiceControllerOverride = NoOpVoiceController,
        dbOverride = db,
        ioDispatcher = Dispatchers.IO,
        mainDispatcher = Dispatchers.Main,
        ownerSessionOverride = ownerSession,
        ownerIdOverride = { 1 },
        bindServiceToViewModel = false
    )

    private class RememberingBrain(private val executor: ToolExecutor) : Brain {
        val completed = CompletableDeferred<Unit>()
        var lastToolResult: ToolExecutor.ToolResult? = null

        override suspend fun ask(input: UserInput): BrainReply {
            lastToolResult = executor.execute(
                name = "remember",
                args = JSONObject()
                    .put("key", "user_name")
                    .put("value", "Tuan")
                    .put("type", "fact"),
                isOwner = input.isOwner,
                ownerId = input.ownerId,
                ownerVerifiedAtElapsedMs = input.ownerVerifiedAtElapsedMs
            )
            completed.complete(Unit)
            return BrainReply(lastToolResult?.data?.optString("message").orEmpty())
        }
    }

    private object NoOpVoiceController : JarvisVoiceController {
        override fun initialize() = Unit
        override fun startListening() = Unit
        override fun stopListening() = Unit
        override fun speak(text: String) = Unit
        override fun setVoiceProfile(speed: Float, pitch: Float) = Unit
        override fun release() = Unit
    }
}
