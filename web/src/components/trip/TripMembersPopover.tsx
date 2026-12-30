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

import {
  btnClass,
  btnLinkClass,
  inlineBannerClass,
  mutedCopyClass,
} from "../uiClasses";

const tripRolePillClass =
  "inline-flex items-center gap-1 min-h-7.5 px-2.5 py-1 border border-solid border-divider rounded-full " +
  "bg-surface-subtle text-text-secondary text-[0.75rem] font-semibold whitespace-nowrap";

const tripRoleMenuClass =
  "trip-role-menu fixed z-90 min-w-61 max-w-[calc(100vw_-_24px)] p-[5px] border border-solid border-divider " +
  "rounded-[14px] bg-surface shadow-dialog grid gap-0.5";

const tripPopItemClass =
  "flex items-center gap-2.5 w-full min-h-9.5 px-2.5 py-0 border-0 rounded-[9px] bg-transparent text-text-primary " +
  "text-[0.875rem] font-[530] text-left cursor-pointer [&:hover:not(:disabled)]:bg-surface-subtle";

const tripPopItemDangerClass =
  "text-[#c62828] [[data-resolved-theme=dark]_&]:text-[#f87171] " +
  "[&:hover:not(:disabled)]:[background:color-mix(in_srgb,currentColor_10%,transparent)]";

const tripPeopleTriggerClass =
  "inline-flex items-center gap-2 min-h-11 border-solid border-transparent rounded-full " +
  "bg-transparent text-inherit cursor-pointer [transition:background_150ms_ease,border-color_150ms_ease] " +
  "[&:hover]:bg-surface-subtle [&:hover]:border-divider [&[aria-expanded=true]]:bg-surface-subtle " +
  "[&[aria-expanded=true]]:border-divider";

const tripMembersPopoverClass =
  "trip-members-popover absolute top-[calc(100%_+_8px)] right-0 z-60 w-[min(392px,calc(100vw_-_24px))] " +
  "max-h-[calc(100dvh_-_96px)] flex flex-col border border-solid border-divider rounded-[18px] bg-surface " +
  "shadow-dialog overflow-hidden [@media_(max-width:_900px)]:fixed [@media_(max-width:_900px)]:top-16.5 " +
  "[@media_(max-width:_900px)]:right-3 [@media_(max-width:_900px)]:left-3 [@media_(max-width:_900px)]:w-auto";

const tripMembersHeadClass =
  "flex items-center justify-between pt-[13px] pr-[13px] pb-[11px] pl-4.5 border-b [border-bottom-style:solid] " +
  "border-b-divider flex-none [&_h3]:m-0 [&_h3]:text-[1rem] [&_h3]:font-[670]";

const tripMembersCloseClass =
  "inline-flex items-center justify-center w-8.5 h-8.5 border-0 rounded-[10px] bg-transparent text-text-secondary " +
  "cursor-pointer [&:hover]:bg-surface-subtle [&:hover]:text-text-primary";

const tripAvatarClass =
  "trip-avatar inline-grid place-items-center w-8.5 h-8.5 rounded-[50%] text-[0.75rem] font-bold border-2 " +
  "border-solid border-surface flex-none [&.av-0]:bg-[#dfdacf] [&.av-0]:text-[#453f35] [&.av-1]:bg-[#d1dfe4] " +
  "[&.av-1]:text-[#2f4249] [&.av-2]:bg-[#e3d7df] [&.av-2]:text-[#4d3444] [&.av-3]:bg-[#d5e2d5] " +
  "[&.av-3]:text-[#2f4733] [&.av-4]:bg-[#e5ddd0] [&.av-4]:text-[#4d3e2b] [.trip-member-row_&]:border-0";

const tripSegClass =
  "inline-flex p-0.5 rounded-full border border-solid border-divider bg-surface-subtle [&_button]:min-h-6.5 " +
  "[&_button]:px-2.5 [&_button]:py-0 [&_button]:border-0 [&_button]:rounded-full [&_button]:bg-transparent " +
  "[&_button]:text-text-secondary [&_button]:text-[0.75rem] [&_button]:font-semibold [&_button]:cursor-pointer " +
  "[&_button[aria-pressed=true]]:bg-surface [&_button[aria-pressed=true]]:text-text-primary " +
  "[&_button[aria-pressed=true]]:[box-shadow:0_1px_3px_rgba(0,0,0,0.12)]";

