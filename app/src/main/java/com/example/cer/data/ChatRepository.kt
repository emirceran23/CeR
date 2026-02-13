package com.example.cer.data

import kotlinx.coroutines.flow.Flow

class ChatRepository(private val chatDao: ChatDao) {
    val allSessions: Flow<List<ChatSession>> = chatDao.getAllSessions()

    fun getMessages(sessionId: Long): Flow<List<ChatMessage>> {
        return chatDao.getMessagesForSession(sessionId)
    }

    suspend fun createNewSession(title: String): Long {
        val session = ChatSession(title = title)
        return chatDao.insertSession(session)
    }

    suspend fun saveMessage(sessionId: Long, content: String, isUser: Boolean, timestamp: Long = System.currentTimeMillis()) {
        val message = ChatMessage(sessionId = sessionId, content = content, isUser = isUser, timestamp = timestamp)
        chatDao.insertMessage(message)
        // Update session timestamp for sorting
        chatDao.updateSessionTimestamp(sessionId, timestamp)
    }

    suspend fun deleteSession(session: ChatSession) {
        chatDao.deleteSession(session)
    }
}
