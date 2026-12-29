import { useCallback, useEffect, useRef, useState } from "react";
import { isApiError } from "../../api/client";
import type {
  CreatedTripInvitationResponse,
  TripCollaboratorRole,
  TripMember,
  TripMembersResponse,
  TripSnapshot,
} from "../../api/types";
import { useAuth } from "../../lib/auth";
import { copyTextToClipboard } from "../../lib/clipboard";
import { formatRelativeTimestamp } from "../../lib/dates";
import { useFloatingMenu } from "../../lib/useFloatingMenu";
import {
  AlertIcon,
  CheckIcon,
  ChevronDownIcon,
  CloseIcon,
  CopyIcon,
  InstagramIcon,
  LinkIcon,
  LogOutIcon,
  PlusIcon,
  ShareIcon,
  TelegramIcon,
  TrashIcon,
  UsersIcon,
  WhatsAppIcon,
} from "../Icons";

const tripHeaderAvatarClass =
  "trip-header-avatar grid place-items-center w-9 h-9 border-2 border-solid border-surface rounded-[50%] " +
  "text-[.75rem] font-[650] [.trip-header-avatar+&]:-ml-2 " +
  "[@media_(max-width:_959px)]:w-[31px] [@media_(max-width:_959px)]:h-[31px] " +
  "[@media_(max-width:_959px)]:text-[.6875rem] [@media_(max-width:_959px)]:[.trip-header-avatar+&]:ml-[-7px]";

const memberAvatarPalette = [
  "bg-[#222426] text-white",
  "bg-[#dadce0] text-[#30343b]",
  "bg-[#696e77] text-white [@media_(max-width:_360px)]:hidden",
];

function MemberRoleMenu({
  member,
  roleLabel,
  open,
  busy,
  onToggle,
  onClose,
  onRoleChange,
  onRequestRemove,
}: {
  member: TripMember;
  roleLabel: string;
  open: boolean;
  busy: boolean;
  onToggle: () => void;
  onClose: () => void;
  onRoleChange: (nextRole: TripCollaboratorRole) => void;
  onRequestRemove: () => void;
}) {
  const triggerRef = useRef<HTMLButtonElement>(null);
  const menuRef = useRef<HTMLDivElement>(null);

  const floating = useFloatingMenu({
    open,
    triggerRef,
    menuRef,
    align: "end",
    offset: 6,
    preferredMaxHeight: 240,
    flipThreshold: 190,
    onClose,
  });

  return (
    <div className="trip-role-anchor">
      <button
        ref={triggerRef}
        type="button"
        className="trip-role-pill trip-role-pill--btn"
        aria-haspopup="menu"
        aria-expanded={open}
        disabled={busy}
        onClick={onToggle}
      >
        <span>{roleLabel}</span>
        <ChevronDownIcon size={13} />
      </button>

      {open && (
        <div
          ref={menuRef}
          className="trip-role-menu"
          data-placement={floating?.placement ?? "bottom"}
          style={floating?.style}
          role="menu"
          aria-label={`Role for ${member.user.username}`}
        >
          <button
            type="button"
            role="menuitemradio"
            aria-checked={member.role === "editor"}
            className={`trip-pop-item ${member.role === "editor" ? "trip-pop-item--active" : ""}`}
            disabled={busy}
            onClick={() => onRoleChange("editor")}
          >
            <span>Editor</span>
            <span className="trip-pop-meta">Edit stops &amp; tickets</span>
            {member.role === "editor" && <CheckIcon size={14} />}
          </button>
          <button
            type="button"
            role="menuitemradio"
            aria-checked={member.role === "viewer"}
            className={`trip-pop-item ${member.role === "viewer" ? "trip-pop-item--active" : ""}`}
            disabled={busy}
            onClick={() => onRoleChange("viewer")}
          >
            <span>Viewer</span>
            <span className="trip-pop-meta">Own tickets only</span>
            {member.role === "viewer" && <CheckIcon size={14} />}
          </button>
          <div className="trip-pop-sep" role="separator" />
          <button
            type="button"
            role="menuitem"
            className="trip-pop-item trip-pop-item--danger"
            disabled={busy}
            onClick={onRequestRemove}
          >
            <TrashIcon size={14} />
            <span>Remove from trip</span>
          </button>
        </div>
      )}
    </div>
  );
}

function initials(name: string) {
  return name
    .trim()
    .split(/\s+/)
    .slice(0, 2)
    .map((word) => word[0] ?? "")
    .join("")
    .toUpperCase();
}

