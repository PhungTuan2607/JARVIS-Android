package com.jarvis.mobile.core.di

import android.content.Context
import android.util.Log
import com.jarvis.mobile.BuildConfig
import com.jarvis.mobile.brain.GeminiLlmProvider
import com.jarvis.mobile.brain.LocalBrain
import com.jarvis.mobile.brain.LocalQwenLlmProvider
import com.jarvis.mobile.core.network.AndroidNetworkMonitor
import com.jarvis.mobile.core.network.NetworkMonitor
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.repository.ChatRepositoryImpl
import com.jarvis.mobile.data.repository.MemoryRepositoryImpl
import com.jarvis.mobile.data.repository.SettingsRepositoryImpl
import com.jarvis.mobile.data.repository.UsageRepositoryImpl
import com.jarvis.mobile.data.security.DatabaseCorruptedException
import com.jarvis.mobile.data.context.AndroidContextSnapshotProvider
import com.jarvis.mobile.domain.context.ContextSnapshotProvider
import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.domain.brain.ModelRouter
import com.jarvis.mobile.domain.brain.ProviderRegistry
import com.jarvis.mobile.data.search.GeminiEmbeddingProvider
import com.jarvis.mobile.data.search.TavilySearchProvider
import com.jarvis.mobile.domain.repository.ChatRepository
import com.jarvis.mobile.domain.repository.MemoryRepository
import com.jarvis.mobile.domain.repository.SettingsRepository
import com.jarvis.mobile.domain.repository.UsageRepository
import com.jarvis.mobile.domain.search.CitationValidator
import com.jarvis.mobile.domain.search.EmbeddingProvider
import com.jarvis.mobile.domain.search.KnowledgeBaseManager
import com.jarvis.mobile.domain.search.ResearchOrchestrator
import com.jarvis.mobile.domain.search.SearchOrchestrator
import com.jarvis.mobile.domain.search.SearchProvider
import com.jarvis.mobile.domain.system.SystemHealthMonitor
import com.jarvis.mobile.domain.task.TaskManager
import com.jarvis.mobile.tools.ToolExecutor

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    var databaseInitializationFailed: Boolean = false
        private set
    var databaseInitializationError: String = "Database not initialized"
        private set

    val database: JarvisDatabase? by lazy {
        try {
            JarvisDatabase.getInstance(appContext)
        } catch (e: DatabaseCorruptedException) {
            databaseInitializationFailed = true
            databaseInitializationError =
                "Không thể mở DB. Vui lòng khôi phục từ backup hoặc xoá dữ liệu app."
            Log.e("DatabaseInit", databaseInitializationError, e)
            null
        } catch (e: Exception) {
            databaseInitializationFailed = true
            databaseInitializationError = e.message ?: "Database initialization failed"
            Log.e("AppContainer", "Database initialization failed", e)
            null
        }
    }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepositoryImpl(appContext)
    }

    val memoryRepository: MemoryRepository? by lazy {
        database?.let { MemoryRepositoryImpl(it) }
    }

    val chatRepository: ChatRepository? by lazy {
        database?.let { ChatRepositoryImpl(it) }
    }

    val usageRepository: UsageRepository? by lazy {
        database?.let { UsageRepositoryImpl(it) }
    }

    val tavilySearchProvider: SearchProvider by lazy {
        TavilySearchProvider()
    }

    val searchOrchestrator: SearchOrchestrator by lazy {
        SearchOrchestrator(listOf(tavilySearchProvider))
    }

    val embeddingProvider: EmbeddingProvider by lazy {
        GeminiEmbeddingProvider(apiKey = BuildConfig.GEMINI_API_KEY)
    }

    val knowledgeBaseManager: KnowledgeBaseManager by lazy {
        KnowledgeBaseManager(
            documentDao = database?.documentDao(),
            documentChunkDao = database?.documentChunkDao(),
            embeddingProvider = embeddingProvider
        )
    }

    val taskManager: TaskManager by lazy {
        TaskManager(taskDao = database?.taskDao())
    }

    val toolExecutor: ToolExecutor by lazy {
        ToolExecutor(
            db = database,
            context = appContext,
            searchOrchestrator = searchOrchestrator,
            knowledgeBaseManager = knowledgeBaseManager,
            taskManager = taskManager
        )
    }

    val networkMonitor: NetworkMonitor by lazy {
        AndroidNetworkMonitor(appContext)
    }

    val systemHealthMonitor: SystemHealthMonitor by lazy {
        SystemHealthMonitor(appContext)
    }

    val contextSnapshotProvider: ContextSnapshotProvider by lazy {
        AndroidContextSnapshotProvider(
            context = appContext,
            db = database,
            settingsRepository = settingsRepository,
            systemHealthMonitor = systemHealthMonitor
        )
    }

    val providerRegistry: ProviderRegistry by lazy {
        ProviderRegistry().apply {
            register(
                GeminiLlmProvider(
                    apiKey = BuildConfig.GEMINI_API_KEY,
                    model = BuildConfig.GEMINI_MODEL,
                    thinkingLevel = BuildConfig.GEMINI_THINKING_LEVEL,
                    usageRepository = usageRepository,
                    context = appContext
                )
            )
            register(LocalQwenLlmProvider.getInstance(appContext))
        }
    }

    val modelRouter: ModelRouter by lazy {
        ModelRouter(
            registry = providerRegistry,
            settingsRepository = settingsRepository,
            networkMonitor = networkMonitor,
            systemHealthMonitor = systemHealthMonitor
        )
    }

    val researchOrchestrator: ResearchOrchestrator by lazy {
        ResearchOrchestrator(
            modelRouter = modelRouter,
            searchOrchestrator = searchOrchestrator,
            citationValidator = CitationValidator(),
            researchReportDao = database?.researchReportDao()
        )
    }

    val brain: Brain by lazy {
        LocalBrain(
            apiKey = BuildConfig.GEMINI_API_KEY,
            model = BuildConfig.GEMINI_MODEL,
            thinkingLevel = BuildConfig.GEMINI_THINKING_LEVEL,
            toolExecutor = toolExecutor,
            settingsRepository = settingsRepository,
            memoryRepository = memoryRepository,
            usageRepository = usageRepository,
            modelRouter = modelRouter,
            researchOrchestrator = researchOrchestrator,
            contextSnapshotProvider = contextSnapshotProvider
        )
    }
}
