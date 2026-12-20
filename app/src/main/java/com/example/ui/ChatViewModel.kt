package com.example.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.ChatMessage
import com.example.data.Conversation
import com.example.data.LuminaAiService
import com.example.data.LuminaRepository
import com.example.data.UiState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "ChatViewModel"
private const val STOP_TIMEOUT_MS = 5_000L

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val repository: LuminaRepository,
    private val aiService: LuminaAiService,
    private val currentUserId: String
) : ViewModel() {

    private val _selectedConversationId = MutableStateFlow<String?>(null)
    val selectedConversationId: StateFlow<String?> = _selectedConversationId.asStateFlow()

    private val _streamingReply = MutableStateFlow<String?>(null)
    val streamingReply: StateFlow<String?> = _streamingReply.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _attachedImage = MutableStateFlow<Bitmap?>(null)
    val attachedImage: StateFlow<Bitmap?> = _attachedImage.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    val conversationsState: StateFlow<UiState<List<Conversation>>> =
        repository.observeConversations(currentUserId)
            .map<List<Conversation>, UiState<List<Conversation>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing conversations", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load conversations"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val messagesState: StateFlow<UiState<List<ChatMessage>>> =
        _selectedConversationId
            .flatMapLatest { convId ->
                if (convId == null) {
                    flowOf<UiState<List<ChatMessage>>>(UiState.Success(emptyList()))
                } else {
                    repository.observeMessages(currentUserId, convId)
                        .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            val rootError = firestoreError ?: error
                            Log.w(TAG, "Error observing messages", rootError)
                            emit(UiState.Error(rootError.message ?: "Failed to load messages"))
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    fun selectConversation(conversationId: String?) {
        _selectedConversationId.value = conversationId
        _errorMessage.value = null
    }

    fun attachImage(bitmap: Bitmap?) {
        _attachedImage.value = bitmap
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun startNewConversation() {
        viewModelScope.launch {
            val result = repository.createConversation(
                userId = currentUserId,
                title = "New conversation",
                initialPreview = ""
            )
            result.onSuccess { newId ->
                _selectedConversationId.value = newId
                _errorMessage.value = null
            }.onFailure { err ->
                _errorMessage.value = err.localizedMessage ?: "Could not create conversation."
            }
        }
    }

    fun renameConversation(conversationId: String, newTitle: String) {
        if (newTitle.isBlank()) return
        viewModelScope.launch {
            repository.renameConversation(currentUserId, conversationId, newTitle)
                .onFailure { err ->
                    _errorMessage.value = err.localizedMessage ?: "Could not rename conversation."
                }
        }
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            repository.deleteConversation(currentUserId, conversationId)
                .onSuccess {
                    if (_selectedConversationId.value == conversationId) {
                        _selectedConversationId.value = null
                    }
                }
                .onFailure { err ->
                    _errorMessage.value = err.localizedMessage ?: "Could not delete conversation."
                }
        }
    }

    fun sendMessage(rawText: String) {
        val text = rawText.trim()
        val image = _attachedImage.value
        if (text.isEmpty() && image == null) return
        if (_isSending.value) return

        val effectiveText = if (text.isEmpty()) "Describe this photo and suggest creative ideas for it." else text

        viewModelScope.launch {
            _isSending.value = true
            _errorMessage.value = null
            _streamingReply.value = ""
            _attachedImage.value = null

            try {
                val activeConvId = _selectedConversationId.value ?: run {
                    val autoTitle = effectiveText.replace("\n", " ").take(42)
                    val created = repository.createConversation(
                        userId = currentUserId,
                        title = autoTitle,
                        initialPreview = effectiveText.take(200)
                    ).getOrThrow()
                    _selectedConversationId.value = created
                    created
                }

                val existingMessages = (messagesState.value as? UiState.Success)?.data.orEmpty()
                val nextUserCount = existingMessages.size.toLong() + 1L
                val firstTitle = if (existingMessages.isEmpty()) {
                    effectiveText.replace("\n", " ").take(42)
                } else {
                    null
                }

                repository.addMessageAndUpdateConversation(
                    userId = currentUserId,
                    conversationId = activeConvId,
                    role = "user",
                    content = effectiveText,
                    hasImage = image != null,
                    newCount = nextUserCount,
                    newTitleIfFirst = firstTitle
                ).getOrThrow()

                val replyText = aiService.streamChatReply(
                    historyMessages = existingMessages,
                    userText = effectiveText,
                    attachedImage = image,
                    onDelta = { accumulated ->
                        _streamingReply.value = accumulated
                    }
                )

                if (replyText.isNotBlank()) {
                    repository.addMessageAndUpdateConversation(
                        userId = currentUserId,
                        conversationId = activeConvId,
                        role = "model",
                        content = replyText,
                        hasImage = false,
                        newCount = nextUserCount + 1L
                    ).onFailure { err ->
                        _errorMessage.value = err.localizedMessage ?: "Reply received, but failed to sync."
                    }
                } else {
                    _errorMessage.value = "Lumina returned an empty response. Please try again."
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI chat reply timed out", e)
                _errorMessage.value = "Response timed out. Please try again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat turn failed", e)
                _errorMessage.value = e.localizedMessage ?: "Could not reach Lumina AI."
            } finally {
                _streamingReply.value = null
                _isSending.value = false
            }
        }
    }

    companion object {
        fun provideFactory(
            repository: LuminaRepository,
            aiService: LuminaAiService,
            userId: String
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ChatViewModel(repository, aiService, userId)
            }
        }
    }
}
