package com.hamsafar.app.domain.usecase

import com.hamsafar.app.domain.model.PlannerProposal
import com.hamsafar.app.domain.model.Task

/** Converts a reviewed proposal into a persisted task only after an explicit user action. */
class ConfirmPlannerProposal(private val saveTask: SaveTask) {
    suspend operator fun invoke(proposal: PlannerProposal): Long = saveTask(
        Task(
            title = proposal.title,
            dueAtMillis = proposal.dueAtMillis,
            reminderAtMillis = proposal.reminderAtMillis
        )
    )
}
