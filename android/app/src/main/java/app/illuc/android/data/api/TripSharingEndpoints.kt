package app.illuc.android.data.api

import app.illuc.android.data.model.CreatedTripInvitation
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripMembersInfo
import app.illuc.android.data.model.UserSummary
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody.Companion.toRequestBody

internal class TripSharingEndpoints(
    private val http: ApiHttpTransport,
) {
    suspend fun searchUsers(
        serverUrl: String,
        token: String,
        query: String?,
    ): ApiResult<List<UserSummary>> {
        val urlBuilder = "${serverUrl.trimEnd('/')}/api/v1/users".toHttpUrl().newBuilder()
        val trimmed = query?.trim().orEmpty()
        if (trimmed.isNotEmpty()) {
            urlBuilder.addQueryParameter("q", trimmed)
        }
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, "/api/v1/users")
                .url(urlBuilder.build())
                .get()
                .build(),
        ) { code, body, _ ->
            if (code == 200) {
                val dto = http.json.decodeFromString(UserDirectoryResponseDto.serializer(), body)
                ApiResult.Success(dto.users.map { it.toDomain() })
            } else {
                http.parseError(code, body)
            }
        }
    }

    suspend fun listTripMembers(
        serverUrl: String,
        token: String,
        tripId: String,
    ): ApiResult<TripMembersInfo> = http.execute(
        request = http.authorizedRequest(serverUrl, token, tripCollectionPath(tripId, "members"))
            .get()
            .build(),
    ) { code, body, _ ->
        if (code == 200) {
            val dto = http.json.decodeFromString(TripMembersResponseDto.serializer(), body)
            ApiResult.Success(dto.toDomain())
        } else {
            http.parseError(code, body)
        }
    }

    suspend fun createTripInvitation(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: CreateTripInvitationRequestDto,
    ): ApiResult<CreatedTripInvitation> {
        val payload = http.json.encodeToString(CreateTripInvitationRequestDto.serializer(), requestDto)
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, tripCollectionPath(tripId, "invitations"))
                .post(http.jsonBody(payload))
                .build(),
        ) { code, body, _ ->
            if (code == 201 || code == 200) {
                val dto = http.json.decodeFromString(CreatedTripInvitationResponseDto.serializer(), body)
                ApiResult.Success(dto.toDomain())
            } else {
                http.parseError(code, body)
            }
        }
    }

    suspend fun revokeTripInvitation(
        serverUrl: String,
        token: String,
        tripId: String,
        invitationId: String,
    ): ApiResult<Unit> = http.execute(
        request = http.authorizedRequest(serverUrl, token, tripCollectionPath(tripId, "invitations", invitationId))
            .delete()
            .build(),
    ) { code, body, _ ->
        if (code == 204 || code == 200) {
            ApiResult.Success(Unit)
        } else {
            http.parseError(code, body)
        }
    }

    suspend fun updateTripMemberRole(
        serverUrl: String,
        token: String,
        tripId: String,
        userId: String,
        requestDto: UpdateTripMemberRequestDto,
    ): ApiResult<TripMember> {
        val payload = http.json.encodeToString(UpdateTripMemberRequestDto.serializer(), requestDto)
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, tripCollectionPath(tripId, "members", userId))
                .patch(http.jsonBody(payload))
                .build(),
        ) { code, body, _ ->
            if (code == 200) {
                val dto = http.json.decodeFromString(TripMemberDto.serializer(), body)
                ApiResult.Success(dto.toDomain())
            } else {
                http.parseError(code, body)
            }
        }
    }

    suspend fun removeTripMember(
        serverUrl: String,
        token: String,
        tripId: String,
        userId: String,
        revokeInvitations: Boolean,
    ): ApiResult<Unit> = http.execute(
        request = http.authorizedRequest(serverUrl, token, tripCollectionPath(tripId, "members", userId) + "?revokeInvitations=$revokeInvitations")
            .delete()
            .build(),
    ) { code, body, _ ->
        if (code == 204 || code == 200) {
            ApiResult.Success(Unit)
        } else {
            http.parseError(code, body)
        }
    }

    suspend fun transferTripOwnership(
        serverUrl: String,
        token: String,
        tripId: String,
        newOwnerUserId: String,
    ): ApiResult<TripMembersInfo> {
        val payload = http.json.encodeToString(
            TransferTripOwnershipRequestDto.serializer(),
            TransferTripOwnershipRequestDto(newOwnerUserId = newOwnerUserId),
        )
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, tripCollectionPath(tripId, "transfer-ownership"))
                .post(http.jsonBody(payload))
                .build(),
        ) { code, body, _ ->
            if (code == 200) {
                val dto = http.json.decodeFromString(TripMembersResponseDto.serializer(), body)
                ApiResult.Success(dto.toDomain())
            } else {
                http.parseError(code, body)
            }
        }
    }

    suspend fun leaveTrip(
        serverUrl: String,
        token: String,
        tripId: String,
    ): ApiResult<Unit> = http.execute(
        request = http.authorizedRequest(serverUrl, token, tripCollectionPath(tripId, "leave"))
            .post("".toRequestBody(null))
            .build(),
    ) { code, body, _ ->
        if (code == 204 || code == 200) {
            ApiResult.Success(Unit)
        } else {
            http.parseError(code, body)
        }
    }
}
