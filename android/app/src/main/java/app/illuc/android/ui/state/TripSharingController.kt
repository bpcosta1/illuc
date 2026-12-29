package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.model.TripCollaboratorRole
import app.illuc.android.data.repository.IllucRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class TripSharingController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
    private val selectedTripIdFlow: MutableStateFlow<String?>,
) {
    // --- Trip Members & Sharing ---

    fun refreshTripMembersCache() {
        val tripId = uiState.value.selectedTripId ?: return
        if (uiState.value.activeSession == null || !uiState.value.isOnline) return
        scope.launch {
            repository.listTripMembers(tripId)
        }
    }

    fun openTripMembersSheet() {
        val trip = uiState.value.selectedTripSnapshot?.trip ?: return
        uiState.update {
            it.copy(
                tripMembersSheet = TripMembersSheetUiState(
                    tripId = trip.id,
                    tripTitle = trip.title,
                    myRole = trip.role,
                    isLoading = true,
                ),
            )
        }
        refreshTripMembers()
    }

    fun closeTripMembersSheet() {
        uiState.update { it.copy(tripMembersSheet = null) }
    }

    fun refreshTripMembers() {
        val sheet = uiState.value.tripMembersSheet ?: return
        scope.launch {
            uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isLoading = true, errorMessage = null))
            }
            when (val result = repository.listTripMembers(sheet.tripId)) {
                is ApiResult.Success -> {
                    uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                myRole = result.data.myRole,
                                members = result.data.members,
                                invitations = result.data.tripInvitations,
                                isLoading = false,
                                errorMessage = null,
                            ),
                        )
                    }
                }
                is ApiResult.Failure -> {
                    if (result.error is ApiError.NotFound) {
                        if (selectedTripIdFlow.value == sheet.tripId) {
                            selectedTripIdFlow.value = null
                        }
                        uiState.update {
                            it.copy(
                                selectedTripId = if (it.selectedTripId == sheet.tripId) null else it.selectedTripId,
                                selectedTripSnapshot = if (it.selectedTripId == sheet.tripId) null else it.selectedTripSnapshot,
                                tripMapOpen = if (it.selectedTripId == sheet.tripId) false else it.tripMapOpen,
                                tripMembersSheet = null,
                                toastMessage = "This trip is no longer available.",
                            )
                        }
                    } else {
                        uiState.update { state ->
                            val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                            state.copy(
                                tripMembersSheet = cur.copy(
                                    isLoading = false,
                                    errorMessage = result.error.userMessage,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    fun updateTripInviteRole(role: TripCollaboratorRole) {
        uiState.update { state ->
            val cur = state.tripMembersSheet ?: return@update state
            state.copy(tripMembersSheet = cur.copy(inviteRole = role, createdInvitation = null))
        }
    }

    fun createTripInvitation() {
        val sheet = uiState.value.tripMembersSheet ?: return
        scope.launch {
            uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isSubmitting = true, errorMessage = null))
            }
            when (val result = repository.createTripInvitation(sheet.tripId, sheet.inviteRole)) {
                is ApiResult.Success -> {
                    uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                createdInvitation = result.data,
                                invitations = listOf(result.data.invitation) + cur.invitations,
                                errorMessage = null,
                            ),
                            toastMessage = "Created invite link.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                errorMessage = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun revokeTripInvitation(invitationId: String) {
        val sheet = uiState.value.tripMembersSheet ?: return
        scope.launch {
            uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isSubmitting = true, errorMessage = null))
            }
            when (val result = repository.revokeTripInvitation(sheet.tripId, invitationId)) {
                is ApiResult.Success -> {
                    uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        val nextCreated = cur.createdInvitation?.takeUnless { it.invitation.id == invitationId }
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                invitations = cur.invitations.filterNot { it.id == invitationId },
                                createdInvitation = nextCreated,
                                errorMessage = null,
                            ),
                            toastMessage = "Revoked invite link.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                errorMessage = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun updateTripMemberRole(userId: String, role: TripCollaboratorRole) {
        val sheet = uiState.value.tripMembersSheet ?: return
        scope.launch {
            uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isSubmitting = true, errorMessage = null))
            }
            when (val result = repository.updateTripMemberRole(sheet.tripId, userId, role)) {
                is ApiResult.Success -> {
                    uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                members = cur.members.map { m ->
                                    if (m.user.id == userId) result.data else m
                                },
                                errorMessage = null,
                            ),
                            toastMessage = "Updated ${result.data.user.displayName} to ${result.data.role.label.lowercase()}.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                errorMessage = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun removeTripMember(userId: String, revokeInvitations: Boolean) {
        val sheet = uiState.value.tripMembersSheet ?: return
        scope.launch {
            uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isSubmitting = true, errorMessage = null))
            }
            when (val result = repository.removeTripMember(sheet.tripId, userId, revokeInvitations)) {
                is ApiResult.Success -> {
                    uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                members = cur.members.filterNot { it.user.id == userId },
                                invitations = if (revokeInvitations) emptyList() else cur.invitations,
                                createdInvitation = if (revokeInvitations) null else cur.createdInvitation,
                                errorMessage = null,
                            ),
                            toastMessage = "Member removed from trip.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                errorMessage = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun transferTripOwnership(newOwnerUserId: String) {
        val sheet = uiState.value.tripMembersSheet ?: return
        scope.launch {
            uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isSubmitting = true, errorMessage = null))
            }
            when (val result = repository.transferTripOwnership(sheet.tripId, newOwnerUserId)) {
                is ApiResult.Success -> {
                    uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                myRole = result.data.myRole,
                                members = result.data.members,
                                isSubmitting = false,
                                errorMessage = null,
                            ),
                            toastMessage = "Trip ownership transferred.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                errorMessage = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun leaveCurrentTrip() {
        val sheet = uiState.value.tripMembersSheet ?: return
        scope.launch {
            uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isSubmitting = true, errorMessage = null))
            }
            when (val result = repository.leaveTrip(sheet.tripId)) {
                is ApiResult.Success -> {
                    if (selectedTripIdFlow.value == sheet.tripId) {
                        selectedTripIdFlow.value = null
                    }
                    uiState.update {
                        it.copy(
                            selectedTripId = if (it.selectedTripId == sheet.tripId) null else it.selectedTripId,
                            selectedTripSnapshot = if (it.selectedTripId == sheet.tripId) null else it.selectedTripSnapshot,
                            tripMapOpen = if (it.selectedTripId == sheet.tripId) false else it.tripMapOpen,
                            tripMembersSheet = null,
                            toastMessage = "Left \"${sheet.tripTitle}\".",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                errorMessage = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }
}
