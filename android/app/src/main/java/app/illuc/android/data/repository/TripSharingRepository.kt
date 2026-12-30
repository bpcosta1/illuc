package app.illuc.android.data.repository

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.CreateTripInvitationRequestDto
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.api.UpdateTripMemberRequestDto
import app.illuc.android.data.local.IllucDao
import app.illuc.android.data.local.TripMemberCacheEntity
import app.illuc.android.data.model.CreatedTripInvitation
import app.illuc.android.data.model.TripCollaboratorRole
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripMembersInfo
import app.illuc.android.data.model.TripRole
import app.illuc.android.data.model.UserSummary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@OptIn(ExperimentalCoroutinesApi::class)
internal class TripSharingRepository(
    private val apiClient: IllucApiClient,
    private val dao: IllucDao,
    private val sessions: RepositorySessions,
    private val tripCache: OfflineTripCache,
    private val cacheMutex: Mutex,
    private val tripSync: TripSyncRepository,
) {
    fun observeTripMembersCache(tripId: String): Flow<List<TripMember>> =
        sessions.activeSession.flatMapLatest { session ->
            if (session == null) {
                flowOf(emptyList())
            } else {
                dao.observeTripMembersCache(session.namespaceKey, tripId).map { rows ->
                    rows.map { row ->
                        TripMember(
                            user = UserSummary(
                                id = row.userId,
                                username = row.username,
                                displayName = row.displayName,
                            ),
                            role = TripRole.fromApi(row.role),
                            joinedAt = row.joinedAt,
                        )
                    }
                }
            }
        }

    suspend fun searchUsers(query: String? = null): ApiResult<List<UserSummary>> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        return when (val result = apiClient.searchUsers(session.serverUrl, session.token, query)) {
            is ApiResult.Success -> result
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun listTripMembers(tripId: String): ApiResult<TripMembersInfo> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        return when (val result = apiClient.listTripMembers(session.serverUrl, session.token, tripId)) {
            is ApiResult.Success -> {
                cacheMutex.withLock {
                    if (sessions.activeSession.value == session) {
                        dao.replaceTripMembersCache(
                            namespaceKey = session.namespaceKey,
                            tripId = tripId,
                            members = result.data.members.map { member ->
                                TripMemberCacheEntity(
                                    namespaceKey = session.namespaceKey,
                                    tripId = tripId,
                                    userId = member.user.id,
                                    username = member.user.username,
                                    displayName = member.user.displayName,
                                    role = member.role.apiValue,
                                    joinedAt = member.joinedAt,
                                )
                            },
                        )
                    }
                }
                result
            }
            is ApiResult.Failure -> {
                if (result.error is ApiError.NotFound || result.error is ApiError.Forbidden) {
                    tripCache.purgeTrip(session, tripId)
                }
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun createTripInvitation(
        tripId: String,
        role: TripCollaboratorRole,
        expiresInDays: Int = 7,
    ): ApiResult<CreatedTripInvitation> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        return when (
            val result = apiClient.createTripInvitation(
                session.serverUrl,
                session.token,
                tripId,
                CreateTripInvitationRequestDto(role = role.apiValue, expiresInDays = expiresInDays),
            )
        ) {
            is ApiResult.Success -> result
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun revokeTripInvitation(tripId: String, invitationId: String): ApiResult<Unit> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        return when (
            val result = apiClient.revokeTripInvitation(
                session.serverUrl,
                session.token,
                tripId,
                invitationId,
            )
        ) {
            is ApiResult.Success -> result
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun updateTripMemberRole(
        tripId: String,
        userId: String,
        role: TripCollaboratorRole,
    ): ApiResult<TripMember> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        return when (
            val result = apiClient.updateTripMemberRole(
                session.serverUrl,
                session.token,
                tripId,
                userId,
                UpdateTripMemberRequestDto(role = role.apiValue),
            )
        ) {
            is ApiResult.Success -> result
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun removeTripMember(tripId: String, userId: String, revokeInvitations: Boolean = false): ApiResult<Unit> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        return when (val result = apiClient.removeTripMember(session.serverUrl, session.token, tripId, userId, revokeInvitations)) {
            is ApiResult.Success -> {
                tripSync.refreshTrip(tripId, forceFullFetch = true)
                result
            }
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun transferTripOwnership(tripId: String, newOwnerUserId: String): ApiResult<TripMembersInfo> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        return when (
            val result = apiClient.transferTripOwnership(session.serverUrl, session.token, tripId, newOwnerUserId)
        ) {
            is ApiResult.Success -> {
                tripSync.refreshTrip(tripId, forceFullFetch = true)
                result
            }
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun leaveTrip(tripId: String): ApiResult<Unit> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        return when (val result = apiClient.leaveTrip(session.serverUrl, session.token, tripId)) {
            is ApiResult.Success -> {
                tripCache.purgeTrip(session, tripId)
                result
            }
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }
}
