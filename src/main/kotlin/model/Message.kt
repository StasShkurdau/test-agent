package model

/** Одно сообщение диалога: роль (user/assistant) + список блоков. */
data class Message(val role: String, val content: List<Block>)
