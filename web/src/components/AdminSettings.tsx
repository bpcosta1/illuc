import { useEffect, useId, useState, type FormEvent } from "react";
import { isApiError } from "../api/client";
import type {
  AdminUserInfo,
  CreatedInvitationResponse,
  InstanceRole,
  InvitationInfo,
} from "../api/types";
import { useAuth } from "../lib/auth";
import { copyTextToClipboard } from "../lib/clipboard";
import { formatRelativeTimestamp } from "../lib/dates";
import { getInitials, type AdminSummary } from "../lib/settingsHelpers";
import {
  AlertIcon,
  CheckIcon,
  CopyIcon,
  KeyIcon,
  LinkIcon,
  PlusIcon,
  ShieldIcon,
  TrashIcon,
  UserPlusIcon,
} from "./Icons";
import { ChoiceField, ExpiryField } from "./Pickers";
import {
  settingsCardClass,
  settingsCardDescriptionClass,
  settingsCardHeadingClass,
  settingsListCardClass,
  settingsRowClass,
  settingsRowDescriptionClass,
  settingsRowTitleClass,
  settingsSymbolClass,
} from "./settingsClasses";
import {
  btnClass,
  dialogActionsClass,
  fieldClass,
  fieldLabelClass,
  formStackClass,
  inlineBannerClass,
  inputClass,
  metaTextClass,
  mutedCopyClass,
  mutedInlineClass,
  pillClass,
} from "./uiClasses";

const segmentClass =
  "min-h-10 px-4 py-0 border-0 rounded-[9px] bg-transparent text-text-secondary text-[0.875rem] font-[580] " +
  "[transition:background-color_var(--transition-fast),color_var(--transition-fast),box-shadow_var(--transition-fast)] " +
  "[@media_(max-width:_760px)]:flex-1 [@media_(max-width:_760px)]:px-3 [@media_(max-width:_760px)]:py-0 " +
  "[&:hover]:text-text-primary aria-selected:bg-surface aria-selected:text-text-primary aria-selected:shadow-soft";


type AdminTab = "users" | "invitations";

interface AdminSettingsProps {
  onSummaryChange?: (summary: AdminSummary) => void;
}