const tripInviteCopyClass =
  "trip-invite-copy inline-flex items-center gap-[5px] min-h-8 px-2.5 py-0 border border-solid border-divider " +
  "rounded-lg bg-surface text-text-primary text-[0.78rem] font-semibold cursor-pointer flex-none " +
  "[&:hover]:bg-surface-subtle";

const tripSocialBtnClass =
  "inline-flex flex-col items-center justify-center gap-1 min-h-13.5 px-1 py-1.5 border border-solid border-divider " +
  "rounded-xl bg-surface text-text-primary text-[0.72rem] font-semibold no-underline cursor-pointer " +
  "[&:hover]:bg-surface-subtle";

const tripHeaderAvatarClass =
  "trip-header-avatar grid place-items-center w-9 h-9 border-2 border-solid border-surface rounded-[50%] " +
  "text-[.75rem] font-[650] [.trip-header-avatar+&]:-ml-2 " +
  "[@media_(max-width:_959px)]:w-[31px] [@media_(max-width:_959px)]:h-[31px] " +
  "[@media_(max-width:_959px)]:text-[.6875rem] [@media_(max-width:_959px)]:[.trip-header-avatar+&]:ml-[-7px]";

const memberAvatarPalette = [
  "bg-[#222426] text-white",
  "bg-[#dadce0] text-[#30343b]",
  "bg-[#696e77] text-white",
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
    <div className="relative flex-none">
      <button
        ref={triggerRef}
        type="button"
        className={`${tripRolePillClass} trip-role-pill--btn text-text-primary cursor-pointer [&:hover]:border-text-secondary`}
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
          className={tripRoleMenuClass}
          data-placement={floating?.placement ?? "bottom"}
          style={floating?.style}
          role="menu"
          aria-label={`Role for ${member.user.username}`}
        >
          <button
            type="button"
            role="menuitemradio"
            aria-checked={member.role === "editor"}
            className={`${tripPopItemClass} ${member.role === "editor" ? "font-[640]" : ""}`}
            disabled={busy}
            onClick={() => onRoleChange("editor")}
          >
            <span>Editor</span>
            <span className="ml-auto text-[0.75rem] text-text-secondary font-[480]">Edit stops &amp; tickets</span>
            {member.role === "editor" && <CheckIcon size={14} />}
          </button>
          <button
            type="button"
            role="menuitemradio"
            aria-checked={member.role === "viewer"}
            className={`${tripPopItemClass} ${member.role === "viewer" ? "font-[640]" : ""}`}
            disabled={busy}
            onClick={() => onRoleChange("viewer")}
          >
            <span>Viewer</span>
            <span className="ml-auto text-[0.75rem] text-text-secondary font-[480]">Own tickets only</span>
            {member.role === "viewer" && <CheckIcon size={14} />}
          </button>
          <div className="h-px bg-divider mx-1 my-1" role="separator" />
          <button
            type="button"
            role="menuitem"
            className={`${tripPopItemClass} ${tripPopItemDangerClass}`}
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
    <div className="relative" ref={rootRef}>
      <button
        ref={triggerRef}
        type="button"
        className={`trip-header-icon-btn ${tripPeopleTriggerClass} h-12 justify-center ${showAvatars ? "w-auto p-0 border-0" : "w-12 border pt-1 pr-2 pb-1 pl-2.5"}`}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-label={isOwner ? "Trip members and invite link" : "Trip members"}
        title={isOwner ? "Trip members & invite" : "Trip members"}
        onClick={() => onOpenChange(!open)}
      >
        {showAvatars ? (
          <>
            <span className="hidden size-11 items-center justify-center rounded-full bg-surface-subtle max-[480px]:inline-flex [@media(min-width:640px)_and_(max-width:959px)_and_(max-height:480px)]:inline-flex" aria-hidden="true">
              <UsersIcon size={18} />
            </span>
            <span className="inline-flex items-center px-1 max-[480px]:hidden [@media(min-width:640px)_and_(max-width:959px)_and_(max-height:480px)]:hidden" aria-hidden="true">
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
          </>
        ) : <UsersIcon size={18} />}
      </button>

      {open && (
        <div
          className={`${tripMembersPopoverClass} [@media_(max-width:_959px)]:[.trip-workspace-shell--floating_&]:top-[61px]`}
          role="dialog"
          aria-label="Trip members"
        >
          <div className={tripMembersHeadClass}>
            <div className="flex items-center gap-2">
              <h3>Trip members</h3>
              <span className="inline-flex items-center justify-center min-w-5 h-5 px-1.5 rounded-pill bg-surface text-text-secondary text-[0.75rem] font-bold tabular-nums">
                {orderedMembers.length || count}
              </span>
            </div>
            <button
              type="button"
              className={tripMembersCloseClass}
              aria-label="Close members"
              onClick={() => {
                onOpenChange(false);
                triggerRef.current?.focus();
              }}
            >
              <CloseIcon size={16} />
            </button>
          </div>

          <div className="overflow-y-auto flex-1 min-h-0">
            {error && (
              <div className={inlineBannerClass("error", "mx-4 mt-3 mb-0")} role="alert">
                <AlertIcon size={16} />
                <span>{error}</span>
              </div>
            )}
            {statusMessage && (
              <div className={inlineBannerClass("info", "mx-4 mt-3 mb-0")} role="status">
                <CheckIcon size={16} />
                <span>{statusMessage}</span>
              </div>
            )}

            <div className="px-4.5 py-3.5 border-b [border-bottom-style:solid] border-b-divider last:border-b-0">
              {loading && orderedMembers.length === 0 ? (
                <p className={mutedCopyClass} role="status">Loading members...</p>
              ) : (
                <ul className="list-none m-0 p-0 grid gap-2">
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
                        <div className="trip-member-row flex items-center gap-2.5 min-h-10.5">
                          <span className={`${tripAvatarClass} ${AVATAR_TONES[idx % AVATAR_TONES.length]}`} aria-hidden="true">
                            {initials(member.user.displayName || member.user.username)}
                          </span>
                          <div className="min-w-0 flex-1">
                            <div className="text-[0.875rem] font-semibold leading-[1.25] overflow-hidden text-ellipsis whitespace-nowrap">
                              {member.user.displayName || member.user.username}
                              {isMe && <span className="font-[480] text-text-secondary"> (you)</span>}
                            </div>
                            <div className="text-[0.75rem] text-text-secondary">@{member.user.username}</div>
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
                            <span className={tripRolePillClass}>{roleLabel}</span>
                          )}
                        </div>
                      </li>
                    );
                  })}
                </ul>
              )}

              {removeCandidate && (
                <div className="mt-2.5 p-3 border border-solid border-divider rounded-xl bg-surface-subtle text-[0.8125rem] [&_p]:mx-0 [&_p]:mt-0 [&_p]:mb-2.5" role="alertdialog" aria-label="Confirm member removal">
                  <p>Remove @{removeCandidate.user.username} from {trip.title}? Their offline copies will be cleared on their next successful sync.</p>
                  <label>
                    <input type="checkbox" checked={revokeOnRemove} onChange={(event) => setRevokeOnRemove(event.target.checked)} />
                    Revoke all current trip-join links
                  </label>
                  <div className="flex justify-end gap-2">
                    <button type="button" className={btnClass("secondary", { compact: true })} disabled={Boolean(busyId)} onClick={() => setRemoveCandidate(null)}>Cancel</button>
                    <button type="button" className={btnClass("danger", { compact: true })} disabled={Boolean(busyId)} onClick={() => void handleRemoveMember(removeCandidate)}>Remove member</button>
                  </div>
                </div>
              )}
            </div>

            {isOwner && (
              <div className="px-4.5 py-3.5 border-b [border-bottom-style:solid] border-b-divider last:border-b-0">
                <div className="flex items-center justify-between gap-2 mb-2.5">
                  <span className="text-[0.75rem] font-[650] text-text-secondary">Share invite link</span>
                  <div className={tripSegClass} role="group" aria-label="Invite link permission">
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
                    <div className="flex items-center gap-2 pt-1.5 pr-1.5 pb-1.5 pl-3 border border-solid border-divider rounded-xl bg-surface-subtle">
                      <span className="flex-1 min-w-0 [font-family:ui-monospace,SFMono-Regular,Menlo,monospace] text-[0.78rem] whitespace-nowrap overflow-hidden text-ellipsis" title={inviteUrl}>
                        {inviteUrl}
                      </span>
                      <button
                        type="button"
                        className={tripInviteCopyClass}
                        onClick={() => void handleCopy(inviteUrl, "link", "Invite link copied.")}
                      >
                        {copiedKey === "link" ? <CheckIcon size={14} /> : <CopyIcon size={14} />}
                        <span>{copiedKey === "link" ? "Copied" : "Copy"}</span>
                      </button>
                    </div>
                    <p className="mx-0 mt-2 mb-0 text-[0.75rem] text-text-secondary leading-[1.4]">
                      Existing Illuc users join as{" "}
                      <strong>{createdInvite.invitation.role === "editor" ? "Editor" : "Viewer"}</strong> ·
                      expires {formatRelativeTimestamp(createdInvite.invitation.expiresAt)}. Does not allow
                      new account registration.
                    </p>
                    <div className="grid grid-cols-[repeat(4,1fr)] gap-1.5 mt-2.5">
                      <a
                        className={tripSocialBtnClass}
                        href={`https://wa.me/?text=${encodeURIComponent(shareMessage)}`}
                        target="_blank"
                        rel="noopener noreferrer"
                      >
                        <WhatsAppIcon size={18} />
                        <span>WhatsApp</span>
                      </a>
                      <button
                        type="button"
                        className={tripSocialBtnClass}
                        onClick={() => void handleShareInstagram()}
                      >
                        <InstagramIcon size={18} />
                        <span>Instagram</span>
                      </button>
                      <a
                        className={tripSocialBtnClass}
                        href={`https://t.me/share/url?url=${encodeURIComponent(inviteUrl)}&text=${encodeURIComponent(`Join my "${trip.title}" trip on Illuc`)}`}
                        target="_blank"
                        rel="noopener noreferrer"
                      >
                        <TelegramIcon size={18} />
                        <span>Telegram</span>
                      </a>
                      <button
                        type="button"
                        className={tripSocialBtnClass}
                        onClick={() => void handleShareNative()}
                      >
                        <ShareIcon size={18} />
                        <span>More</span>
                      </button>
                    </div>
                  </>
                ) : (
                  <div className="trip-invite-create">
                    <div className="flex gap-2 items-center">
                      <select
                        className="flex-1 min-w-0 min-h-9.5 px-2.5 py-0 border border-solid border-divider rounded-[10px] bg-surface-subtle text-text-primary text-[0.8125rem]"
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
                        className={btnClass("primary", { compact: true })}
                        disabled={creatingInvite}
                        onClick={() => void handleCreateInvite()}
                      >
                        <LinkIcon size={15} />
                        <span>{creatingInvite ? "Creating..." : "Create link"}</span>
                      </button>
                    </div>
                    <p className="mx-0 mt-2 mb-0 text-[0.75rem] text-text-secondary leading-[1.4]">
                      Share a link for existing Illuc users to join as{" "}
                      {inviteRole === "editor" ? "Editor" : "Viewer"}. New accounts can only be invited from
                      global Settings.
                    </p>
                  </div>
                )}

                {activeInvites.length > 0 && (
                  <div className="mt-3.5 pt-3 border-t [border-top-style:solid] border-t-divider">
                    <div className="text-[0.75rem] font-[650] text-text-secondary">Active links ({activeInvites.length})</div>
                    <ul className="list-none mx-0 mt-2 mb-0 p-0 grid gap-2">
                      {activeInvites.map((inv) => (
                        <li key={inv.id} className="flex items-center justify-between gap-2.5">
                          <div className="grid gap-px text-[0.75rem] text-text-secondary [&_strong]:text-[0.8125rem] [&_strong]:text-text-primary">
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
                            className={btnLinkClass({
                              textSize: "text-[0.78rem]",
                              textColor: "text-[#c62828] [[data-resolved-theme=dark]_&]:text-[#f87171]",
                            })}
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
              <div className="px-4.5 py-3.5 border-b [border-bottom-style:solid] border-b-divider last:border-b-0">
                {confirmLeave ? (
                  <div className="mt-2.5 p-3 border border-solid border-divider rounded-xl bg-surface-subtle text-[0.8125rem] [&_p]:mx-0 [&_p]:mt-0 [&_p]:mb-2.5" role="alertdialog" aria-label="Confirm leaving trip">
                    <p>Leave <strong>{trip.title}</strong>? You will need a new invite link to rejoin.</p>
                    <div className="flex justify-end gap-2">
                      <button
                        type="button"
                        className={btnClass("secondary", { compact: true })}
                        disabled={leaving}
                        onClick={() => setConfirmLeave(false)}
                      >
                        Cancel
                      </button>
                      <button
                        type="button"
                        className={btnClass("danger", { compact: true })}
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
                    className={`${tripPopItemClass} ${tripPopItemDangerClass}`}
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
