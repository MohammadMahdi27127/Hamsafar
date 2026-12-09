package com.hamsafar.app.data.local.mapper

import com.hamsafar.app.data.local.TaskEntity
import com.hamsafar.app.domain.model.Task

fun TaskEntity.toDomain(decryptedTitle: String = title): Task = Task(
    id = id,
    title = decryptedTitle,
    dueAtMillis = dueAtMillis,
    reminderAtMillis = reminderAtMillis,
    isDone = isDone,
    createdAtMillis = createdAtMillis,
    googleEventId = googleEventId
)

fun Task.toEntity(): TaskEntity = TaskEntity(
    id = id,
    title = title,
    dueAtMillis = dueAtMillis,
    reminderAtMillis = reminderAtMillis,
    isDone = isDone,
    createdAtMillis = createdAtMillis,
    googleEventId = googleEventId
)
