package com.hamsafar.app.data.repository

import androidx.room.withTransaction
import com.hamsafar.app.data.local.HamsafarDatabase
import com.hamsafar.app.data.local.TaskEntity
import com.hamsafar.app.data.local.mapper.toDomain
import com.hamsafar.app.data.local.mapper.toEntity
import com.hamsafar.app.data.security.CipherPayload
import com.hamsafar.app.data.security.LocalDataCipher
import com.hamsafar.app.domain.model.Task
import com.hamsafar.app.domain.repository.TaskRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class RoomTaskRepository(
    private val database: HamsafarDatabase,
    private val cipher: LocalDataCipher
) : TaskRepository {
    private val dao = database.taskDao()
    private val legacyMigrationMutex = Mutex()
    @Volatile private var legacyTitlesMigrationComplete = false

    override fun observePendingTaskCount(): Flow<Int> = flow {
        // Keep legacy-title encryption off the UI thread, but complete it before task metadata is exposed.
        migrateLegacyTitles()
        emitAll(dao.observePendingCount())
    }

    override fun observeTasks(): Flow<List<Task>> = flow {
        migrateLegacyTitles()
        emitAll(dao.observeAll().map { rows -> withContext(Dispatchers.IO) { rows.map(::toDomain) } })
    }

    override fun observeTasksBetween(fromMillis: Long, untilMillis: Long): Flow<List<Task>> = flow {
        migrateLegacyTitles()
        emitAll(dao.observeBetween(fromMillis, untilMillis).map { rows -> withContext(Dispatchers.IO) { rows.map(::toDomain) } })
    }

    override suspend fun save(task: Task): Long = withContext(Dispatchers.IO) {
        database.withTransaction {
            val id = if (task.id == 0L) {
                dao.insert(task.toEntity().copy(title = "", titleCiphertext = null, titleIv = null))
            } else task.id

            val current = if (task.id == 0L) dao.findById(id)!! else task.toEntity()
            val encrypted = cipher.encrypt(task.title, taskAad(id))
            dao.update(
                current.copy(
                    title = "",
                    titleCiphertext = encrypted.ciphertext,
                    titleIv = encrypted.iv
                )
            )
            id
        }
    }

    override suspend fun delete(taskId: Long) = withContext(Dispatchers.IO) {
        val task = dao.findById(taskId)
        if (task != null) {
            dao.delete(task)
        }
    }

    override suspend fun setGoogleEventId(taskId: Long, eventId: String) {
        withContext(Dispatchers.IO) {
            dao.findById(taskId)?.let { dao.update(it.copy(googleEventId = eventId)) }
        }
    }

    override suspend fun pendingReminders(): List<Task> = withContext(Dispatchers.IO) {
        migrateLegacyTitles()
        dao.pendingReminders().map(::toDomain)
    }

    private fun toDomain(entity: TaskEntity): Task {
        val title = if (entity.titleCiphertext != null && entity.titleIv != null) {
            cipher.decrypt(
                CipherPayload(entity.titleCiphertext, entity.titleIv),
                taskAad(entity.id)
            )
        } else {
            entity.title
        }
        return entity.toDomain(title)
    }

    /** Existing v1 titles are encrypted once, transactionally, before any task flow is exposed. */
    private suspend fun migrateLegacyTitles() = legacyMigrationMutex.withLock {
        if (legacyTitlesMigrationComplete) return@withLock
        withContext(Dispatchers.IO) {
            database.withTransaction {
                dao.getAllOnce().forEach { row ->
                    if (row.titleCiphertext == null && row.title.isNotEmpty()) {
                        val encrypted = cipher.encrypt(row.title, taskAad(row.id))
                        dao.update(
                            row.copy(
                                title = "",
                                titleCiphertext = encrypted.ciphertext,
                                titleIv = encrypted.iv
                            )
                        )
                    }
                }
            }
        }
        legacyTitlesMigrationComplete = true
    }

    private fun taskAad(id: Long) = "hamsafar:task:$id:title"
}
