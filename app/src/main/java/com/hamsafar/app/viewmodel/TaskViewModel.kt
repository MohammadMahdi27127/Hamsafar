package com.hamsafar.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hamsafar.app.domain.model.PlannerProposal
import com.hamsafar.app.domain.model.Task
import com.hamsafar.app.domain.scheduler.TaskReminderScheduler
import com.hamsafar.app.domain.usecase.ConfirmPlannerProposal
import com.hamsafar.app.domain.usecase.DeleteTask
import com.hamsafar.app.domain.usecase.ObserveTasks
import com.hamsafar.app.domain.usecase.ObservePendingTaskCount
import com.hamsafar.app.domain.usecase.SaveTask
import com.hamsafar.app.domain.usecase.SetGoogleEventId
import com.hamsafar.app.domain.usecase.ToggleTask
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TaskViewModel(
    observeTasks: ObserveTasks,
    observePendingTaskCount: ObservePendingTaskCount,
    private val saveTask: SaveTask,
    private val toggleTask: ToggleTask,
    private val deleteTask: DeleteTask,
    private val setGoogleEventIdUseCase: SetGoogleEventId,
    private val confirmPlannerProposal: ConfirmPlannerProposal,
    private val reminderScheduler: TaskReminderScheduler
) : ViewModel() {
    val tasks = observeTasks().stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
    )
    val pendingTaskCount = observePendingTaskCount().stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), 0
    )

    private val _operationError = MutableStateFlow<String?>(null)
    val operationError = _operationError.asStateFlow()

    fun clearOperationError() {
        _operationError.value = null
    }

    fun save(task: Task) {
        viewModelScope.launch {
            performTaskOperation {
                val id = saveTask(task)
                scheduleOrCancel(task.copy(id = id))
            }
        }
    }

    fun confirmProposal(proposal: PlannerProposal, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val succeeded = performTaskOperation {
                val id = confirmPlannerProposal(proposal)
                scheduleOrCancel(
                    Task(
                        id = id,
                        title = proposal.title,
                        dueAtMillis = proposal.dueAtMillis,
                        reminderAtMillis = proposal.reminderAtMillis
                    )
                )
            }
            onResult(succeeded)
        }
    }

    fun toggle(task: Task) {
        viewModelScope.launch {
            performTaskOperation {
                val id = toggleTask(task)
                scheduleOrCancel(task.copy(id = id, isDone = !task.isDone))
            }
        }
    }

    fun delete(task: Task) {
        viewModelScope.launch {
            performTaskOperation {
                deleteTask(task.id)
                reminderScheduler.cancel(task.id)
            }
        }
    }

    fun setGoogleEventId(taskId: Long, eventId: String) {
        viewModelScope.launch {
            performTaskOperation { setGoogleEventIdUseCase(taskId, eventId) }
        }
    }

    private fun scheduleOrCancel(task: Task) {
        if (task.reminderAtMillis != null && !task.isDone) reminderScheduler.schedule(task)
        else reminderScheduler.cancel(task.id)
    }

    private suspend fun performTaskOperation(block: suspend () -> Unit): Boolean {
        return try {
            block()
            _operationError.value = null
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            _operationError.value = error.message ?: "ذخیره کار انجام نشد. دوباره تلاش کن."
            false
        }
    }
}
