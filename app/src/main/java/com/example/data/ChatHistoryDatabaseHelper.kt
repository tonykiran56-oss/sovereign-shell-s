package com.example.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.model.ChatContextBudgetHelper
import com.example.model.ChatMessageSource
import com.example.model.ChatSessionTurn
import com.example.model.ChatThreadSummary

/**
 * Isolated local SQLite database for dialog chat history ("chat_history.db").
 *
 * Security & privacy invariants (Stage R4):
 * - Completely separate from "memory.db" (clearing/deleting chats never touches memory.db).
 * - Never synced with PC Agent.
 * - Excluded from Android backup & device transfer rules.
 * - Never included in diagnostic reports or written to logs.
 */
class ChatHistoryDatabaseHelper(
    context: Context,
) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_CHATS (
                $COL_CHAT_ID TEXT PRIMARY KEY,
                $COL_TITLE TEXT NOT NULL,
                $COL_CREATED_AT INTEGER NOT NULL,
                $COL_UPDATED_AT INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_MESSAGES (
                $COL_MSG_ID INTEGER PRIMARY KEY,
                $COL_MSG_CHAT_ID TEXT NOT NULL,
                $COL_PROMPT TEXT NOT NULL,
                $COL_RESPONSE TEXT NOT NULL,
                $COL_SOURCE TEXT NOT NULL,
                $COL_WAS_STOPPED INTEGER NOT NULL DEFAULT 0,
                $COL_ERROR_TEXT TEXT,
                $COL_BADGE TEXT,
                $COL_TIMESTAMP_MS INTEGER NOT NULL,
                FOREIGN KEY($COL_MSG_CHAT_ID) REFERENCES $TABLE_CHATS($COL_CHAT_ID) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_chat_messages_chat_time ON $TABLE_MESSAGES($COL_MSG_CHAT_ID, $COL_TIMESTAMP_MS, $COL_MSG_ID)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
    }

    fun upsertTurn(chatId: String, turn: ChatSessionTurn) {
        val db = writableDatabase
        val nowMs = if (turn.timestampMs > 0L) turn.timestampMs else System.currentTimeMillis()
        db.beginTransaction()
        try {
            val chatExists = db.rawQuery(
                "SELECT 1 FROM $TABLE_CHATS WHERE $COL_CHAT_ID = ? LIMIT 1",
                arrayOf(chatId),
            ).use { cursor -> cursor.moveToFirst() }

            if (!chatExists) {
                val chatValues = ContentValues().apply {
                    put(COL_CHAT_ID, chatId)
                    put(COL_TITLE, ChatContextBudgetHelper.buildChatTitle(turn.prompt))
                    put(COL_CREATED_AT, nowMs)
                    put(COL_UPDATED_AT, nowMs)
                }
                db.insertWithOnConflict(TABLE_CHATS, null, chatValues, SQLiteDatabase.CONFLICT_IGNORE)
            } else {
                val updateValues = ContentValues().apply {
                    put(COL_UPDATED_AT, nowMs)
                }
                db.update(TABLE_CHATS, updateValues, "$COL_CHAT_ID = ?", arrayOf(chatId))
            }

            val msgValues = ContentValues().apply {
                put(COL_MSG_ID, turn.id)
                put(COL_MSG_CHAT_ID, chatId)
                put(COL_PROMPT, turn.prompt)
                put(COL_RESPONSE, turn.response)
                put(COL_SOURCE, turn.source.name)
                put(COL_WAS_STOPPED, if (turn.wasStopped) 1 else 0)
                if (turn.errorText != null) put(COL_ERROR_TEXT, turn.errorText) else putNull(COL_ERROR_TEXT)
                if (turn.badge != null) put(COL_BADGE, turn.badge) else putNull(COL_BADGE)
                put(COL_TIMESTAMP_MS, nowMs)
            }
            db.insertWithOnConflict(TABLE_MESSAGES, null, msgValues, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun listChats(): List<ChatThreadSummary> {
        val db = readableDatabase
        val result = mutableListOf<ChatThreadSummary>()
        db.rawQuery(
            """
            SELECT c.$COL_CHAT_ID, c.$COL_TITLE, c.$COL_CREATED_AT, c.$COL_UPDATED_AT,
                   COUNT(m.$COL_MSG_ID) AS msg_count
            FROM $TABLE_CHATS c
            LEFT JOIN $TABLE_MESSAGES m ON m.$COL_MSG_CHAT_ID = c.$COL_CHAT_ID
            GROUP BY c.$COL_CHAT_ID
            HAVING msg_count > 0
            ORDER BY c.$COL_UPDATED_AT DESC
            """.trimIndent(),
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += ChatThreadSummary(
                    id = cursor.getString(0),
                    title = cursor.getString(1),
                    createdAtMs = cursor.getLong(2),
                    updatedAtMs = cursor.getLong(3),
                    messageCount = cursor.getInt(4),
                )
            }
        }
        return result
    }

    fun loadTurns(chatId: String): List<ChatSessionTurn> {
        val db = readableDatabase
        val result = mutableListOf<ChatSessionTurn>()
        db.rawQuery(
            """
            SELECT $COL_MSG_ID, $COL_PROMPT, $COL_RESPONSE, $COL_SOURCE,
                   $COL_WAS_STOPPED, $COL_ERROR_TEXT, $COL_BADGE, $COL_TIMESTAMP_MS
            FROM $TABLE_MESSAGES
            WHERE $COL_MSG_CHAT_ID = ?
            ORDER BY $COL_TIMESTAMP_MS ASC, $COL_MSG_ID ASC
            """.trimIndent(),
            arrayOf(chatId),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val sourceRaw = cursor.getString(3)
                val source = runCatching { ChatMessageSource.valueOf(sourceRaw) }
                    .getOrDefault(ChatMessageSource.PHONE)
                result += ChatSessionTurn(
                    id = cursor.getLong(0),
                    prompt = cursor.getString(1),
                    response = cursor.getString(2),
                    source = source,
                    isStreaming = false,
                    wasStopped = cursor.getInt(4) == 1,
                    errorText = if (cursor.isNull(5)) null else cursor.getString(5),
                    badge = if (cursor.isNull(6)) null else cursor.getString(6),
                    timestampMs = cursor.getLong(7),
                )
            }
        }
        return result
    }

    fun clearChat(chatId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_MESSAGES, "$COL_MSG_CHAT_ID = ?", arrayOf(chatId))
            db.delete(TABLE_CHATS, "$COL_CHAT_ID = ?", arrayOf(chatId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteChat(chatId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_MESSAGES, "$COL_MSG_CHAT_ID = ?", arrayOf(chatId))
            db.delete(TABLE_CHATS, "$COL_CHAT_ID = ?", arrayOf(chatId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteAllChats() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_MESSAGES, null, null)
            db.delete(TABLE_CHATS, null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        const val DB_NAME = "chat_history.db"
        private const val DB_VERSION = 1

        private const val TABLE_CHATS = "chats"
        private const val COL_CHAT_ID = "id"
        private const val COL_TITLE = "title"
        private const val COL_CREATED_AT = "created_at"
        private const val COL_UPDATED_AT = "updated_at"

        private const val TABLE_MESSAGES = "chat_messages"
        private const val COL_MSG_ID = "id"
        private const val COL_MSG_CHAT_ID = "chat_id"
        private const val COL_PROMPT = "prompt"
        private const val COL_RESPONSE = "response"
        private const val COL_SOURCE = "source"
        private const val COL_WAS_STOPPED = "was_stopped"
        private const val COL_ERROR_TEXT = "error_text"
        private const val COL_BADGE = "badge"
        private const val COL_TIMESTAMP_MS = "timestamp_ms"
    }
}
