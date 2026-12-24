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
    <div className="settings-content">
      <div className="settings-segments" role="tablist" aria-label="Administration sections">
        <button
          type="button"
          role="tab"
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

      {loading ? (
        <section className="settings-card">
          <p className="muted-copy">Loading instance accounts...</p>
        </section>
      ) : tab === "users" ? (
        <>
          <section className="settings-card" aria-label="Provision user account">
            <div className="settings-card-header-main">
              <span className="settings-symbol" aria-hidden="true">
                <UserPlusIcon size={20} />
              </span>
              <div>
                <h3 className="settings-card-heading">Provision user account</h3>
                <p className="settings-card-subcopy">
                  Create an account directly with an initial password and role.
                </p>
              </div>
            </div>

            <form
              onSubmit={(e) => void handleCreateUser(e)}
              className="form-stack settings-form-body"
              noValidate
            >
              <div className="form-grid-2">
                <div className="field">
                  <label htmlFor={`${formId}-new-username`} className="field-label">
                    Username
                  </label>
                  <input
                    id={`${formId}-new-username`}
                    type="text"
                    className="input"
                    value={newUsername}
                    onChange={(e) => setNewUsername(e.target.value)}
                    autoCapitalize="none"
                    spellCheck={false}
                    placeholder="e.g. maria"
                    maxLength={32}
                    required
                  />
                </div>
                <div className="field">
                  <label htmlFor={`${formId}-new-display`} className="field-label">
                    Display name <span className="muted-inline">(optional)</span>
                  </label>
                  <input
                    id={`${formId}-new-display`}
                    type="text"
                    className="input"
                    value={newDisplayName}
                    onChange={(e) => setNewDisplayName(e.target.value)}
                    placeholder="e.g. Maria Silva"
                    maxLength={80}
                  />
                </div>
              </div>
              <div className="form-grid-2">
                <div className="field">
                  <label htmlFor={`${formId}-new-password`} className="field-label">
                    Initial password
                  </label>
                  <input
                    id={`${formId}-new-password`}
                    type="password"
                    className="input"
                    value={newPassword}
                    onChange={(e) => setNewPassword(e.target.value)}
                    autoComplete="new-password"
                    placeholder="At least 8 characters"
                    minLength={8}
                    maxLength={128}
                    required
                  />
                </div>
                <div className="field">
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
                  className="btn btn-primary btn-compact"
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
              className="settings-card settings-card--highlight"
              aria-label={`Reset password for @${resetTarget.username}`}
            >
              <div className="settings-card-header-main">
                <span className="settings-symbol" aria-hidden="true">
                  <KeyIcon size={20} />
                </span>
                <div>
                  <h3 className="settings-card-heading">
                    Reset password for @{resetTarget.username}
                  </h3>
                  <p className="settings-card-subcopy">
                    All active sessions for @{resetTarget.username} will be revoked immediately.
                  </p>
                </div>
              </div>

              <form
                onSubmit={(e) => void handleResetPassword(e)}
                className="form-stack settings-form-body"
                noValidate
              >
                <div className="field">
                  <label htmlFor={`${formId}-reset-pw`} className="field-label">
                    New password
                  </label>
                  <input
                    id={`${formId}-reset-pw`}
                    type="password"
                    className="input"
                    value={resetPassword}
                    onChange={(e) => setResetPassword(e.target.value)}
                    autoComplete="new-password"
                    placeholder="At least 8 characters"
                    minLength={8}
                    maxLength={128}
                    required
                  />
                </div>
                <div className="dialog-actions">
                  <button
                    type="button"
                    className="btn btn-secondary btn-compact"
                    onClick={() => {
                      setResetTarget(null);
                      setResetPassword("");
                    }}
                  >
                    Cancel
                  </button>
                  <button
                    type="submit"
                    className="btn btn-primary btn-compact"
                    disabled={resetting}
                  >
                    <span>{resetting ? "Resetting..." : "Set new password"}</span>
                  </button>
                </div>
              </form>
            </section>
          )}

          <div className="settings-section-block">
            <h3 className="settings-section-heading">Accounts</h3>
            <section className="settings-card settings-card--list" aria-label="User accounts">
              <ul className="settings-list">
                {users.map((account) => {
                  const isSelf = account.id === currentUser?.id;
                  const isBusy = busyId === account.id;
                  return (
                    <li key={account.id} className="settings-row">
                      <span className="settings-avatar settings-avatar--sm" aria-hidden="true">
                        {getInitials(account.displayName || account.username)}
                      </span>

                      <div className="settings-row-body">
                        <div className="settings-row-title-line">
                          <h4 className="settings-row-title">{account.displayName}</h4>
                          <span className="meta-text">@{account.username}</span>
                          {account.role === "admin" && (
                            <span className="pill pill--selected">
                              <ShieldIcon size={12} />
                              <span>Admin</span>
                            </span>
                          )}
                          {account.status === "disabled" && (
                            <span className="pill pill--sunset">Disabled</span>
                          )}
                          {isSelf && <span className="pill">You</span>}
                        </div>
                        <p className="settings-row-desc tabular">
                          {account.activeSessionCount}{" "}
                          {account.activeSessionCount === 1
                            ? "active session"
                            : "active sessions"}{" "}
                          · Created {formatRelativeTimestamp(account.createdAt)}
                        </p>
                      </div>

                      <div className="settings-row-trailing">
                        <button
                          type="button"
                          className="btn btn-secondary btn-compact"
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
                              className="btn btn-secondary btn-compact"
                              disabled={isBusy}
                              onClick={() => void handleToggleRole(account)}
                            >
                              {account.role === "admin" ? "Remove admin" : "Make admin"}
                            </button>
                            <button
                              type="button"
                              className={
                                account.status === "active"
                                  ? "btn btn-ghost-danger btn-compact"
                                  : "btn btn-secondary btn-compact"
                              }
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
          <section className="settings-card" aria-label="Generate registration link">
            <div className="settings-card-header-main">
              <span className="settings-symbol" aria-hidden="true">
                <LinkIcon size={20} />
              </span>
              <div>
                <h3 className="settings-card-heading">Generate registration link</h3>
                <p className="settings-card-subcopy">
                  Create a single-use invitation link for someone to set up their own account. To
                  invite someone straight into a specific trip, open that trip and use Share.
                </p>
              </div>
            </div>

            <form
              onSubmit={(e) => void handleCreateInvitation(e)}
              className="form-stack settings-form-body"
              noValidate
            >
              <div className="form-grid-2">
                <div className="field">
                  <label htmlFor={`${formId}-invite-note`} className="field-label">
                    Label or note <span className="muted-inline">(optional)</span>
                  </label>
                  <input
                    id={`${formId}-invite-note`}
                    type="text"
                    className="input"
                    value={inviteNote}
                    onChange={(e) => setInviteNote(e.target.value)}
                    placeholder="e.g. Invite for Joao"
                    maxLength={200}
                  />
                </div>
                <div className="field">
                  <ExpiryField value={expiresInDays} onChange={setExpiresInDays} />
                </div>
              </div>
              <div>
                <button
                  type="submit"
                  className="btn btn-primary btn-compact"
                  disabled={creatingInvite}
                >
                  <LinkIcon size={16} />
                  <span>{creatingInvite ? "Generating..." : "Create invitation link"}</span>
                </button>
              </div>
            </form>

            {createdInviteUrl && (
              <div className="invite-link-box settings-banner-slot" role="status">
                <p className="field-label">Copy this one-time link now (shown only once):</p>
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
          </section>

          <div className="settings-section-block">
            <h3 className="settings-section-heading">Invitation links</h3>
            {invitations.length === 0 ? (
              <section className="settings-card">
                <p className="muted-copy">No registration invitations created yet.</p>
              </section>
            ) : (
              <section className="settings-card settings-card--list" aria-label="Invitation links">
                <ul className="settings-list">
                  {invitations.map((inv) => (
                    <li key={inv.id} className="settings-row">
                      <span className="settings-symbol" aria-hidden="true">
                        <LinkIcon size={20} />
                      </span>

                      <div className="settings-row-body">
                        <div className="settings-row-title-line">
                          <h4 className="settings-row-title">
                            {inv.note ||
                              (inv.trip ? `Trip: ${inv.trip.title}` : "Account invitation")}
                          </h4>
                          <span
                            className={`pill ${
                              inv.status === "pending"
                                ? "pill--selected"
                                : inv.status === "revoked" || inv.status === "expired"
                                  ? "pill--sunset"
                                  : ""
                            }`}
                          >
                            {inv.status}
                          </span>
                          {inv.tripRole && (
                            <span className="pill">
                              {inv.tripRole === "editor" ? "Editor" : "Viewer"}
                            </span>
                          )}
                        </div>
                        <p className="settings-row-desc tabular">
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
                        <div className="settings-row-trailing">
                          <button
                            type="button"
                            className="btn btn-ghost-danger btn-compact"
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
