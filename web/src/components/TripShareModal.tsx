import { ChoiceField, ExpiryField } from "./Pickers";
import { useCallback, useEffect, useId, useMemo, useState, type FormEvent } from "react";
import { isApiError } from "../api/client";
import type {
  CreatedInvitationResponse,
  TripCollaboratorRole,
  TripMember,
  TripMembersResponse,
  UserSummary,
} from "../api/types";
import { useAuth } from "../lib/auth";
import { copyTextToClipboard } from "../lib/clipboard";
import { formatRelativeTimestamp } from "../lib/dates";
import {
  AlertIcon,
  CheckIcon,
  CopyIcon,
  LinkIcon,
  LogOutIcon,
  PlusIcon,
  ShieldIcon,
  TrashIcon,
  UsersIcon,
} from "./Icons";
import { Modal } from "./Modal";

interface TripShareModalProps {
  tripId: string;
  tripTitle: string;
  onClose: () => void;
  onMembershipChanged: () => void;
  onLeftTrip: () => void;
}

export function TripShareModal({
  tripId,
  tripTitle,
  onClose,
  onMembershipChanged,
  onLeftTrip,
}: TripShareModalProps) {
  const { api, user: currentUser, isAdmin } = useAuth();
  const formId = useId();

  const [data, setData] = useState<TripMembersResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);

  // Add existing user state
  const [directory, setDirectory] = useState<UserSummary[]>([]);
  const [searchQuery, setSearchQuery] = useState("");
  const [selectedUsername, setSelectedUsername] = useState("");
  const [addRole, setAddRole] = useState<TripCollaboratorRole>("editor");
  const [addingMember, setAddingMember] = useState(false);

  // Transfer ownership confirmation
  const [transferCandidate, setTransferCandidate] = useState<TripMember | null>(null);
  const [transferring, setTransferring] = useState(false);

  // Leave trip confirmation
  const [confirmLeave, setConfirmLeave] = useState(false);
  const [leaving, setLeaving] = useState(false);

  // Trip-scoped registration link (admin owners only)
  const [inviteRole, setInviteRole] = useState<TripCollaboratorRole>("editor");
  const [inviteExpiryDays, setInviteExpiryDays] = useState("7");
  const [inviteNote, setInviteNote] = useState("");
  const [creatingInvite, setCreatingInvite] = useState(false);
  const [createdInvite, setCreatedInvite] = useState<CreatedInvitationResponse | null>(null);
  const [copiedLink, setCopiedLink] = useState(false);

  const loadMembers = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const response = await api.listTripMembers(tripId);
      setData(response);
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not load trip members.");
    } finally {
      setLoading(false);
    }
  }, [api, tripId]);

  useEffect(() => {
    let cancelled = false;
    api
      .listTripMembers(tripId)
      .then((response) => {
        if (!cancelled) {
          setData(response);
          setError(null);
          setLoading(false);
        }
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          setError(isApiError(err) ? err.message : "Could not load trip members.");
          setLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [api, tripId]);

  const isOwner = data?.myRole === "owner";

  useEffect(() => {
    if (!isOwner) return;
    let cancelled = false;
    api
      .searchUsers(searchQuery)
      .then((resp) => {
        if (!cancelled) setDirectory(resp.users);
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [api, isOwner, searchQuery]);

  const memberIds = useMemo(
    () => new Set((data?.members ?? []).map((m) => m.user.id)),
    [data?.members],
  );

  const availableUsers = useMemo(
    () => directory.filter((u) => !memberIds.has(u.id)),
    [directory, memberIds],
  );

  const handleAddMember = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setStatusMessage(null);
    const targetUsername = (selectedUsername || searchQuery).trim();
    if (!targetUsername) {
      setError("Select an existing user or enter their username.");
      return;
    }

    setAddingMember(true);
    try {
      const added = await api.addTripMember(tripId, {
        username: targetUsername,
        role: addRole,
      });
      setSelectedUsername("");
      setSearchQuery("");
      setStatusMessage(
        `Added ${added.user.displayName} (@${added.user.username}) as ${added.role}.`,
      );
      await loadMembers();
      onMembershipChanged();
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not add member.");
    } finally {
      setAddingMember(false);
    }
  };

  const handleRoleChange = async (member: TripMember, nextRole: TripCollaboratorRole) => {
    setBusyId(member.user.id);
    setError(null);
    setStatusMessage(null);
    try {
      await api.updateTripMember(tripId, member.user.id, { role: nextRole });
      setStatusMessage(
        `Updated @${member.user.username} to ${nextRole === "editor" ? "Editor" : "Viewer"}.`,
      );
      await loadMembers();
      onMembershipChanged();
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not update role.");
    } finally {
      setBusyId(null);
    }
  };

  const handleRemoveMember = async (member: TripMember) => {
    setBusyId(member.user.id);
    setError(null);
    setStatusMessage(null);
    try {
      await api.removeTripMember(tripId, member.user.id);
      setStatusMessage(`Removed @${member.user.username} from this trip.`);
      await loadMembers();
      onMembershipChanged();
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not remove member.");
    } finally {
      setBusyId(null);
    }
  };

  const handleConfirmTransfer = async () => {
    if (!transferCandidate) return;
    setTransferring(true);
    setError(null);
    setStatusMessage(null);
    try {
      const updated = await api.transferTripOwnership(tripId, {
        newOwnerUserId: transferCandidate.user.id,
      });
      setData(updated);
      setTransferCandidate(null);
      setStatusMessage(
        `Transferred ownership to @${transferCandidate.user.username}. You are now an Editor.`,
      );
      onMembershipChanged();
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not transfer ownership.");
    } finally {
      setTransferring(false);
    }
  };

  const handleConfirmLeave = async () => {
    setLeaving(true);
    setError(null);
    try {
      await api.leaveTrip(tripId);
      onLeftTrip();
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not leave trip.");
      setLeaving(false);
    }
  };

  const handleCreateTripInvite = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setStatusMessage(null);
    setCopiedLink(false);
    setCreatingInvite(true);
    try {
      const created = await api.createAdminInvitation({
        tripId,
        tripRole: inviteRole,
        expiresInDays: Number(inviteExpiryDays) || 7,
        note: inviteNote.trim() || null,
      });
      setCreatedInvite(created);
      setInviteNote("");
      await loadMembers();
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not create invitation link.");
    } finally {
      setCreatingInvite(false);
    }
  };

  const handleRevokeInvite = async (invitationId: string) => {
    setBusyId(invitationId);
    setError(null);
    try {
      await api.revokeAdminInvitation(invitationId);
      if (createdInvite?.invitation.id === invitationId) {
        setCreatedInvite(null);
      }
      setStatusMessage("Invitation revoked.");
      await loadMembers();
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not revoke invitation.");
    } finally {
      setBusyId(null);
    }
  };

  const createdInviteUrl = createdInvite
    ? `${window.location.origin}${createdInvite.invitePath}`
    : null;

  const handleCopyInvite = async () => {
    if (!createdInviteUrl) return;
    const ok = await copyTextToClipboard(createdInviteUrl);
    if (!ok) return;
    setCopiedLink(true);
    window.setTimeout(() => setCopiedLink(false), 2000);
  };

  return (
    <Modal
      title={`Share "${tripTitle}"`}
      subtitle={
        isOwner
          ? "Invite people to plan or view this trip. Trips are private until shared."
          : "People who have access to this trip."
      }
      onClose={onClose}
      size="wide"
      footer={
        <div className="dialog-actions dialog-actions--spread">
          <button type="button" className="btn btn-secondary" onClick={onClose}>
            Done
          </button>
        </div>
      }
    >
      <div className="admin-panel-stack">
        {error && (
          <div className="inline-banner inline-banner--error" role="alert">
            <AlertIcon size={18} />
            <span>{error}</span>
          </div>
        )}

        {statusMessage && (
          <div className="inline-banner inline-banner--info" role="status">
            <CheckIcon size={18} />
            <span>{statusMessage}</span>
          </div>
        )}

        {loading || !data ? (
          <p className="muted-copy">Loading people on this trip...</p>
        ) : (
          <>
            <section className="account-section">
              <div className="account-section-header">
                <UsersIcon size={17} />
                <h3>Members ({data.members.length})</h3>
              </div>

              {transferCandidate && (
                <div className="account-section account-section--highlight" role="alert">
                  <p className="muted-copy">
                    Transfer ownership of <strong>{tripTitle}</strong> to{" "}
                    <strong>{transferCandidate.user.displayName}</strong> (@
                    {transferCandidate.user.username})? You will become an Editor and will no
                    longer be able to manage members or delete this trip.
                  </p>
                  <div className="dialog-actions">
                    <button
                      type="button"
                      className="btn btn-secondary btn-compact"
                      disabled={transferring}
                      onClick={() => setTransferCandidate(null)}
                    >
                      Cancel
                    </button>
                    <button
                      type="button"
                      className="btn btn-primary btn-compact"
                      disabled={transferring}
                      onClick={() => void handleConfirmTransfer()}
                    >
                      <span>{transferring ? "Transferring..." : "Confirm transfer"}</span>
                    </button>
                  </div>
                </div>
              )}

              <ul className="session-list">
                {data.members.map((member) => {
                  const isSelf = member.user.id === currentUser?.id;
                  const isBusy = busyId === member.user.id;
                  return (
                    <li key={member.user.id} className="session-row">
                      <div className="session-row-main">
                        <div className="session-row-title">
                          <span>{member.user.displayName}</span>
                          <span className="meta-text">@{member.user.username}</span>
                          {member.role === "owner" && (
                            <span className="pill pill--selected">
                              <ShieldIcon size={12} />
                              <span>Owner</span>
                            </span>
                          )}
                          {isSelf && <span className="pill">You</span>}
                        </div>
                        <p className="session-row-meta">
                          {member.role === "owner"
                            ? "Can edit itinerary, manage members, and delete trip"
                            : member.role === "editor"
                              ? "Can view and edit itinerary, stops, and bookings"
                              : "View-only access and offline reading"}
                        </p>
                      </div>

                      {isOwner && member.role !== "owner" ? (
                        <div className="admin-row-actions">
                          <ChoiceField compact label={`Role for ${member.user.username}`}
                            value={member.role} disabled={isBusy}
                            onChange={role => void handleRoleChange(member, role as TripCollaboratorRole)}
                            options={[["editor", "Editor"], ["viewer", "Viewer"]]} />
                          <button
                            type="button"
                            className="btn btn-secondary btn-compact"
                            disabled={isBusy}
                            onClick={() => setTransferCandidate(member)}
                          >
                            Make owner
                          </button>
                          <button
                            type="button"
                            className="btn btn-ghost-danger btn-compact"
                            disabled={isBusy}
                            onClick={() => void handleRemoveMember(member)}
                            aria-label={`Remove ${member.user.username}`}
                          >
                            <TrashIcon size={15} />
                            <span>Remove</span>
                          </button>
                        </div>
                      ) : member.role !== "owner" ? (
                        <span className="pill">
                          {member.role === "editor" ? "Editor" : "Viewer"}
                        </span>
                      ) : null}
                    </li>
                  );
                })}
              </ul>
            </section>

            {isOwner && (
              <section className="account-section">
                <div className="account-section-header">
                  <PlusIcon size={17} />
                  <h3>Add existing user</h3>
                </div>

                <form onSubmit={(e) => void handleAddMember(e)} className="form-stack" noValidate>
                  <div className="form-grid-2">
                    <div className="field">
                      <label htmlFor={`${formId}-user-search`} className="field-label">
                        Username
                      </label>
                      <input
                        id={`${formId}-user-search`}
                        type="text"
                        className="input"
                        value={selectedUsername || searchQuery}
                        onChange={(e) => {
                          setSelectedUsername("");
                          setSearchQuery(e.target.value);
                        }}
                        autoCapitalize="none"
                        spellCheck={false}
                        placeholder="Search by username or name"
                      />
                    </div>
                    <div className="field">
                      <ChoiceField label="Role" value={addRole}
                        onChange={role => setAddRole(role as TripCollaboratorRole)} options={[["editor", "Editor"], ["viewer", "Viewer"]]} />
                    </div>
                  </div>

                  {availableUsers.length > 0 && (
                    <div className="user-suggestion-chips" role="group" aria-label="Available users">
                      {availableUsers.slice(0, 8).map((u) => (
                        <button
                          key={u.id}
                          type="button"
                          className={`pill ${selectedUsername === u.username ? "pill--selected" : ""}`}
                          onClick={() => setSelectedUsername(u.username)}
                        >
                          {u.displayName} (@{u.username})
                        </button>
                      ))}
                    </div>
                  )}

                  <div>
                    <button
                      type="submit"
                      className="btn btn-primary btn-compact"
                      disabled={addingMember}
                    >
                      <PlusIcon size={16} />
                      <span>{addingMember ? "Adding..." : "Add to trip"}</span>
                    </button>
                  </div>
                </form>
              </section>
            )}

            {isOwner && isAdmin && (
              <section className="account-section">
                <div className="account-section-header">
                  <LinkIcon size={17} />
                  <h3>Invite someone without an account</h3>
                </div>
                <p className="muted-copy">
                  Generate a one-time registration link. When they create their account, they will
                  land directly in this trip.
                </p>

                <form
                  onSubmit={(e) => void handleCreateTripInvite(e)}
                  className="form-stack"
                  noValidate
                >
                  <div className="form-grid-3">
                    <div className="field">
                      <ChoiceField label="Trip role" value={inviteRole}
                        onChange={role => setInviteRole(role as TripCollaboratorRole)} options={[["editor", "Editor"], ["viewer", "Viewer"]]} />
                    </div>
                    <div className="field">
                      <ExpiryField value={inviteExpiryDays} onChange={setInviteExpiryDays} />
                    </div>
                    <div className="field">
                      <label htmlFor={`${formId}-invite-note`} className="field-label">
                        Note <span className="muted-inline">(optional)</span>
                      </label>
                      <input
                        id={`${formId}-invite-note`}
                        type="text"
                        className="input"
                        value={inviteNote}
                        onChange={(e) => setInviteNote(e.target.value)}
                        placeholder="e.g. For Joao"
                        maxLength={200}
                      />
                    </div>
                  </div>
                  <div>
                    <button
                      type="submit"
                      className="btn btn-secondary btn-compact"
                      disabled={creatingInvite}
                    >
                      <LinkIcon size={16} />
                      <span>{creatingInvite ? "Generating..." : "Create invitation link"}</span>
                    </button>
                  </div>
                </form>

                {createdInviteUrl && (
                  <div className="invite-link-box" role="status">
                    <p className="field-label">Share this one-time link (shown only once):</p>
                    <div className="invite-link-row">
                      <code className="invite-link-code">{createdInviteUrl}</code>
                      <button
                        type="button"
                        className="btn btn-secondary btn-compact"
                        onClick={() => void handleCopyInvite()}
                      >
                        {copiedLink ? <CheckIcon size={15} /> : <CopyIcon size={15} />}
                        <span>{copiedLink ? "Copied" : "Copy link"}</span>
                      </button>
                    </div>
                  </div>
                )}

                {data.pendingInvitations.length > 0 && (
                  <div className="form-stack">
                    <p className="field-label">Pending trip invitations</p>
                    <ul className="session-list">
                      {data.pendingInvitations.map((inv) => (
                        <li key={inv.id} className="session-row">
                          <div className="session-row-main">
                            <div className="session-row-title">
                              <span>{inv.note || "Pending invitation"}</span>
                              <span className="pill">
                                {inv.tripRole === "editor" ? "Editor" : "Viewer"}
                              </span>
                            </div>
                            <p className="session-row-meta tabular">
                              Expires {formatRelativeTimestamp(inv.expiresAt)}
                            </p>
                          </div>
                          <button
                            type="button"
                            className="btn btn-ghost-danger btn-compact"
                            disabled={busyId === inv.id}
                            onClick={() => void handleRevokeInvite(inv.id)}
                          >
                            <TrashIcon size={15} />
                            <span>{busyId === inv.id ? "Revoking..." : "Revoke"}</span>
                          </button>
                        </li>
                      ))}
                    </ul>
                  </div>
                )}
              </section>
            )}

            {!isOwner && (
              <section className="account-section">
                <div className="account-section-header">
                  <LogOutIcon size={17} />
                  <h3>Leave trip</h3>
                </div>
                {confirmLeave ? (
                  <div className="form-stack">
                    <p className="muted-copy">
                      Leave <strong>{tripTitle}</strong>? You will no longer see this trip unless
                      the owner invites you again.
                    </p>
                    <div className="dialog-actions">
                      <button
                        type="button"
                        className="btn btn-secondary btn-compact"
                        disabled={leaving}
                        onClick={() => setConfirmLeave(false)}
                      >
                        Cancel
                      </button>
                      <button
                        type="button"
                        className="btn btn-danger btn-compact"
                        disabled={leaving}
                        onClick={() => void handleConfirmLeave()}
                      >
                        <span>{leaving ? "Leaving..." : "Leave trip"}</span>
                      </button>
                    </div>
                  </div>
                ) : (
                  <div>
                    <button
                      type="button"
                      className="btn btn-ghost-danger btn-compact"
                      onClick={() => setConfirmLeave(true)}
                    >
                      <LogOutIcon size={16} />
                      <span>Leave this trip</span>
                    </button>
                  </div>
                )}
              </section>
            )}
          </>
        )}
      </div>
    </Modal>
  );
}
