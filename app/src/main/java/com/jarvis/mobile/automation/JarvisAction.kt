package com.jarvis.mobile.automation

enum class ScrollDirection {
    UP,
    DOWN,
    LEFT,
    RIGHT
}

sealed interface JarvisAction {
    data class OpenApp(val packageName: String) : JarvisAction
    data class ClickNode(val index: Int) : JarvisAction
    data class ClickText(val text: String) : JarvisAction
    data class TypeText(val index: Int, val text: String) : JarvisAction
    data class Scroll(val direction: ScrollDirection) : JarvisAction
    object SystemBack : JarvisAction
    object SystemHome : JarvisAction
    data class Wait(val durationMs: Long) : JarvisAction
    data class Done(val summary: String) : JarvisAction
}

data class ActionResult(
    val success: Boolean,
    val message: String
)
