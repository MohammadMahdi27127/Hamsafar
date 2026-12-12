// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

/**
 * Planner UI state contracts (Phase 5).
 *
 * Compose screens arrive with the designsystem versions (B-08); these
 * state holders define exactly what the screens render so the future
 * UI layer is a thin binding:
 * - proposal detail exposes EDITABLE item drafts (AI proposals must
 *   remain user-editable before approval) and never creates tasks —
 *   approval is a repository call whose response is server-built;
 * - conflicts render as explicit decisions (keep mine / keep server),
 *   never as silent pickers.
 */
sealed interface PlannerScreenState<out T> {
    data object Loading : PlannerScreenState<Nothing>
    data class Content<T>(val value: T) : PlannerScreenState<T>
    data class ErrorState(val message: String) : PlannerScreenState<Nothing>
}

data class TaskListUiState(
    val tasks: List<PlannerTask>,
    val openConflicts: List<PlannerConflict>,
    val pendingSyncCount: Int,
)

data class ProposalDetailUiState(
    val proposal: PlanningProposal,
    /** User-editable copy of the proposal items (pre-approval editing). */
    val editableItems: List<ProposalItem>,
    val canApprove: Boolean,
    val canReject: Boolean,
    val canEdit: Boolean,
)

data class AgendaUiState(
    val dateEpochDay: Long,
    val timezone: String,
    val tasks: List<PlannerTask>,
)

class PlannerController(
    private val repository: PlannerRepository,
    private val store: PlannerLocalStore,
    private val clock: HamsafarClock,
) {
    fun taskListState(): PlannerScreenState<TaskListUiState> = when (val r = repository.tasks()) {
        is AppResult.Success -> PlannerScreenState.Content(
            TaskListUiState(
                tasks = r.value.filter { !it.isDeleted },
                openConflicts = store.conflicts(),
                pendingSyncCount = store.pendingOutbox().size,
            )
        )
        is AppResult.Failure -> PlannerScreenState.ErrorState(r.error.message)
    }

    fun proposalDetailState(proposalId: String): PlannerScreenState<ProposalDetailUiState> {
        val proposal = store.proposal(proposalId)
            ?: return PlannerScreenState.ErrorState("Proposal not found locally.")
        val editable = proposal.status == ProposalStatus.PENDING_APPROVAL ||
            proposal.status == ProposalStatus.DRAFT
        return PlannerScreenState.Content(
            ProposalDetailUiState(
                proposal = proposal,
                editableItems = proposal.items,
                canApprove = editable,
                canReject = proposal.status == ProposalStatus.PENDING_APPROVAL,
                canEdit = editable,
            )
        )
    }

    /** Apply an in-place edit to a draft item (proposal stays unapproved). */
    suspend fun saveProposalEdits(proposal: PlanningProposal, editedItems: List<ProposalItem>): AppResult<PlanningProposal> =
        repository.reviseProposal(proposal, editedItems)

    suspend fun approve(proposal: PlanningProposal): AppResult<PlanningProposal> =
        repository.approveProposal(proposal)

    suspend fun reject(proposal: PlanningProposal, reason: String?): AppResult<PlanningProposal> =
        repository.rejectProposal(proposal, reason)

    suspend fun refresh(): AppResult<Unit> = repository.syncNow()

    fun conflictsState(): PlannerScreenState<List<PlannerConflict>> =
        PlannerScreenState.Content(store.conflicts())

    suspend fun resolve(conflictId: String, keepClient: Boolean): AppResult<Unit> =
        repository.resolveConflict(conflictId, keepClient)

    fun nowEpochMsForUi(): Long = clock.nowEpochMs()
}