export function AdminSettings({ onSummaryChange }: AdminSettingsProps) {
  const { api, user: currentUser } = useAuth();
  const formId = useId();

  const [tab, setTab] = useState<AdminTab>("users");
  const [users, setUsers] = useState<AdminUserInfo[]>([]);
  const [invitations, setInvitations] = useState<InvitationInfo[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);

  // Create user form
  const [newUsername, setNewUsername] = useState("");
  const [newDisplayName, setNewDisplayName] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [newRole, setNewRole] = useState<InstanceRole>("user");
  const [creatingUser, setCreatingUser] = useState(false);

  // Password reset inline panel
  const [resetTarget, setResetTarget] = useState<AdminUserInfo | null>(null);
  const [resetPassword, setResetPassword] = useState("");
  const [resetting, setResetting] = useState(false);

  // Create invitation form
  const [expiresInDays, setExpiresInDays] = useState("7");
  const [inviteNote, setInviteNote] = useState("");
  const [creatingInvite, setCreatingInvite] = useState(false);
  const [createdInvite, setCreatedInvite] = useState<CreatedInvitationResponse | null>(null);
  const [copiedLink, setCopiedLink] = useState(false);

  useEffect(() => {
    let cancelled = false;
    Promise.all([api.listAdminUsers(), api.listAdminInvitations()])
      .then(([usersResp, invitesResp]) => {
        if (!cancelled) {
          setUsers(usersResp.users);
          setInvitations(invitesResp.invitations);
          setError(null);
          setLoading(false);
        }
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          setError(isApiError(err) ? err.message : "Could not load instance data.");
          setLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [api]);

  const pendingInviteCount = invitations.filter((inv) => inv.status === "pending").length;

  useEffect(() => {
    if (!loading) {
      onSummaryChange?.({
        userCount: users.length,
        pendingInviteCount,
      });
    }
  }, [loading, onSummaryChange, pendingInviteCount, users.length]);

  const handleCreateUser = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setStatusMessage(null);

    if (!newUsername.trim()) {
      setError("Enter a username for the new account.");
      return;
    }
    if (newPassword.length < 8) {
      setError("Password must be at least 8 characters.");
      return;
    }

    setCreatingUser(true);
    try {
      const created = await api.createAdminUser({
        username: newUsername.trim(),
        displayName: newDisplayName.trim() || null,
        password: newPassword,
        role: newRole,
      });
      setUsers((prev) => [...prev, created].sort((a, b) => a.username.localeCompare(b.username)));
      setNewUsername("");
      setNewDisplayName("");
      setNewPassword("");
      setNewRole("user");
      setStatusMessage(`Created account @${created.username}.`);
    } catch (err) {
      if (isApiError(err) && err.fields.length > 0) {
        setError(err.fields.map((f) => `${f.field}: ${f.message}`).join(" "));
      } else {
        setError(isApiError(err) ? err.message : "Could not create user.");
      }
    } finally {
      setCreatingUser(false);
    }
  };

  const handleToggleStatus = async (target: AdminUserInfo) => {
    setBusyId(target.id);
    setError(null);
    setStatusMessage(null);
    const nextStatus = target.status === "active" ? "disabled" : "active";
    try {
      const updated = await api.updateAdminUser(target.id, { status: nextStatus });
      setUsers((prev) => prev.map((u) => (u.id === updated.id ? updated : u)));
      setStatusMessage(
        nextStatus === "disabled"
          ? `Disabled @${updated.username} and revoked active sessions.`
          : `Re-enabled @${updated.username}.`,
      );
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not update user status.");
    } finally {
      setBusyId(null);
    }
  };

  const handleToggleRole = async (target: AdminUserInfo) => {
    setBusyId(target.id);
    setError(null);
    setStatusMessage(null);
    const nextRole: InstanceRole = target.role === "admin" ? "user" : "admin";
    try {
      const updated = await api.updateAdminUser(target.id, { role: nextRole });
      setUsers((prev) => prev.map((u) => (u.id === updated.id ? updated : u)));
      setStatusMessage(
        `Changed @${updated.username} to ${nextRole === "admin" ? "Administrator" : "User"}.`,
      );
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not update user role.");
    } finally {
      setBusyId(null);
    }
  };

  const handleResetPassword = async (event: FormEvent) => {
    event.preventDefault();
    if (!resetTarget) return;
    setError(null);
    setStatusMessage(null);

    if (resetPassword.length < 8) {
      setError("New password must be at least 8 characters.");
      return;
    }

    setResetting(true);
    try {
      await api.resetAdminUserPassword(resetTarget.id, { newPassword: resetPassword });
      setUsers((prev) =>
        prev.map((u) => (u.id === resetTarget.id ? { ...u, activeSessionCount: 0 } : u)),
      );
      setStatusMessage(
        `Reset password for @${resetTarget.username} and revoked all active sessions.`,
      );
      setResetTarget(null);
      setResetPassword("");
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not reset password.");
    } finally {
      setResetting(false);
    }
  };

  const handleCreateInvitation = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setStatusMessage(null);
    setCopiedLink(false);

    setCreatingInvite(true);
    try {
      const created = await api.createAdminInvitation({
        expiresInDays: Number(expiresInDays) || 7,
        note: inviteNote.trim() || null,
      });
      setCreatedInvite(created);
      setInvitations((prev) => [created.invitation, ...prev]);
      setInviteNote("");
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not create invitation link.");
    } finally {
      setCreatingInvite(false);
    }
  };

  const handleRevokeInvitation = async (invitationId: string) => {
    setBusyId(invitationId);
    setError(null);
    setStatusMessage(null);
    try {
      await api.revokeAdminInvitation(invitationId);
      setInvitations((prev) =>
        prev.map((inv) =>
          inv.id === invitationId
            ? { ...inv, status: "revoked", revokedAt: new Date().toISOString() }
            : inv,
        ),
      );
      if (createdInvite?.invitation.id === invitationId) {
        setCreatedInvite(null);
      }
      setStatusMessage("Invitation revoked.");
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
    <div className="flex flex-col gap-5">
      <div className="inline-flex self-start bg-surface-subtle rounded-xl p-1 gap-1 max-w-full flex-wrap
             [@media_(max-width:_760px)]:w-full" role="tablist" aria-label="Administration sections">
        <button
          type="button"
          role="tab"
          className={segmentClass}
          aria-selected={tab === "users"}
          onClick={() => {
            setTab("users");
            setError(null);
          }}
        >
          Users ({users.length})
        </button>
        <button
          type="button"
          role="tab"
          className={segmentClass}
          aria-selected={tab === "invitations"}
          onClick={() => {
            setTab("invitations");
            setError(null);
          }}
        >
          Invitations ({pendingInviteCount} pending)
        </button>
      </div>

      {error && (
        <div className={inlineBannerClass("error")} role="alert">
          <AlertIcon size={18} />
          <span>{error}</span>
        </div>
      )}

      {statusMessage && (
        <div className={inlineBannerClass("info")} role="status">
          <CheckIcon size={18} />
          <span>{statusMessage}</span>
        </div>
      )}

      {loading ? (
        <section className={settingsCardClass}>
          <p className={mutedCopyClass}>Loading instance accounts...</p>
        </section>
      ) : tab === "users" ? (
        <>
          <section className={settingsCardClass} aria-label="Provision user account">
            <div className="flex items-center gap-3.5 min-w-0 flex-1">
              <span className={settingsSymbolClass} aria-hidden="true">
                <UserPlusIcon size={20} />
              </span>
              <div>
                <h3 className={settingsCardHeadingClass}>Provision user account</h3>
                <p className={settingsCardDescriptionClass}>
                  Create an account directly with an initial password and role.
                </p>
              </div>
            </div>

            <form
              onSubmit={(e) => void handleCreateUser(e)}
              className={`${formStackClass} mt-5`}
              noValidate
            >
              <div className="grid grid-cols-1 gap-3 min-[640px]:grid-cols-2">
                <div className={fieldClass}>
                  <label htmlFor={`${formId}-new-username`} className={fieldLabelClass}>
                    Username
                  </label>
                  <input
                    id={`${formId}-new-username`}
                    type="text"
                    className={inputClass()}
                    value={newUsername}
                    onChange={(e) => setNewUsername(e.target.value)}
                    autoCapitalize="none"
                    spellCheck={false}
                    placeholder="e.g. maria"
                    maxLength={32}
                    required
                  />
                </div>
                <div className={fieldClass}>
                  <label htmlFor={`${formId}-new-display`} className={fieldLabelClass}>
                    Display name <span className={mutedInlineClass}>(optional)</span>
                  </label>
                  <input
                    id={`${formId}-new-display`}
                    type="text"
                    className={inputClass()}
                    value={newDisplayName}
                    onChange={(e) => setNewDisplayName(e.target.value)}
                    placeholder="e.g. Maria Silva"
                    maxLength={80}
                  />
                </div>
              </div>
              <div className="grid grid-cols-1 gap-3 min-[640px]:grid-cols-2">
                <div className={fieldClass}>
                  <label htmlFor={`${formId}-new-password`} className={fieldLabelClass}>
                    Initial password
                  </label>
                  <input
                    id={`${formId}-new-password`}
                    type="password"
                    className={inputClass()}
                    value={newPassword}
                    onChange={(e) => setNewPassword(e.target.value)}
                    autoComplete="new-password"
                    placeholder="At least 8 characters"
                    minLength={8}
                    maxLength={128}
                    required
                  />
                </div>
                <div className={fieldClass}>
                  <ChoiceField
                    label="Instance role"
                    value={newRole}
                    onChange={(role) => setNewRole(role as InstanceRole)}
                    options={[
                      ["user", "User"],
                      ["admin", "Administrator"],
                    ]}
                  />
                </div>
              </div>
              <div>
                <button
                  type="submit"
                  className={btnClass("primary", { compact: true })}
                  disabled={creatingUser}
                >
                  <PlusIcon size={16} />
                  <span>{creatingUser ? "Creating..." : "Create user"}</span>
                </button>
              </div>
            </form>
          </section>

          {resetTarget && (
            <section
              className="border border-solid border-action rounded-surface bg-surface-subtle px-6 py-5.5
                [@media_(max-width:_760px)]:p-4.5 [@media_(max-width:_760px)]:rounded-[18px]"
              aria-label={`Reset password for @${resetTarget.username}`}
            >
              <div className="flex items-center gap-3.5 min-w-0 flex-1">
                <span className={settingsSymbolClass} aria-hidden="true">
                  <KeyIcon size={20} />
                </span>
                <div>
                  <h3 className={settingsCardHeadingClass}>
                    Reset password for @{resetTarget.username}
                  </h3>
                  <p className={settingsCardDescriptionClass}>
                    All active sessions for @{resetTarget.username} will be revoked immediately.
                  </p>
                </div>
              </div>

              <form
                onSubmit={(e) => void handleResetPassword(e)}
                className={`${formStackClass} mt-5`}
                noValidate
              >
                <div className={fieldClass}>
                  <label htmlFor={`${formId}-reset-pw`} className={fieldLabelClass}>
                    New password
                  </label>
                  <input
                    id={`${formId}-reset-pw`}
                    type="password"
                    className={inputClass()}
                    value={resetPassword}
                    onChange={(e) => setResetPassword(e.target.value)}
                    autoComplete="new-password"
                    placeholder="At least 8 characters"
                    minLength={8}
                    maxLength={128}
                    required
                  />
                </div>
                <div className={dialogActionsClass}>
                  <button
                    type="button"
                    className={btnClass("secondary", { compact: true })}
                    onClick={() => {
                      setResetTarget(null);
                      setResetPassword("");
                    }}
                  >
                    Cancel
                  </button>
                  <button
                    type="submit"
                    className={btnClass("primary", { compact: true })}
                    disabled={resetting}
                  >
                    <span>{resetting ? "Resetting..." : "Set new password"}</span>
                  </button>
                </div>
              </form>
            </section>
          )}

          <div className="flex flex-col gap-3">
            <h3 className="mx-0 mt-0.5 mb-0 text-[1.25rem] font-[650] tracking-[-0.036em] leading-[1.25] text-text-primary">Accounts</h3>
            <section className={settingsListCardClass} aria-label="User accounts">
              <ul className="list-none m-0 p-0 [&>li+li]:border-t [&>li+li]:[border-top-style:solid] [&>li+li]:border-t-divider">
                {users.map((account) => {
                  const isSelf = account.id === currentUser?.id;
                  const isBusy = busyId === account.id;
                  return (
                    <li key={account.id} className={settingsRowClass}>
                      <span className="grid place-items-center flex-none rounded-[50%] bg-action text-on-action font-[680]
                              tracking-[0] w-11 h-11 text-[0.875rem] [@media_(max-width:_760px)]:w-9.5
                              [@media_(max-width:_760px)]:h-9.5" aria-hidden="true">
                        {getInitials(account.displayName || account.username)}
                      </span>

                      <div className="block flex-1 min-w-0 [@media_(max-width:_760px)]:min-w-35">
                        <div className="flex items-center gap-2 flex-wrap">
                          <h4 className={settingsRowTitleClass}>{account.displayName}</h4>
                          <span className={metaTextClass}>@{account.username}</span>
                          {account.role === "admin" && (
                            <span className={pillClass("selected")}>
                              <ShieldIcon size={12} />
                              <span>Admin</span>
                            </span>
                          )}
                          {account.status === "disabled" && (
                            <span className={pillClass("sunset")}>Disabled</span>
                          )}
                          {isSelf && <span className={pillClass()}>You</span>}
                        </div>
                        <p className={`${settingsRowDescriptionClass} tabular-nums`}>
                          {account.activeSessionCount}{" "}
                          {account.activeSessionCount === 1
                            ? "active session"
                            : "active sessions"}{" "}
                          · Created {formatRelativeTimestamp(account.createdAt)}
                        </p>
                      </div>

                      <div className="flex items-center gap-2 flex-wrap shrink-0">
                        <button
                          type="button"
                          className={btnClass("secondary", { compact: true })}
                          disabled={isBusy}
                          onClick={() => {
                            setResetTarget(account);
                            setResetPassword("");
                            setError(null);
                          }}
                        >
                          <KeyIcon size={15} />
                          <span>Reset password</span>
                        </button>
                        {!isSelf && (
                          <>
                            <button
                              type="button"
                              className={btnClass("secondary", { compact: true })}
                              disabled={isBusy}
                              onClick={() => void handleToggleRole(account)}
                            >
                              {account.role === "admin" ? "Remove admin" : "Make admin"}
                            </button>
                            <button
                              type="button"
                              className={btnClass(
                                account.status === "active" ? "ghost-danger" : "secondary",
                                { compact: true },
                              )}
                              disabled={isBusy}
                              onClick={() => void handleToggleStatus(account)}
                            >
                              {account.status === "active" ? "Disable" : "Enable"}
                            </button>
                          </>
                        )}
                      </div>
                    </li>
                  );
                })}
              </ul>
            </section>
          </div>
        </>
      ) : (
        <>
          <section className={settingsCardClass} aria-label="Generate registration link">
            <div className="flex items-center gap-3.5 min-w-0 flex-1">
              <span className={settingsSymbolClass} aria-hidden="true">
                <LinkIcon size={20} />
              </span>
              <div>
                <h3 className={settingsCardHeadingClass}>Generate registration link</h3>
                <p className={settingsCardDescriptionClass}>
                  Create a single-use invitation link for someone to set up their own account. To
                  invite someone straight into a specific trip, open that trip and use Share.
                </p>
              </div>
            </div>

            <form
              onSubmit={(e) => void handleCreateInvitation(e)}
              className={`${formStackClass} mt-5`}
              noValidate
            >
              <div className="grid grid-cols-1 gap-3 min-[640px]:grid-cols-2">
                <div className={fieldClass}>
                  <label htmlFor={`${formId}-invite-note`} className={fieldLabelClass}>
                    Label or note <span className={mutedInlineClass}>(optional)</span>
                  </label>
                  <input
                    id={`${formId}-invite-note`}
                    type="text"
                    className={inputClass()}
                    value={inviteNote}
                    onChange={(e) => setInviteNote(e.target.value)}
                    placeholder="e.g. Invite for Joao"
                    maxLength={200}
                  />
                </div>
                <div className={fieldClass}>
                  <ExpiryField value={expiresInDays} onChange={setExpiresInDays} />
                </div>
              </div>
              <div>
                <button
                  type="submit"
                  className={btnClass("primary", { compact: true })}
                  disabled={creatingInvite}
                >
                  <LinkIcon size={16} />
                  <span>{creatingInvite ? "Generating..." : "Create invitation link"}</span>
                </button>
              </div>
            </form>

            {createdInviteUrl && (
              <div
                className="flex flex-col gap-2 p-3 rounded-field bg-surface-subtle border border-solid border-divider mt-4"
                role="status"
              >
                <p className={fieldLabelClass}>Copy this one-time link now (shown only once):</p>
                <div className="flex items-center gap-2 flex-wrap">
                  <code className="flex-[1_1_220px] px-2.5 py-2 rounded-lg bg-surface border border-solid border-divider text-[0.8125rem] break-all">
                    {createdInviteUrl}
                  </code>
                  <button
                    type="button"
                    className={btnClass("secondary", { compact: true })}
                    onClick={() => void handleCopyInvite()}
                  >
                    {copiedLink ? <CheckIcon size={15} /> : <CopyIcon size={15} />}
                    <span>{copiedLink ? "Copied" : "Copy link"}</span>
                  </button>
                </div>
              </div>
            )}
          </section>

          <div className="flex flex-col gap-3">
            <h3 className="mx-0 mt-0.5 mb-0 text-[1.25rem] font-[650] tracking-[-0.036em] leading-[1.25] text-text-primary">Invitation links</h3>
            {invitations.length === 0 ? (
              <section className={settingsCardClass}>
                <p className={mutedCopyClass}>No registration invitations created yet.</p>
              </section>
            ) : (
              <section className={settingsListCardClass} aria-label="Invitation links">
                <ul className="list-none m-0 p-0 [&>li+li]:border-t [&>li+li]:[border-top-style:solid] [&>li+li]:border-t-divider">
                  {invitations.map((inv) => (
                    <li key={inv.id} className={settingsRowClass}>
                      <span className={settingsSymbolClass} aria-hidden="true">
                        <LinkIcon size={20} />
                      </span>

                      <div className="block flex-1 min-w-0 [@media_(max-width:_760px)]:min-w-35">
                        <div className="flex items-center gap-2 flex-wrap">
                          <h4 className={settingsRowTitleClass}>
                            {inv.note ||
                              (inv.trip ? `Trip: ${inv.trip.title}` : "Account invitation")}
                          </h4>
                          <span
                            className={pillClass(
                              inv.status === "pending"
                                ? "selected"
                                : inv.status === "revoked" || inv.status === "expired"
                                  ? "sunset"
                                  : "default",
                            )}
                          >
                            {inv.status}
                          </span>
                          {inv.tripRole && (
                            <span className={pillClass()}>
                              {inv.tripRole === "editor" ? "Editor" : "Viewer"}
                            </span>
                          )}
                        </div>
                        <p className={`${settingsRowDescriptionClass} tabular-nums`}>
                          Created by @{inv.createdBy.username} ·{" "}
                          {inv.status === "accepted" && inv.acceptedBy
                            ? `Accepted by @${inv.acceptedBy.username}`
                            : inv.status === "pending"
                              ? `Expires ${formatRelativeTimestamp(inv.expiresAt)}`
                              : `Expired ${formatRelativeTimestamp(inv.expiresAt)}`}
                          {inv.trip ? ` · ${inv.trip.title}` : ""}
                        </p>
                      </div>

                      {inv.status === "pending" && (
                        <div className="flex items-center gap-2 flex-wrap shrink-0">
                          <button
                            type="button"
                            className={btnClass("ghost-danger", { compact: true })}
                            disabled={busyId === inv.id}
                            onClick={() => void handleRevokeInvitation(inv.id)}
                          >
                            <TrashIcon size={15} />
                            <span>{busyId === inv.id ? "Revoking..." : "Revoke"}</span>
                          </button>
                        </div>
                      )}
                    </li>
                  ))}
                </ul>
              </section>
            )}
          </div>
        </>
      )}
    </div>
  );
}
