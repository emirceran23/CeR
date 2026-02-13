package com.example.cer.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.cer.LlamaService
import com.example.cer.data.ChatRepository
import com.example.cer.data.ChatSession
import com.example.cer.data.ChatMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ChatViewModel(
    private val repository: ChatRepository,
    private val llamaService: LlamaService
) : ViewModel() {

    private val _currentSessionId = MutableStateFlow<Long?>(null)
    val currentSessionId: StateFlow<Long?> = _currentSessionId

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages

    val allSessions = repository.allSessions

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading

    private val _isModelLoaded = MutableStateFlow(false)
    val isModelLoaded: StateFlow<Boolean> = _isModelLoaded
    
    // Model state
    var modelPath = "/data/local/tmp/Llama-3.2-3B-Instruct-Q4_K_M.gguf"

    init {
        // Load model on init? Or let UI trigger it
    }

    fun loadModel(path: String, fallbackPath: String) {
        viewModelScope.launch {
            _isLoading.value = true
            modelPath = path
            if (llamaService.loadModelFile(basePath + path)) { // Adjust path logic in svc
                 _isModelLoaded.value = true
            } else if (llamaService.loadModelFile(basePath + fallbackPath)) {
                 _isModelLoaded.value = true
                 modelPath = fallbackPath
            }
            _isLoading.value = false
        }
    }
    // Helper since we were passing full paths before
    private val basePath = "" 

    fun startNewChat() {
        viewModelScope.launch {
            val id = repository.createNewSession("New Chat ${SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date())}")
            _currentSessionId.value = id
            _messages.value = emptyList()
            llamaService.reset()
        }
    }

    fun selectSession(session: ChatSession) {
        _currentSessionId.value = session.id
        // Load messages for this session
        viewModelScope.launch {
            repository.getMessages(session.id).collectLatest { msgs ->
                _messages.value = msgs
            }
        }
        // Technically we should reload context here if we had state save/restore in native...
        // For now, selecting old chat just shows history, but context is fresh (or whatever is in memory)
        // Ideally: llamaService.reset() if we assume context switch clears memory.
        llamaService.reset() 
    }

    fun sendMessage(content: String) {
        viewModelScope.launch {
            var sessionId = _currentSessionId.value
            if (sessionId == null) {
                 sessionId = repository.createNewSession("Chat ${SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date())}")
                 _currentSessionId.value = sessionId
                 llamaService.reset()
            }
            
            _isLoading.value = true
            // Save user message
            repository.saveMessage(sessionId, content, true)

            // Generate
            val formattedPrompt = if (modelPath.contains("TinyLlama")) {
                 "<|user|>\n$content</s>\n<|assistant|>\n"
            } else {
                 "<|start_header_id|>user<|end_header_id|>\n\n$content<|eot_id|><|start_header_id|>assistant<|end_header_id|>\n\n"
            }
                                
            val response = llamaService.generateResponse(formattedPrompt)
            
            // Save AI response
            repository.saveMessage(sessionId, response, false)
            _isLoading.value = false
        }
    }

    fun deleteSession(session: ChatSession) {
         viewModelScope.launch {
             repository.deleteSession(session)
             if (_currentSessionId.value == session.id) {
                 _currentSessionId.value = null
                 _messages.value = emptyList()
                 llamaService.reset()
             }
         }
    }
}

class ChatViewModelFactory(
    private val repository: ChatRepository,
    private val llamaService: LlamaService
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(ChatViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return ChatViewModel(repository, llamaService) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