const AVATAR_TONES = ["av-0", "av-1", "av-2", "av-3", "av-4"] as const;

interface TripMembersPopoverProps {
  trip: TripSnapshot["trip"];
  open: boolean;
  showAvatars?: boolean;
  onOpenChange: (open: boolean) => void;
  onMembershipChanged: () => void;
  onLeftTrip: () => void;
}

export function TripMembersPopover({
  trip,
  open,
  showAvatars = false,
  onOpenChange,
  onMembershipChanged,
  onLeftTrip,
}: TripMembersPopoverProps) {
  const { api, user: currentUser } = useAuth();
  const rootRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const loadedHeaderKey = useRef("");

  const [data, setData] = useState<TripMembersResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);

  const [openRoleUserId, setOpenRoleUserId] = useState<string | null>(null);
  const [removeCandidate, setRemoveCandidate] = useState<TripMember | null>(null);
  const [revokeOnRemove, setRevokeOnRemove] = useState(true);
  const [confirmLeave, setConfirmLeave] = useState(false);
  const [leaving, setLeaving] = useState(false);

  const [inviteRole, setInviteRole] = useState<TripCollaboratorRole>("viewer");
  const [inviteExpiryDays, setInviteExpiryDays] = useState(7);
  const [creatingInvite, setCreatingInvite] = useState(false);
  const [createdInvite, setCreatedInvite] = useState<CreatedTripInvitationResponse | null>(null);
  const [copiedKey, setCopiedKey] = useState<string | null>(null);

  const count = trip.memberCount || 1;
  const isOwner = (data?.myRole ?? trip.role) === "owner";

  const flash = useCallback((msg: string) => {
    setStatusMessage(msg);
    window.setTimeout(() => {
      setStatusMessage((prev) => (prev === msg ? null : prev));
    }, 2800);
  }, []);

  const loadMembers = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const response = await api.listTripMembers(trip.id);
      setData(response);
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not load trip members.");
    } finally {
      setLoading(false);
    }
  }, [api, trip.id]);

  // Refresh the member list when opening, and load the header avatars on the Plan.
  useEffect(() => {
    const headerKey = `${trip.id}:${trip.memberCount}:${trip.role}`;
    if (!open && (!showAvatars || loadedHeaderKey.current === headerKey)) return;
    let cancelled = false;
    api
      .listTripMembers(trip.id)
      .then((response) => {
        if (!cancelled) {
          loadedHeaderKey.current = headerKey;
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
  }, [api, trip.id, trip.memberCount, trip.role, open, showAvatars]);

  const closePopover = useCallback(() => {
    setOpenRoleUserId(null);
    setConfirmLeave(false);
    setRemoveCandidate(null);
    onOpenChange(false);
  }, [onOpenChange]);

  useEffect(() => {
    if (!open) return;
    const onPointerDown = (event: PointerEvent) => {
      if (rootRef.current && !rootRef.current.contains(event.target as Node)) {
        closePopover();
      }
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        event.preventDefault();
        closePopover();
        triggerRef.current?.focus();
      }
    };
    document.addEventListener("pointerdown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [open, closePopover]);

  const handleRoleChange = async (member: TripMember, nextRole: TripCollaboratorRole) => {
    setBusyId(member.user.id);
    setError(null);
    try {
      await api.updateTripMember(trip.id, member.user.id, { role: nextRole });
      setOpenRoleUserId(null);
      flash(`${member.user.displayName || member.user.username} is now ${nextRole === "editor" ? "an Editor" : "a Viewer"}.`);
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
    try {
      await api.removeTripMember(trip.id, member.user.id, revokeOnRemove);
      if (revokeOnRemove) setCreatedInvite(null);
      setRemoveCandidate(null);
      setOpenRoleUserId(null);
      flash(`Removed @${member.user.username} from ${trip.title}.`);
      await loadMembers();
      onMembershipChanged();
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not remove member.");
    } finally {
      setBusyId(null);
    }
  };

  const handleConfirmLeave = async () => {
    setLeaving(true);
    setError(null);
    try {
      await api.leaveTrip(trip.id);
      onOpenChange(false);
      onLeftTrip();
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not leave trip.");
      setLeaving(false);
    }
  };

  const handleCreateInvite = async () => {
    setCreatingInvite(true);
    setError(null);
    setCopiedKey(null);
    try {
      const created = await api.createTripInvitation(trip.id, {
        role: inviteRole,
        expiresInDays: inviteExpiryDays,
      });
      setCreatedInvite(created);
      await loadMembers();
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not create trip invite link.");
    } finally {
      setCreatingInvite(false);
    }
  };

  const handleRevokeInvite = async (invitationId: string) => {
    setBusyId(invitationId);
    setError(null);
    try {
      await api.revokeTripInvitation(trip.id, invitationId);
      if (createdInvite?.invitation.id === invitationId) {
        setCreatedInvite(null);
      }
      flash("Invite link revoked.");
      await loadMembers();
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not revoke invite link.");
    } finally {
      setBusyId(null);
    }
  };

  const inviteUrl = createdInvite ? `${window.location.origin}${createdInvite.invitePath}` : null;
  const shareMessage = inviteUrl ? `Join my "${trip.title}" trip on Illuc: ${inviteUrl}` : "";

  const handleCopy = async (text: string, key: string, msg: string) => {
    const ok = await copyTextToClipboard(text);
    if (ok) {
      setCopiedKey(key);
      flash(msg);
      window.setTimeout(() => setCopiedKey((prev) => (prev === key ? null : prev)), 2000);
    }
  };

  const handleShareInstagram = async () => {
    if (!inviteUrl) return;
    if (typeof navigator !== "undefined" && typeof navigator.share === "function") {
      try {
        await navigator.share({ title: `${trip.title} on Illuc`, text: `Join "${trip.title}" on Illuc`, url: inviteUrl });
        return;
      } catch {
        // Fall through to copy link for desktop/dismissed sheet.
      }
    }
    await handleCopy(inviteUrl, "ig", "Link copied - paste into an Instagram DM.");
  };

  const handleShareNative = async () => {
    if (!inviteUrl) return;
    if (typeof navigator !== "undefined" && typeof navigator.share === "function") {
      try {
        await navigator.share({ title: `${trip.title} on Illuc`, text: `Join "${trip.title}" on Illuc`, url: inviteUrl });
        return;
      } catch {
        // Fall through to clipboard copy.
      }
    }
    await handleCopy(shareMessage, "native", "Invite message copied.");
  };

  const orderedMembers = data?.members
    ? [...data.members].sort((a, b) => (a.role === "owner" ? -1 : b.role === "owner" ? 1 : 0))
    : [];
  const activeInvites = data?.tripInvitations ?? [];

  return (
    <div className="trip-members-anchor" ref={rootRef}>
      <button
        ref={triggerRef}
        type="button"
        className={`trip-header-icon-btn trip-people-trigger h-12 justify-center ${showAvatars ? "w-auto p-0 border-0 bg-transparent" : "w-12"}`}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-label={isOwner ? "Trip members and invite link" : "Trip members"}
        title={isOwner ? "Trip members & invite" : "Trip members"}
        onClick={() => onOpenChange(!open)}
      >
        {showAvatars ? (
          <span className="inline-flex items-center px-1" aria-hidden="true">
            {orderedMembers.length ? orderedMembers.slice(0, 3).map((member, index) => (
              <span className={`${tripHeaderAvatarClass} ${memberAvatarPalette[index]}`} key={member.user.id}>
                {initials(member.user.displayName || member.user.username)}
              </span>
            )) : currentUser ? (
              <span className={`${tripHeaderAvatarClass} ${memberAvatarPalette[0]}`}>
                {initials(currentUser.displayName || currentUser.username)}
              </span>
            ) : (
              <span className={`${tripHeaderAvatarClass} ${memberAvatarPalette[0]}`}><UsersIcon size={16} /></span>
            )}
            {count > 3 && <span className={`${tripHeaderAvatarClass} bg-selected text-text-primary [@media_(max-width:_959px)]:hidden`}>+{count - 3}</span>}
            {isOwner && <span className={`${tripHeaderAvatarClass} trip-header-avatar--invite relative bg-surface text-text-primary`}><PlusIcon size={18} /></span>}
          </span>
        ) : <UsersIcon size={18} />}
      </button>

      {open && (
        <div
          className="trip-members-popover [@media_(max-width:_959px)]:[.trip-workspace-shell--floating_&]:top-[61px]"
          role="dialog"
          aria-label="Trip members"
        >
          <div className="trip-members-head">
            <div className="trip-members-head-title">
              <h3>Trip members</h3>
              <span className="trip-tab-count tabular">
                {orderedMembers.length || count}
              </span>
            </div>
            <button
              type="button"
              className="trip-members-close"
              aria-label="Close members"
              onClick={() => {
                onOpenChange(false);
                triggerRef.current?.focus();
              }}
            >
              <CloseIcon size={16} />
            </button>
          </div>

          <div className="trip-members-body">
            {error && (
              <div className="inline-banner inline-banner--error trip-members-banner" role="alert">
                <AlertIcon size={16} />
                <span>{error}</span>
              </div>
            )}
            {statusMessage && (
              <div className="inline-banner inline-banner--info trip-members-banner" role="status">
                <CheckIcon size={16} />
                <span>{statusMessage}</span>
              </div>
            )}

            <div className="trip-members-section">
              {loading && orderedMembers.length === 0 ? (
                <p className="muted-copy" role="status">Loading members...</p>
              ) : (
                <ul className="trip-members-list">
                  {orderedMembers.map((member, idx) => {
                    const isMe = member.user.id === currentUser?.id;
                    const isMemberOwner = member.role === "owner";
                    const canManage = isOwner && !isMemberOwner;
                    const roleMenuOpen = openRoleUserId === member.user.id;
                    const isBusy = busyId === member.user.id;
                    const roleLabel =
                      member.role === "owner" ? "Owner" : member.role === "editor" ? "Editor" : "Viewer";

                    return (
                      <li key={member.user.id} className="trip-member-item">
                        <div className="trip-member-row">
                          <span className={`trip-avatar ${AVATAR_TONES[idx % AVATAR_TONES.length]}`} aria-hidden="true">
                            {initials(member.user.displayName || member.user.username)}
                          </span>
                          <div className="trip-member-copy">
                            <div className="trip-member-name">
                              {member.user.displayName || member.user.username}
                              {isMe && <span className="trip-member-you"> (you)</span>}
                            </div>
                            <div className="trip-member-handle">@{member.user.username}</div>
                          </div>
                          {canManage ? (
                            <MemberRoleMenu
                              member={member}
                              roleLabel={roleLabel}
                              open={roleMenuOpen}
                              busy={isBusy}
                              onToggle={() =>
                                setOpenRoleUserId((prev) =>
                                  prev === member.user.id ? null : member.user.id,
                                )
                              }
                              onClose={() =>
                                setOpenRoleUserId((prev) =>
                                  prev === member.user.id ? null : prev,
                                )
                              }
                              onRoleChange={(nextRole) => void handleRoleChange(member, nextRole)}
                              onRequestRemove={() => {
                                setOpenRoleUserId(null);
                                setRevokeOnRemove(true);
                                setRemoveCandidate(member);
                              }}
                            />
                          ) : (
                            <span className="trip-role-pill">{roleLabel}</span>
                          )}
                        </div>
                      </li>
                    );
                  })}
                </ul>
              )}

              {removeCandidate && (
                <div className="trip-members-confirm" role="alertdialog" aria-label="Confirm member removal">
                  <p>Remove @{removeCandidate.user.username} from {trip.title}? Their offline copies will be cleared on their next successful sync.</p>
                  <label>
                    <input type="checkbox" checked={revokeOnRemove} onChange={(event) => setRevokeOnRemove(event.target.checked)} />
                    Revoke all current trip-join links
                  </label>
                  <div className="trip-members-confirm-actions">
                    <button type="button" className="btn btn-secondary btn-compact" disabled={Boolean(busyId)} onClick={() => setRemoveCandidate(null)}>Cancel</button>
                    <button type="button" className="btn btn-danger btn-compact" disabled={Boolean(busyId)} onClick={() => void handleRemoveMember(removeCandidate)}>Remove member</button>
                  </div>
                </div>
              )}
            </div>

            {isOwner && (
              <div className="trip-members-section">
                <div className="trip-members-sec-head">
                  <span className="trip-members-sec-label">Share invite link</span>
                  <div className="trip-seg" role="group" aria-label="Invite link permission">
                    <button
                      type="button"
                      aria-pressed={inviteRole === "editor"}
                      onClick={() => {
                        setInviteRole("editor");
                        setCreatedInvite(null);
                      }}
                    >
                      Editor
                    </button>
                    <button
                      type="button"
                      aria-pressed={inviteRole === "viewer"}
                      onClick={() => {
                        setInviteRole("viewer");
                        setCreatedInvite(null);
                      }}
                    >
                      Viewer
                    </button>
                  </div>
                </div>

                {inviteUrl && createdInvite ? (
                  <>
                    <div className="trip-invite-box">
                      <span className="trip-invite-url" title={inviteUrl}>
                        {inviteUrl}
                      </span>
                      <button
                        type="button"
                        className="trip-invite-copy"
                        onClick={() => void handleCopy(inviteUrl, "link", "Invite link copied.")}
                      >
                        {copiedKey === "link" ? <CheckIcon size={14} /> : <CopyIcon size={14} />}
                        <span>{copiedKey === "link" ? "Copied" : "Copy"}</span>
                      </button>
                    </div>
                    <p className="trip-members-hint">
                      Existing Illuc users join as{" "}
                      <strong>{createdInvite.invitation.role === "editor" ? "Editor" : "Viewer"}</strong> ·
                      expires {formatRelativeTimestamp(createdInvite.invitation.expiresAt)}. Does not allow
                      new account registration.
                    </p>
                    <div className="trip-share-socials">
                      <a
                        className="trip-social-btn"
                        href={`https://wa.me/?text=${encodeURIComponent(shareMessage)}`}
                        target="_blank"
                        rel="noopener noreferrer"
                      >
                        <WhatsAppIcon size={18} />
                        <span>WhatsApp</span>
                      </a>
                      <button
                        type="button"
                        className="trip-social-btn"
                        onClick={() => void handleShareInstagram()}
                      >
                        <InstagramIcon size={18} />
                        <span>Instagram</span>
                      </button>
                      <a
                        className="trip-social-btn"
                        href={`https://t.me/share/url?url=${encodeURIComponent(inviteUrl)}&text=${encodeURIComponent(`Join my "${trip.title}" trip on Illuc`)}`}
                        target="_blank"
                        rel="noopener noreferrer"
                      >
                        <TelegramIcon size={18} />
                        <span>Telegram</span>
                      </a>
                      <button
                        type="button"
                        className="trip-social-btn"
                        onClick={() => void handleShareNative()}
                      >
                        <ShareIcon size={18} />
                        <span>More</span>
                      </button>
                    </div>
                  </>
                ) : (
                  <div className="trip-invite-create">
                    <div className="trip-invite-create-row">
                      <select
                        className="trip-invite-expiry"
                        aria-label="Invite link expiry"
                        value={inviteExpiryDays}
                        onChange={(e) => setInviteExpiryDays(Number(e.target.value))}
                      >
                        <option value={1}>Expires in 1 day</option>
                        <option value={7}>Expires in 7 days</option>
                        <option value={14}>Expires in 14 days</option>
                        <option value={30}>Expires in 30 days</option>
                      </select>
                      <button
                        type="button"
                        className="btn btn-primary btn-compact"
                        disabled={creatingInvite}
                        onClick={() => void handleCreateInvite()}
                      >
                        <LinkIcon size={15} />
                        <span>{creatingInvite ? "Creating..." : "Create link"}</span>
                      </button>
                    </div>
                    <p className="trip-members-hint">
                      Share a link for existing Illuc users to join as{" "}
                      {inviteRole === "editor" ? "Editor" : "Viewer"}. New accounts can only be invited from
                      global Settings.
                    </p>
                  </div>
                )}

                {activeInvites.length > 0 && (
                  <div className="trip-active-invites">
                    <div className="trip-members-sec-label">Active links ({activeInvites.length})</div>
                    <ul className="trip-active-invites-list">
                      {activeInvites.map((inv) => (
                        <li key={inv.id} className="trip-active-invite-row">
                          <div className="trip-active-invite-meta">
                            <strong>{inv.role === "editor" ? "Editor" : "Viewer"} link</strong>
                            <span>
                              Expires {formatRelativeTimestamp(inv.expiresAt)}
                              {inv.usesCount > 0
                                ? ` · ${inv.usesCount} ${inv.usesCount === 1 ? "join" : "joins"}`
                                : ""}
                            </span>
                          </div>
                          <button
                            type="button"
                            className="btn-link trip-revoke-link"
                            disabled={busyId === inv.id}
                            onClick={() => void handleRevokeInvite(inv.id)}
                          >
                            Revoke
                          </button>
                        </li>
                      ))}
                    </ul>
                  </div>
                )}
              </div>
            )}

            {!isOwner && (
              <div className="trip-members-section">
                {confirmLeave ? (
                  <div className="trip-members-confirm" role="alertdialog" aria-label="Confirm leaving trip">
                    <p>Leave <strong>{trip.title}</strong>? You will need a new invite link to rejoin.</p>
                    <div className="trip-members-confirm-actions">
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
                        {leaving ? "Leaving..." : "Leave trip"}
                      </button>
                    </div>
                  </div>
                ) : (
                  <button
                    type="button"
                    className="trip-pop-item trip-pop-item--danger"
                    onClick={() => setConfirmLeave(true)}
                  >
                    <LogOutIcon size={15} />
                    <span>Leave trip</span>
                  </button>
                )}
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
