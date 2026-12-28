package com.example.feature.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.repository.InsightsRepository
import com.example.domain.model.AssistantMessage
import com.example.domain.model.UserSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class AskAiUiState(
    val messages: List<AssistantMessage> = emptyList(),
    val inputText: String = "",
    val isStreaming: Boolean = false,
    val settings: UserSettings = UserSettings()
) {
    val hasCompletedAnswer: Boolean
        get() = !isStreaming && messages.any { !it.isUser && !it.isError }
}

class AskAiViewModel(
    private val insightsRepository: InsightsRepository,
    private val settingsDataStore: SettingsDataStore
) : ViewModel() {

    val suggestedQuestions = listOf(
        "How much did I spend on groceries this month?",
        "What is my highest spending category?",
        "Compare this month to last month",
        "How much did I spend at my top merchant?",
        "Show my recent dining expenses",
        "What was my largest receipt?"
    )

    private val messages = MutableStateFlow<List<AssistantMessage>>(emptyList())
    private val inputText = MutableStateFlow("")
    private val isStreaming = MutableStateFlow(false)

    val uiState: StateFlow<AskAiUiState> = combine(
        messages,
        inputText,
        isStreaming,
        settingsDataStore.settingsFlow
    ) { msgs, input, streaming, settings ->
        AskAiUiState(
            messages = msgs,
            inputText = input,
            isStreaming = streaming,
            settings = settings
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = AskAiUiState()
    )

    fun onInputChange(text: String) {
        inputText.value = text
    }

    fun clearConversation() {
        if (isStreaming.value) return
        messages.value = emptyList()
    }

    fun sendQuestion(rawQuestion: String = inputText.value) {
        val question = rawQuestion.trim()
        if (question.isEmpty() || isStreaming.value) return

        val priorHistory = messages.value
            .filter { !it.isError }
            .map { it.isUser to it.text }

        val userMessage = AssistantMessage(
            id = UUID.randomUUID().toString(),
            isUser = true,
            text = question
        )
        val assistantMsgId = UUID.randomUUID().toString()
        val placeholderAssistant = AssistantMessage(
            id = assistantMsgId,
            isUser = false,
            text = ""
        )

        inputText.value = ""
        messages.update { it + userMessage + placeholderAssistant }
        isStreaming.value = true

        viewModelScope.launch {
            try {
                insightsRepository.askAssistantStream(question, priorHistory).collect { partial ->
                    val refs = extractReceiptIds(partial)
                    messages.update { list ->
                        list.map { msg ->
                            if (msg.id == assistantMsgId) {
                                msg.copy(text = partial, referencedReceiptIds = refs)
                            } else {
                                msg
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                messages.update { list ->
                    list.map { msg ->
                        if (msg.id == assistantMsgId) {
                            msg.copy(
                                text = e.localizedMessage
                                    ?: "Unable to reach SnapReceipt AI right now. Your saved receipts remain available offline.",
                                isError = true
                            )
                        } else {
                            msg
                        }
                    }
                }
            } finally {
                isStreaming.value = false
            }
        }
    }

    private fun extractReceiptIds(text: String): List<String> {
        val regex = Regex("""\[receipt:([a-zA-Z0-9_\-]+)]""")
        return regex.findAll(text).map { it.groupValues[1] }.distinct().toList()
    }
}
